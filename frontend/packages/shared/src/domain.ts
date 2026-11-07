import type { AccountStatus, AuthStatus, FeedbackCategory, Role, VerificationStatus } from '@educycle/api';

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

// —— 求租（09） ——
export const DEMAND_STATUS_META: Record<string, EnumMeta> = {
  DRAFT: { label: '草稿', color: 'default' },
  PENDING: { label: '待审核', color: 'processing' },
  ACTIVE: { label: '生效中', color: 'success' },
  RESOLVED: { label: '已解决', color: 'green' },
  CLOSED: { label: '已关闭', color: 'default' },
  EXPIRED: { label: '已过期', color: 'warning' },
};

// —— 会话与通知（05） ——

/** 会话类型（kind）。 */
export const CONVERSATION_KIND_META: Record<string, EnumMeta> = {
  ITEM: { label: '商品咨询', color: 'blue' },
  ORDER: { label: '订单会话', color: 'cyan' },
  DEMAND: { label: '求租沟通', color: 'geekblue' },
};

/** 消息可见状态（后台监管视图）。 */
export const MESSAGE_VISIBILITY_META: Record<string, EnumMeta> = {
  VISIBLE: { label: '可见', color: 'default' },
  HIDDEN: { label: '已隐藏', color: 'warning' },
};

