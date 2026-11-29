#!/usr/bin/env python3
"""Run the item-list JMeter plan at successive closed-model concurrency levels."""
import argparse
import csv
import getpass
import json
import math
import os
from pathlib import Path
import shutil
import signal
import subprocess
import tempfile
import time
from datetime import datetime
from urllib.parse import urlsplit

HERE = Path(__file__).resolve().parent
PLAN = HERE / 'items.jmx'
LABEL = '商品列表'


def stages(value):
    try:
        values = [int(part) for part in value.split(',')]
    except ValueError as exc:
        raise argparse.ArgumentTypeError('并发档位应为逗号分隔的正整数') from exc
    if not values or any(n <= 0 for n in values) or values != sorted(set(values)):
        raise argparse.ArgumentTypeError('并发档位必须为严格递增的正整数')
    return values


def arguments():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base-url', default='https://xixixi.site', help='协议和域名，可含端口')
    parser.add_argument('--stages', type=stages, default=stages('1,5,10,20,40'))
    parser.add_argument('--duration', type=int, default=180, help='每档总时长，秒')
    parser.add_argument('--warmup', type=int, default=30, help='每档开头不计入统计的秒数')
    parser.add_argument('--ramp-up', type=int, default=15, help='启动该档全部线程所用秒数')
    parser.add_argument('--p95-ms', type=float, default=500, help='每档合格线：P95 毫秒数')
    parser.add_argument('--error-rate', type=float, default=0.001, help='每档合格线：失败比例，0.001 为 0.1%%')
    parser.add_argument('--abort-p95-ms', type=float, default=2000, help='滚动窗口紧急停止线：P95 毫秒数')
    parser.add_argument('--abort-error-rate', type=float, default=0.01, help='滚动窗口紧急停止线：失败比例')
    parser.add_argument('--page', type=int, default=0)
    parser.add_argument('--size', type=int, default=20)
    parser.add_argument('--token-file', type=Path, help='从私有文本文件读取 JWT；默认隐藏输入')
    parser.add_argument('--output', type=Path, help='本次独立结果目录，必须不存在')
    parser.add_argument('--jmeter', default='jmeter', help='JMeter 命令或可执行文件路径')
    parser.add_argument('--smoke', action='store_true', help='只执行一次商品列表请求，检查认证与响应')
    parser.add_argument('--dry-run', action='store_true', help='显示计划，不获取 Token、不发送请求')
    args = parser.parse_args()
    url = urlsplit(args.base_url)
    try:
        args.port = url.port or (443 if url.scheme == 'https' else 80)
    except ValueError:
        parser.error('base-url 端口无效')
    if url.scheme not in ('http', 'https') or not url.hostname or url.username or url.password or url.query or url.fragment or url.path not in ('', '/'):
        parser.error('base-url 应为 http(s)://域名[:端口]，不含账号、路径和查询参数')
    args.protocol, args.host = url.scheme, url.hostname
    if args.duration <= 0 or not 0 <= args.ramp_up <= args.warmup < args.duration:
        parser.error('需要 0 <= ramp-up <= warmup < duration')
    if args.page < 0 or not 1 <= args.size <= 100:
        parser.error('需要 page >= 0 且 1 <= size <= 100')
    if not 0 <= args.error_rate <= args.abort_error_rate < 1:
        parser.error('需要 0 <= error-rate <= abort-error-rate < 1')
    if not 0 < args.p95_ms <= args.abort_p95_ms or not math.isfinite(args.abort_p95_ms):
        parser.error('需要 0 < p95-ms <= abort-p95-ms，且数值有限')
    return args


def read_samples(path):
    """Read the complete prefix of a possibly growing CSV result file."""
    rows = []
    if not path.exists():
        return rows
    with path.open(encoding='utf-8-sig', errors='replace', newline='') as handle:
        reader = csv.DictReader(handle, strict=True)
        try:
            for raw in reader:
                if raw.get('label') != LABEL:
                    continue
                try:
                    rows.append({
                        'start': int(raw['timeStamp']),
                        'elapsed': int(raw['elapsed']),
                        'success': raw['success'].lower() == 'true',
                        'code': raw['responseCode'],
                    })
                except (ValueError, TypeError, KeyError, AttributeError):
                    continue
        except csv.Error:
            pass  # The writer can still be appending the last record.
    return rows


def percentile(values, fraction):
    ordered = sorted(values)
    return ordered[max(0, math.ceil(len(ordered) * fraction) - 1)]


def summarize(rows, warmup):
    if not rows:
        return None
    start = min(row['start'] for row in rows) + warmup * 1000
    selected = [row for row in rows if row['start'] >= start]
    if not selected:
        return None
    # Include completion of all selected requests: do not discard slow requests
    # merely because they finish after the scheduled test duration.
    seconds = max(0.001, (max(row['start'] + row['elapsed'] for row in selected) - start) / 1000)
    success = sum(row['success'] for row in selected)
    elapsed = [row['elapsed'] for row in selected]
    return {
        'samples': len(selected), 'successful': success,
        'errors': len(selected) - success,
        'error_rate': (len(selected) - success) / len(selected),
        'measurement_seconds': round(seconds, 3),
        'total_qps': round(len(selected) / seconds, 3),
        'success_qps': round(success / seconds, 3),
        'mean_ms': round(sum(elapsed) / len(elapsed), 3),
        'p95_ms': percentile(elapsed, 0.95),
        'p99_ms': percentile(elapsed, 0.99),
    }


