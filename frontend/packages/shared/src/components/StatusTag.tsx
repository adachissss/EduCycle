import { Tag } from 'antd';
import type { EnumMeta } from '../domain';

/** 枚举 → 文案 + 颜色标签；未知值原样展示（不推断）。 */
export function StatusTag({ value, meta }: { value: string; meta: Record<string, EnumMeta> }) {
  const m = meta[value];
  if (!m) return <Tag>{value}</Tag>;
  return <Tag color={m.color}>{m.label}</Tag>;
}