/** 通知关联对象类型（点击跳转用，文案用于列表标签）。 */
export const NOTIFICATION_REF_META: Record<string, EnumMeta> = {
  TICKET: { label: '反馈工单', color: 'blue' },
  ORDER: { label: '订单', color: 'blue' },
  ITEM: { label: '商品', color: 'cyan' },
  FUND: { label: '款项', color: 'gold' },
  CASE: { label: '案件', color: 'purple' },
  SANCTION: { label: '处罚', color: 'volcano' },
  VERIFICATION: { label: '认证', color: 'green' },
  DEMAND: { label: '求租', color: 'geekblue' },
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

/** 处罚等级 → 可选处罚类型（与后端矩阵一致；L1 仅留痕）。 */
export const SANCTION_TYPE_MATRIX: Record<string, string[]> = {
  L1: [],
  L2: ['ITEM_TAKEDOWN', 'PUBLISH_BAN'],
  L3: ['NEW_ORDER_BAN', 'PUBLISH_BAN', 'ITEM_TAKEDOWN'],
  L4: ['ACCOUNT_SUSPENDED', 'ITEM_TAKEDOWN', 'PUBLISH_BAN', 'NEW_ORDER_BAN'],
};

/** 处罚级别（含适用情形，管理端处罚区展示）。 */
export const SANCTION_LEVEL_META: Record<string, EnumMeta & { hint?: string }> = {
  L1: { label: 'L1 提醒整改', color: 'default', hint: '仅留痕提醒，不限制能力' },
  L2: { label: 'L2 下架限权', color: 'warning', hint: '商品下架 / 限制发布，1-3 天' },
  L3: { label: 'L3 限制交易', color: 'orange', hint: '限制新订单 / 限制发布 / 商品下架，7 天' },
  L4: { label: 'L4 暂停清退', color: 'error', hint: '账号暂停，至人工撤销' },
};

export const SANCTION_STATUS_META: Record<string, EnumMeta> = {
  ACTIVE: { label: '生效中', color: 'volcano' },
  EXPIRED: { label: '已到期', color: 'default' },
  LIFTED: { label: '已解除', color: 'green' },
};

// —— 治理（08 案件/申诉） ——

export const CASE_KIND_META: Record<string, EnumMeta> = {
  CONTENT_REPORT: { label: '内容举报', color: 'purple' },
  DISPUTE: { label: '履约纠纷', color: 'volcano' },
};

export const CASE_STATUS_META: Record<string, EnumMeta> = {
  OPEN: { label: '待处理', color: 'processing' },
  PROCESSING: { label: '处理中', color: 'blue' },
  RESOLVED: { label: '已处理', color: 'success' },
  DISMISSED: { label: '已驳回', color: 'default' },
};

/** 举报/纠纷理由（10 类）。 */
export const REASON_TYPE_META: Record<string, EnumMeta> = {
  PROHIBITED: { label: '违禁品', color: 'error' },
  LOW_PRICE_BAIT: { label: '低价引流', color: 'orange' },
  OFFLINE_INDUCE: { label: '诱导站外', color: 'volcano' },
  SPAM: { label: '刷屏', color: 'gold' },
  MISMATCH: { label: '与描述不符', color: 'warning' },
  NO_SHOW: { label: '爽约', color: 'warning' },
  DAMAGE: { label: '物品损坏', color: 'orange' },
  FRAUD: { label: '涉诈', color: 'error' },
  PRIVACY: { label: '隐私泄露', color: 'purple' },
  OTHER: { label: '其他', color: 'default' },
};

/** 案件目标对象类型（文案用于列表/详情目标展示）。 */
export const CASE_TARGET_TYPE_META: Record<string, EnumMeta> = {
  ITEM: { label: '商品', color: 'cyan' },
  DEMAND: { label: '求租', color: 'geekblue' },
  ORDER: { label: '订单', color: 'blue' },
  USER: { label: '用户', color: 'default' },
  MESSAGE: { label: '聊天消息', color: 'default' },
};

export const APPEAL_STATUS_META: Record<string, EnumMeta> = {
  PENDING: { label: '待复核', color: 'processing' },
  REVIEWED: { label: '已复核', color: 'success' },
};

export const APPEAL_RESULT_META: Record<string, EnumMeta> = {
  UPHOLDED: { label: '维持', color: 'default' },
  REDUCED: { label: '减轻', color: 'warning' },
  REVERSED: { label: '撤销', color: 'success' },
};

// —— 订单（06） ——
export const ORDER_STAGE_META: Record<string, EnumMeta> = {
  PENDING_RESPONSE: { label: '待响应', color: 'processing' },
  AWAITING_HANDOVER: { label: '待交接', color: 'blue' },
  RENTING: { label: '租出中', color: 'geekblue' },
  AWAITING_RETURN: { label: '待归还', color: 'cyan' },
  AWAITING_SETTLEMENT: { label: '待结算', color: 'gold' },
  COMPLETED: { label: '已完成', color: 'success' },
  CANCELLED: { label: '已取消', color: 'default' },
  ABNORMAL_CLOSED: { label: '异常关闭', color: 'error' },
};

export const ORDER_TYPE_META: Record<string, EnumMeta> = {
  SALE: { label: '出售', color: 'blue' },
  RENTAL: { label: '租赁', color: 'geekblue' },
};

/** 订单阶段展示文案：租赁约定待确认显示“待物主确认约定”（商品未锁定）。 */
export function orderStageLabel(stage: string, orderType?: string): string {
  if (orderType === 'RENTAL' && stage === 'PENDING_RESPONSE') {
    return '待物主确认约定';
  }
  return ORDER_STAGE_META[stage]?.label ?? stage;
}

/** 订单阶段颜色（与 ORDER_STAGE_META 一致）。 */
export function orderStageColor(stage: string): string {
  return ORDER_STAGE_META[stage]?.color ?? 'default';
}

/** 订单时间线事件 → 文案（06 §3.3 ⑨）。 */
export const ORDER_EVENT_META: Record<string, string> = {
  AGREEMENT_SUBMITTED: '租赁约定已提交',
  ORDER_CREATED: '订单已创建',
  ORDER_ACCEPTED: '物主已接单',
  ORDER_REJECTED: '物主已拒单',
  ORDER_WITHDRAWN: '买方已撤单',
  ORDER_CANCELLED: '订单已取消',
  ORDER_CANCELLED_OWNER: '物主已取消',
  ORDER_RENTING: '进入租出中',
  ORDER_COMPLETED: '订单已完成',
  ORDER_COMPLETED_OWNER: '订单已完成',
  ORDER_ABNORMAL_CLOSED: '订单被异常关闭',
  ORDER_ABNORMAL_CLOSED_O: '订单被异常关闭',
  HANDOVER_SUBMITTED: '交接单已提交',
  HANDOVER_PENDING: '交接单待确认',
  HANDOVER_CONFIRMED: '交接单已确认',
  CHANGE_PROPOSED: '变更已提议',
  CHANGE_ACCEPTED: '变更已被接受',
  CHANGE_REJECTED: '变更被拒绝',
  CHANGE_WITHDRAWN: '变更已撤回',
  FUND_ADDED: '款项已新增',
  FUND_ADJUSTED: '款项已调整',
  FUND_DECLARED: '已声明线下支付',
  FUND_CONFIRMED: '已确认线下收到',
  FUND_DISPUTED: '款项提出异议',
  FUND_DISPUTED_P: '款项提出异议',
  FUND_DISPUTED_R: '款项提出异议',
  FUND_RESOLVED: '款项异议已解决',
  FUND_WITHDRAWN: '款项声明已撤回',
};

// —— 变更（06） ——
export const CHANGE_TYPE_META: Record<string, EnumMeta> = {
  CANCEL: { label: '取消订单', color: 'default' },
  RESCHEDULE: { label: '改约面交', color: 'blue' },
  RETURN_SCHEDULE: { label: '归还变更', color: 'cyan' },
  AMOUNT_ADJUST: { label: '金额调整', color: 'gold' },
};

export const CHANGE_STATUS_META: Record<string, EnumMeta> = {
  PENDING: { label: '待处理', color: 'processing' },
  ACCEPTED: { label: '已接受', color: 'success' },
  REJECTED: { label: '已拒绝', color: 'error' },
  WITHDRAWN: { label: '已撤回', color: 'default' },
};

// —— 交接（07） ——
export const HANDOVER_KIND_META: Record<string, EnumMeta> = {
  SALE: { label: '出售交接', color: 'blue' },
  RENT_OUT: { label: '租出交接', color: 'geekblue' },
  RETURN: { label: '归还验收', color: 'cyan' },
};

export const HANDOVER_STATUS_META: Record<string, EnumMeta> = {
  SUBMITTED: { label: '待对方确认', color: 'processing' },
  CONFIRMED: { label: '双方已确认', color: 'success' },
  SUPERSEDED: { label: '已修订', color: 'default' },
};

/** 交接单物品状态（RETURN 物主提交）。 */
export const HANDOVER_ITEM_STATE_META: Record<string, EnumMeta> = {
  AVAILABLE: { label: '归还后可再次出租', color: 'success' },
  OFF_SHELF: { label: '待清洁或维修', color: 'warning' },
};

/** 检查项结果。 */
export const HANDOVER_RESULT_META: Record<string, EnumMeta> = {
  OK: { label: '无异常', color: 'success' },
  BAD: { label: '有异常', color: 'error' },
  NA: { label: '不适用', color: 'default' },
};

// —— 款项（07） ——
export const FUND_TYPE_META: Record<string, EnumMeta> = {
  SALE_PAYMENT: { label: '货款', color: 'blue' },
  RENT: { label: '租金', color: 'geekblue' },
  DEPOSIT: { label: '押金', color: 'gold' },
  DEPOSIT_RETURN: { label: '退还押金', color: 'green' },
  SERVICE_FEE: { label: '服务费', color: 'purple' },
  ADJUSTMENT: { label: '调整', color: 'default' },
};

export const SETTLEMENT_META: Record<string, EnumMeta> = {
  CASH: { label: '现金', color: 'default' },
  QR_DIRECT: { label: '当面扫码直付', color: 'blue' },
  OFFLINE: { label: '其他线下', color: 'default' },
  DEPOSIT_OFFSET: { label: '押金抵扣', color: 'gold' },
};

/** 款项收取时点。 */
export const DUE_CONTEXT_META: Record<string, string> = {
  AT_HANDOVER: '面交时收取',
  AT_RETURN: '归还时收取',
};

/** 评价治理状态。 */
export const REVIEW_STATUS_META: Record<string, EnumMeta> = {
  VISIBLE: { label: '显示中', color: 'success' },
  HIDDEN: { label: '已隐藏', color: 'default' },
};

/** 服务台账方向。 */
export const LEDGER_DIRECTION_META: Record<string, EnumMeta> = {
  INCOME: { label: '收入', color: 'success' },
  EXPENSE: { label: '支出', color: 'error' },
};

/** 快捷匿名反馈类型。 */
export const FEEDBACK_CATEGORY_META: Record<FeedbackCategory, EnumMeta> = {
  BUG: { label: '问题反馈', color: 'red' },
  SUGGESTION: { label: '功能建议', color: 'blue' },
  OTHER: { label: '其他', color: 'default' },
};