def stop_process(process):
    """Stop only this JMeter process group, including the launcher child JVM."""
    try:
        os.killpg(process.pid, signal.SIGTERM)
    except ProcessLookupError:
        pass
    try:
        process.wait(timeout=10)
    except subprocess.TimeoutExpired:
        os.killpg(process.pid, signal.SIGKILL)
        process.wait()


def run_stage(args, output, auth_file, name, threads, smoke=False):
    folder = output / name
    folder.mkdir()
    result_file = folder / 'results.jtl'
    duration = 15 if smoke else args.duration
    props = {
        'protocol': args.protocol, 'host': args.host, 'port': args.port,
        'threads': threads, 'loops': 1 if smoke else -1,
        'duration': duration, 'ramp_up': 0 if smoke else args.ramp_up,
        'page': args.page, 'size': args.size,
        'jmeterengine.nongui.port': 0,
        'jmeter.save.saveservice.output_format': 'csv',
        'jmeter.save.saveservice.default_delimiter': ',',
        'jmeter.save.saveservice.timestamp_format': 'ms',
        'jmeter.save.saveservice.print_field_names': 'true',
        'jmeter.save.saveservice.autoflush': 'true',
        'jmeter.save.saveservice.response_data': 'false',
        'jmeter.save.saveservice.response_data.on_error': 'false',
        'jmeter.save.saveservice.samplerData': 'false',
        'jmeter.save.saveservice.requestHeaders': 'false',
        'jmeter.save.saveservice.responseHeaders': 'false',
        'jmeter.save.saveservice.assertion_results_failure_message': 'true',
        'jmeter.save.saveservice.thread_counts': 'true',
    }
    command = [args.jmeter, '-n', '-t', str(PLAN), '-q', str(auth_file),
               '-l', str(result_file), '-j', str(folder / 'jmeter.log')]
    command.extend(f'-J{key}={value}' for key, value in props.items())
    reason = ''
    began = time.monotonic()
    last_progress = began
    with (folder / 'console.log').open('w') as console:
        process = subprocess.Popen(command, cwd=folder, stdout=console,
                                   stderr=subprocess.STDOUT, start_new_session=True)
        try:
            while process.poll() is None:
                time.sleep(2)
                rows = read_samples(result_file)
                if not smoke and time.monotonic() - last_progress >= 10:
                    current = summarize(rows, args.warmup)
                    if current:
                        print(f"  稳态累计估计：成功QPS={current['success_qps']}，"
                              f"P95={current['p95_ms']}ms，错误率={current['error_rate']:.2%}", flush=True)
                    else:
                        print(f'  启动或预热中，已收集 {len(rows)} 个样本。', flush=True)
                    last_progress = time.monotonic()
                if any(row['code'] in ('401', '403') for row in rows):
                    reason = '认证或授权失败；停止测试，请检查 Token 和账号权限'
                elif time.monotonic() - began > duration + 60:
                    reason = 'JMeter 超出本档运行时限；检查发压机和启动日志'
                elif not smoke and rows:
                    cutoff = min(row['start'] for row in rows) + args.warmup * 1000
                    now_ms = time.time() * 1000
                    recent = [row for row in rows if row['start'] >= cutoff
                              and row['start'] + row['elapsed'] >= now_ms - 15000]
                    if len(recent) >= 20:
                        errors = sum(not row['success'] for row in recent) / len(recent)
                        p95 = percentile([row['elapsed'] for row in recent], 0.95)
                        if errors > args.abort_error_rate or p95 > args.abort_p95_ms:
                            reason = f'最近 15 秒触发停止线：P95={p95}ms，错误率={errors:.2%}'
                if reason:
                    print('  停止本档：' + reason, flush=True)
                    stop_process(process)
                    break
        except BaseException:
            stop_process(process)
            raise
    rows = read_samples(result_file)
    stats = summarize(rows, 0 if smoke else args.warmup)
    result = {'stage': name, 'threads': threads, 'status': 'INVALID',
              'stop_reason': reason, 'result_file': str(result_file)}
    if stats:
        result.update(stats)
    if reason:
        result['status'] = 'ABORTED'
    elif process.returncode != 0:
        result['stop_reason'] = f'JMeter 退出码 {process.returncode}；请查看 console.log 和 jmeter.log'
    elif not stats:
        result['stop_reason'] = '没有足够的稳态样本，不能判定容量'
    elif smoke:
        result['status'] = 'PASS' if len(rows) == 1 and stats['errors'] == 0 else 'FAIL'
    else:
        result['status'] = 'PASS' if stats['p95_ms'] <= args.p95_ms and stats['error_rate'] <= args.error_rate else 'FAIL'
    if result['status'] in ('FAIL', 'INVALID') and not result['stop_reason']:
        result['stop_reason'] = '响应断言失败或未满足本档 P95 / 错误率要求'
    (folder / 'summary.json').write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n')
    return result


