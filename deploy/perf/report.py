#!/usr/bin/env python3
"""按 responseCode / responseMessage 汇总 JMeter 的 jtl，定位失败分布。

用法：python3 deploy/perf/report.py deploy/perf/results/items-20261130-142000.jtl
"""
import argparse
import collections
import csv
import math
import sys


def percentile(values, fraction):
    values = sorted(values)
    return values[max(0, math.ceil(len(values) * fraction) - 1)]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('file', help='JMeter 结果文件（.jtl）')
    parser.add_argument('--label', default='商品列表', help='只看某个取样器，默认 商品列表')
    args = parser.parse_args()

    total = 0
    codes = collections.Counter()
    failures = collections.Counter()
    elapsed = {}
    with open(args.file, encoding='utf-8-sig', newline='') as handle:
        for row in csv.DictReader(handle):
            if row.get('label') != args.label:
                continue
            total += 1
            code = row.get('responseCode') or '(空)'
            message = row.get('responseMessage') or '(空)'
            codes[code] += 1
            try:
                elapsed.setdefault(code, []).append(int(row['elapsed']))
            except (KeyError, TypeError, ValueError):
                pass
            if (row.get('success') or '').lower() != 'true':
                detail = (row.get('failureMessage') or '').strip().splitlines()
                failures[(code, message, detail[0][:70] if detail else '')] += 1

    if not total:
        sys.exit(f'没有找到 label={args.label} 的样本：{args.file}')
    failed = sum(failures.values())
    print(f'样本 {total}，成功 {total - failed}，失败 {failed}（{failed / total:.2%}）')
    print(f'耗时 P50 {percentile([v for x in elapsed.values() for v in x], 0.5)}ms'
          f' / P95 {percentile([v for x in elapsed.values() for v in x], 0.95)}ms\n')

    print('== 按 responseCode ==')
    for code, count in codes.most_common():
        p95 = percentile(elapsed[code], 0.95) if code in elapsed else '-'
        print(f'{count:8d} {count / total:8.2%}  P95={p95}ms  {code}')

    if failures:
        print('\n== 失败明细（responseCode + responseMessage + 断言消息）==')
        for (code, message, detail), count in failures.most_common():
            print(f'{count:8d} {count / total:8.2%}  {code} | {message[:80]}'
                  + (f' | {detail}' if detail else ''))


if __name__ == '__main__':
    main()
