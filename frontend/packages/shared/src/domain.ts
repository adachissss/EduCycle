import type { AccountStatus, AuthStatus, Role, VerificationStatus } from '@educycle/api';

/** 枚举文案与颜色集中定义（00 §7），页面只引用，不散落硬编码。 */
export interface EnumMeta {
  label: string;
  color: string;
}

export const AUTH_STATUS_META: Record<AuthStatus, EnumMeta> = {
  UNVERIFIED: { label: '未认证', color: 'default' },
  PENDING: { label: '待审核', color: 'processing' },
  VERIFIED: { label: '已认证', color: 'success' },
  REJECTED: { label: '已驳回', color: 'error' },
};

export const VERIFICATION_STATUS_META: Record<VerificationStatus, EnumMeta> = {
  PENDING: { label: '待审核', color: 'processing' },
  APPROVED: { label: '已通过', color: 'success' },
  REJECTED: { label: '已驳回', color: 'error' },
};

export const ACCOUNT_STATUS_META: Record<AccountStatus, EnumMeta> = {
  ACTIVE: { label: '正常', color: 'success' },
  SUSPENDED: { label: '暂停中', color: 'warning' },
  DISABLED: { label: '已停用', color: 'error' },
};

export const ROLE_META: Record<Role, EnumMeta> = {
  STUDENT: { label: '学生', color: 'default' },
  REVIEWER: { label: '审核员', color: 'blue' },
  ADMIN: { label: '管理员', color: 'gold' },
};

// —— 商品（04） ——
export const CONDITION_GRADE_META: Record<string, EnumMeta> = {
  LIKE_NEW: { label: '几乎全新', color: 'success' },
  VERY_GOOD: { label: '九成新', color: 'blue' },
  GOOD: { label: '七成新', color: 'gold' },
  FAIR: { label: '五成新及以下', color: 'default' },
};

export const ITEM_AVAILABILITY_META: Record<string, EnumMeta> = {
  AVAILABLE: { label: '可交易', color: 'success' },
  OCCUPIED: { label: '已预约', color: 'default' },
  RENTING_OUT: { label: '租出中', color: 'default' },
  SOLD: { label: '已售出', color: 'default' },
  OFF_SHELF: { label: '已下架', color: 'warning' },
};

export const ITEM_REVIEW_STATUS_META: Record<string, EnumMeta> = {
  DRAFT: { label: '草稿', color: 'default' },
  PENDING: { label: '待审核', color: 'processing' },
  APPROVED: { label: '已通过', color: 'success' },
  REJECTED: { label: '已驳回', color: 'error' },
};

/** 处罚限制类型（后端 sanction_type）。 */
export const SANCTION_TYPE_LABELS: Record<string, string> = {
  PUBLISH_BAN: '禁止发布',
  ITEM_TAKEDOWN: '商品下架',
  NEW_ORDER_BAN: '禁止下单',
  ACCOUNT_SUSPENDED: '账号暂停',
};

export const SANCTION_LEVEL_LABELS: Record<string, string> = {
  L1: 'L1 轻微',
  L2: 'L2 一般',
  L3: 'L3 较重',
  L4: 'L4 严重',
};
