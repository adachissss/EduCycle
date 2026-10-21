import { format } from 'date-fns';

/** 金额：API 层整数分 → 元展示，如 123456 → "1,234.56"。 */
export function formatCents(cents: number | null | undefined): string {
  if (cents == null) return '—';
  return (cents / 100).toLocaleString('zh-CN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });
}

/** 带 ¥ 前缀的金额展示。 */
export function formatCentsYuan(cents: number | null | undefined): string {
  if (cents == null) return '—';
  return `¥${formatCents(cents)}`;
}

/** 元录入 → 分（提交前校验非负）。 */
export function yuanToCents(yuan: number): number {
  return Math.round(yuan * 100);
}

/** 分 → 元（编辑回显用）；空值保持 undefined。 */
export function centsToYuan(cents: number | null | undefined): number | undefined {
  if (cents == null) return undefined;
  return Math.round(cents) / 100;
}

/** ISO-8601（UTC）→ 本地时间展示；纯日期展示用 withTime=false。 */
export function formatDateTime(iso: string | null | undefined, withTime = true): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '—';
  return format(d, withTime ? 'yyyy-MM-dd HH:mm' : 'yyyy-MM-dd');
}
