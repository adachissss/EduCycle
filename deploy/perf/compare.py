#!/usr/bin/env python3
"""Compare two item-list runs; prints measurements, never generates test load."""
import argparse
import csv
import json
import math
from pathlib import Path


def percentile(values, fraction):
    return values[max(0, math.ceil(len(values) * fraction) - 1)]


def read(path, warmup):
    profile_file = path.parent / 'profile.json'
    profile = json.loads(profile_file.read_text()) if profile_file.exists() else {}
    exclude = warmup if warmup is not None else int(profile.get('ramp_time') or 0)
    with path.open(encoding='utf-8-sig', newline='') as handle:
        rows = [row for row in csv.DictReader(handle) if row.get('label') == '商品列表']
    if not rows:
        raise ValueError(f'{path}: 没有商品列表样本')
    start = min(int(row['timeStamp']) for row in rows) + exclude * 1000
    selected = [row for row in rows if int(row['timeStamp']) >= start]
    if not selected:
        raise ValueError(f'{path}: 测试在升压阶段已结束，没有稳态样本可比较')
    seconds = max(0.001, (max(int(row['timeStamp']) + int(row['elapsed']) for row in selected) - start) / 1000)
    values = sorted(int(row['elapsed']) for row in selected)
    successful = sum(row.get('success', '').lower() == 'true' for row in selected)
    return profile, {
        '成功 QPS': successful / seconds,
        'P95 (ms)': percentile(values, 0.95),
        'P99 (ms)': percentile(values, 0.99),
        '平均耗时 (ms)': sum(values) / len(values),
        '错误率 (%)': (len(selected) - successful) / len(selected) * 100,
        '稳态时长 (s)': seconds,
        '稳态样本数': len(selected),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('baseline', type=Path, help='基线 requests.jtl')
    parser.add_argument('current', type=Path, help='当前 requests.jtl')
    parser.add_argument('--warmup', type=int, help='手动指定排除秒数；默认使用各自 profile.json 的升压时间')
    parser.add_argument('--csv', type=Path, help='同时保存对比表')
    args = parser.parse_args()
    if args.warmup is not None and args.warmup < 0:
        parser.error('warmup 不能为负数')
    old_profile, old = read(args.baseline, args.warmup)
    new_profile, new = read(args.current, args.warmup)
    keys = ('num_threads', 'ramp_time', 'duration', 'loops', 'on_sample_error',
            'protocol', 'domain', 'port', 'path', 'method', 'parameters',
            'connect_timeout', 'response_timeout', 'use_keepalive')
    changed = [key for key in keys if old_profile.get(key) != new_profile.get(key)]
    if not old_profile or not new_profile:
        print('注意：缺少 profile.json，无法核对负载配置；结果只作观测对照。')
    if changed:
        print('注意：负载配置不同，不能直接归因优化：' + '、'.join(changed))
    for label, profile, stats in [('基线', old_profile, old), ('当前', new_profile, new)]:
        expected = int(profile.get('duration') or 0) - int(profile.get('ramp_time') or 0)
        if expected > 0 and stats['稳态时长 (s)'] < expected - 5:
            print(f'注意：{label}未完成预定稳态时长，不作为稳定承载结论。')
        print(f'{label}备注：{profile.get("note") or "未记录；请核对部署版本、机器、数据量和网络路径"}')
    print('\n指标                     基线           当前          变化')
    result = []
    for metric, before in old.items():
        after = new[metric]
        change = (after / before - 1) * 100 if before else None
        delta = f'{change:+.2f}%' if change is not None else '—'
        print(f'{metric:<18} {before:>12.2f} {after:>12.2f} {delta:>12}')
        result.append({'指标': metric, '基线': round(before, 3), '当前': round(after, 3),
                       '变化百分比': round(change, 3) if change is not None else ''})
    print('\n变化为“当前 / 基线 - 1”。成功 QPS 越高越好；耗时和错误率越低越好。')
    print('这是相同场景下的观测差异；还需结合重复测试与服务端指标判断优化原因。')
    if args.csv:
        with args.csv.open('w', encoding='utf-8-sig', newline='') as handle:
            writer = csv.DictWriter(handle, fieldnames=list(result[0]))
            writer.writeheader(); writer.writerows(result)


if __name__ == '__main__':
    try:
        main()
    except (OSError, ValueError, KeyError) as exc:
        raise SystemExit(str(exc))
