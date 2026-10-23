import { Tag } from 'antd';
import type { EnumMeta } from '../domain';

/** 枚举 → 文案 + 颜色标签；未知值原样展示（不推断），可传 fallback 文案（如预览态「未选择」）。 */
export function StatusTag({
  value,
  meta,
  fallback,
}: {
  value: string;
  meta: Record<string, EnumMeta>;
  fallback?: string;
}) {
  const m = meta[value];
  if (!m) return <Tag>{fallback ?? value}</Tag>;
  return <Tag color={m.color}>{m.label}</Tag>;
}