def save_summary(output, results, config, state):
    fields = ['stage', 'threads', 'status', 'samples', 'successful', 'errors',
              'measurement_seconds', 'total_qps', 'success_qps', 'mean_ms',
              'p95_ms', 'p99_ms', 'error_rate', 'stop_reason', 'result_file']
    with (output / 'summary.csv').open('w', encoding='utf-8-sig', newline='') as handle:
        writer = csv.DictWriter(handle, fields, extrasaction='ignore')
        writer.writeheader()
        writer.writerows(results)
    passing = [row for row in results if row['stage'] != 'preflight' and row['status'] == 'PASS']
    candidate = max(passing, key=lambda row: row['success_qps']) if passing else None
    (output / 'summary.json').write_text(json.dumps({
        'state': state, 'configuration': config, 'stages': results,
        'highest_verified_success_qps': candidate['success_qps'] if candidate else None,
        'candidate_threads': candidate['threads'] if candidate else None,
        'capacity_is_not_an_absolute_limit': True,
    }, ensure_ascii=False, indent=2) + '\n')


def main():
    args = arguments()
    config = {key: value for key, value in vars(args).items()
              if key not in ('token_file', 'output')}
    print(f'目标：{args.base_url.rstrip("/")}/api/v1/items?page={args.page}&size={args.size}')
    print('模型：普通线程组，闭环并发；线程数不是目标 QPS。')
    print(f'档位：{args.stages}；每档 {args.duration}s，开头排除 {args.warmup}s。')
    print(f'合格线：P95 <= {args.p95_ms:g}ms，错误率 <= {args.error_rate:.2%}。')
    if args.dry_run:
        print('仅显示计划；没有读取凭据或发送请求。')
        return 0
    binary = shutil.which(args.jmeter)
    if not binary:
        raise ValueError('找不到 JMeter；请使用 --jmeter 指定可执行文件')
    args.jmeter = binary
    token = args.token_file.read_text().strip() if args.token_file else getpass.getpass('粘贴 Access Token（输入不回显，可含 Bearer 前缀）：').strip()
    if token.lower().startswith('bearer '):
        token = token[7:].strip()
    if token.count('.') != 2 or any(char.isspace() for char in token) or not token.isascii():
        raise ValueError('请输入一个完整 JWT，不要包含请求头名称或换行')
    output = args.output or HERE / 'results' / (datetime.now().strftime('%Y%m%d-%H%M%S') + f'-{os.getpid()}')
    output = output.resolve()
    output.mkdir(parents=True, mode=0o700)
    results, state = [], 'running'
    print('结果目录：' + str(output), flush=True)
    try:
        with tempfile.TemporaryDirectory(prefix='educycle-jmeter-auth-') as private:
            auth_file = Path(private) / 'auth.properties'
            auth_file.write_text('token=' + token + '\n', encoding='ascii')
            auth_file.chmod(0o600)
            del token
            print('预检：只执行一次请求，检查 Token、HTTP 200 和 JSON。', flush=True)
            result = run_stage(args, output, auth_file, 'preflight', 1, smoke=True)
            results.append(result)
            save_summary(output, results, config, state)
            if result['status'] != 'PASS':
                state = 'preflight_failed'
                print('预检未通过：' + result['stop_reason'], flush=True)
                return 1
            if args.smoke:
                state = 'smoke_passed'
                print('单次请求验证通过；没有进行阶梯压测。')
                return 0
            for number, threads in enumerate(args.stages, 1):
                print(f'\n[{number}/{len(args.stages)}] {threads} 个虚拟用户，持续 {args.duration}s', flush=True)
                result = run_stage(args, output, auth_file, f'{number:02d}-c{threads}', threads)
                results.append(result)
                error = f"{result['error_rate']:.2%}" if 'error_rate' in result else '-'
                print(f"  {result['status']}：成功QPS={result.get('success_qps', '-')}，"
                      f"P95={result.get('p95_ms', '-')}ms，错误率={error}", flush=True)
                save_summary(output, results, config, state)
                if result['status'] != 'PASS':
                    state = 'boundary_or_test_issue'
                    print('停止增加负载：' + result['stop_reason'], flush=True)
                    break
            else:
                state = 'all_stages_passed_upper_bound_not_found'
                print('全部档位通过：只证明已测试范围通过，尚未找到上界。')
    except KeyboardInterrupt:
        state = 'interrupted'
        print('\n已停止本次 JMeter；不再运行后续档位。')
        return 130
    finally:
        save_summary(output, results, config, state)
        print('汇总：' + str(output / 'summary.csv'), flush=True)
    return 0 if all(row['status'] == 'PASS' for row in results) else 1


if __name__ == '__main__':
    try:
        raise SystemExit(main())
    except (ValueError, OSError, EOFError) as exc:
        raise SystemExit('错误：' + str(exc))
