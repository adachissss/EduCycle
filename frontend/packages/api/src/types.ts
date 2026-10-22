/**
 * 接口类型定义（与 doc/api.md 及后端 DTO 一致）。
 * 约定：Long ID 一律 string；金额整数分；时间 ISO-8601。
 */

export type Page<T> = { items: T[]; page: number; size: number; total: number };

// —— 枚举 ——
export type Role = 'STUDENT' | 'REVIEWER' | 'ADMIN';
export type AuthStatus = 'UNVERIFIED' | 'PENDING' | 'VERIFIED' | 'REJECTED';
export type AccountStatus = 'ACTIVE' | 'SUSPENDED' | 'DISABLED';
export type FilePurpose =
  | 'item_image'
  | 'verification_proof'
  | 'avatar'
  | 'handover_photo'
  | 'handover_video'
  | 'chat_image'
  | 'case_evidence'
  | 'service_voucher';

// —— 账号与认证 ——
export interface ActiveSanction {
  code: string;
  level: string;
  startedAt: string;
  expiresAt: string | null;
  summary: string;
}

export interface MeVerificationView {
  status: AuthStatus;
  reason: string | null;
  submittedAt: string | null;
  reviewedAt: string | null;
}

export interface MeResponse {
  id: string;
  username: string;
  nickname: string;
  avatarFileId: string | null;
  authStatus: AuthStatus;
  accountStatus: AccountStatus;
  role: Role;
  verification: MeVerificationView;
  activeSanctions: ActiveSanction[];
}

export interface LoginUserView {
  id: string;
  username: string;
  nickname: string;
  avatarFileId: string | null;
  authStatus: AuthStatus;
  role: Role;
}

export interface LoginResponse {
  user: LoginUserView;
  accessToken: string;
  refreshToken: string;
  accessExpiresAt: string;
}

export interface TokenPair {
  accessToken: string;
  refreshToken: string;
  accessExpiresAt: string;
}

export interface RegisterRequest {
  username: string;
  password: string;
  nickname: string;
}

export interface RegisterResponse {
  id: string;
  username: string;
  nickname: string;
  authStatus: AuthStatus;
}

export interface VerificationMeResponse {
  status: AuthStatus;
  fullName: string | null;
  studentNoMasked: string | null;
  reason: string | null;
  submittedAt: string | null;
  reviewedAt: string | null;
  proofFileId: string | null;
}

export interface VerificationSubmitRequest {
  fullName: string;
  studentNo: string;
  proofFileId: string;
}

export interface VerificationSubmitResponse {
  id: string;
  status: AuthStatus;
  submittedAt: string;
}

// —— 文件 ——
export interface FileUploadResponse {
  fileId: string;
  mimeType: string;
  sizeBytes: number;
}

// —— 平台 ——
export interface NoticeDto {
  id: string;
  title: string;
  content: string;
  isCurrent: boolean;
  publishedBy: string | null;
  publishedAt: string;
}

export interface UnreadCountResponse {
  count: number;
}

// —— 后台：用户管理 ——
export interface AdminUserListUser {
  id: string;
  username: string;
  nickname: string;
  authStatus: AuthStatus;
  accountStatus: AccountStatus;
  role: Role;
  createdAt: string;
  lastLoginAt: string | null;
}

export interface AdminUserCreateRequest {
  username: string;
  password: string;
  nickname: string;
  role: Role;
}

export interface AdminUserVerificationView {
  status: AuthStatus;
  fullName: string | null;
  studentNoMasked: string | null;
  reason: string | null;
  submittedAt: string | null;
  reviewedAt: string | null;
}

export interface AdminUserDetail {
  user: AdminUserListUser;
  verification: AdminUserVerificationView;
  activeSanctions: ActiveSanction[];
  stats: { items: number; orders: number };
}

export interface AdminUserRecovery {
  credential: string;
  expiresAt: string;
}

export interface AdminUserListParams {
  keyword?: string;
  authStatus?: AuthStatus;
  role?: Role;
  page: number;
  size: number;
}

// —— 后台：认证审核 ——
/** 认证记录状态（与 AuthStatus 区分：PENDING/APPROVED/REJECTED）。 */
export type VerificationStatus = 'PENDING' | 'APPROVED' | 'REJECTED';

export interface AdminVerificationItem {
  id: string;
  userId: string;
  username: string;
  nickname: string;
  fullName: string;
  studentNo: string;
  proofFileId: string;
  submittedAt: string;
}

export interface AdminVerificationListParams {
  status: VerificationStatus;
  page: number;
  size: number;
}

// —— 后台：工作台 ——
export interface AdminOverview {
  pendingVerifications: number;
  pendingItems: number;
  pendingDemands: number;
  openCases: number;
  pendingAppeals: number;
  overduePendingOrders: number;
  newOrders24h: number;
  activeItems: number;
}

// —— 品类（04） ——
export type AttributeType = 'text' | 'select';

export interface CategoryAttribute {
  key: string;
  label: string;
  type: AttributeType;
  /** type=select 时的取值列表。 */
  options?: string[];
  required?: boolean;
}

/** 参考价区间（分）。 */
export interface ReferencePrice {
  saleRange?: [number, number];
  dailyRentRange?: [number, number];
}

/** 学生端品类视图（发布表单渲染）。 */
export interface Category {
  id: string;
  code: string;
  name: string;
  saleEnabled: boolean;
  rentalEnabled: boolean;
  attributeSchema: CategoryAttribute[];
}

/** 管理端品类完整配置。 */
export interface AdminCategory {
  id: string;
  code: string;
  name: string;
  saleEnabled: boolean;
  rentalEnabled: boolean;
  attributeSchema: CategoryAttribute[];
  handoverTemplate: string[];
  referencePrice: ReferencePrice | null;
  sort: number;
}

/** 管理端品类更新（缺省字段不变更；code/name 不可改）。 */
export interface AdminCategoryUpdateRequest {
  saleEnabled?: boolean;
  rentalEnabled?: boolean;
  attributeSchema?: CategoryAttribute[];
  handoverTemplate?: string[];
  referencePrice?: ReferencePrice | null;
  sort?: number;
}

// —— 商品（04） ——
export type ConditionGrade = 'LIKE_NEW' | 'VERY_GOOD' | 'GOOD' | 'FAIR';
export type ItemAvailability = 'AVAILABLE' | 'OCCUPIED' | 'RENTING_OUT' | 'SOLD' | 'OFF_SHELF';
export type ItemReviewStatus = 'DRAFT' | 'PENDING' | 'APPROVED' | 'REJECTED';

/** 商品物主摘要（列表/详情）。 */
export interface ItemOwner {
  id: string;
  nickname: string;
  avatarFileId: string;
  /** 评价聚合（09 未实现期间为 null）。 */
  rating: { avgScore: string; count: number } | null;
}

/** 商品列表项（GET /items）。 */
export interface ItemSummary {
  id: string;
  title: string;
  images: string[];
  categoryId: string;
  categoryName: string;
  conditionGrade: ConditionGrade;
  forSale: boolean;
  salePriceCents: number | null;
  forRent: boolean;
  dailyRentCents: number | null;
  availability: ItemAvailability;
  owner: ItemOwner;
}

/** 我的商品项（GET /items/mine，含审核状态）。 */
export interface MyItem extends ItemSummary {
  reviewStatus: ItemReviewStatus;
  reviewReason: string | null;
}

/** 商品详情（GET /items/{id}）。 */
export interface ItemDetail extends ItemSummary {
  description: string;
  flaws: string;
  accessories: string[];
  attrs: Record<string, string>;
  depositCents: number;
  minRentDays: number | null;
  maxRentDays: number | null;
  serviceFeeCents: number;
  serviceFeeNote: string;
  publishedAt: string | null;
  /** 物主/后台视角返回。 */
  reviewStatus?: ItemReviewStatus;
  reviewReason?: string | null;
}

export interface ItemListParams {
  keyword?: string;
  categoryId?: string;
  /** sale | rent（缺省=全部）。 */
  mode?: 'sale' | 'rent';
  /** 分，仅 mode 明确时有效。 */
  priceMin?: number;
  priceMax?: number;
  page: number;
  size: number;
}

export type MyItemStatus =
  | 'all'
  | 'draft'
  | 'pending'
  | 'approved'
  | 'rejected'
  | 'off_shelf'
  | 'sold'
  | 'occupied'
  | 'renting_out';

/** 发布商品（POST /items）。 */
export interface ItemCreateRequest {
  categoryId: string;
  title: string;
  description?: string;
  conditionGrade: ConditionGrade;
  flaws?: string;
  accessories?: string[];
  imageFileIds?: string[];
  attrs?: Record<string, string>;
  forSale: boolean;
  salePriceCents?: number;
  forRent: boolean;
  dailyRentCents?: number;
  depositCents?: number;
  minRentDays?: number;
  maxRentDays?: number;
  serviceFeeCents?: number;
  serviceFeeNote?: string;
  /** true=提交审核（PENDING），false=保存草稿（DRAFT）。 */
  submit: boolean;
}

/** 编辑商品（PATCH /items/{id}，部分字段，缺省不变更）。 */
export type ItemUpdateRequest = Partial<Omit<ItemCreateRequest, 'submit' | 'categoryId' | 'title' | 'conditionGrade'>> & {
  categoryId?: string;
  title?: string;
  conditionGrade?: ConditionGrade;
};

export interface ItemPublishResponse {
  id: string;
  reviewStatus: ItemReviewStatus;
}

/** 编辑响应（内容类字段变更会回 PENDING）。 */
export interface ItemEditResponse extends ItemPublishResponse {
  availability: ItemAvailability;
}

export interface ItemShelfResponse {
  id: string;
  availability: ItemAvailability;
}

// —— 后台：商品审核 ——
export interface AdminItemListItem {
  id: string;
  title: string;
  categoryId: string;
  categoryName: string;
  conditionGrade: ConditionGrade;
  forSale: boolean;
  salePriceCents: number | null;
  forRent: boolean;
  dailyRentCents: number | null;
  reviewStatus: ItemReviewStatus;
  reviewReason: string | null;
  availability: ItemAvailability;
  createdAt: string;
  publishedAt: string | null;
  images: string[];
  owner: { id: string; username: string; nickname: string; avatarFileId: string };
}

/** 后台商品详情（后端 NON_NULL：可空字段可能缺省；reviewStatus 恒有值）。 */
export interface AdminItemDetail extends Omit<ItemDetail, 'owner' | 'reviewStatus'> {
  reviewStatus: ItemReviewStatus;
  ownerUsername: string;
  owner: ItemOwner;
  reviewedBy?: string | null;
  reviewedAt?: string | null;
  relatedOrderCount: number;
}

export interface AdminItemListParams {
  reviewStatus?: ItemReviewStatus | 'ALL';
  availability?: ItemAvailability;
  categoryId?: string;
  keyword?: string;
  page: number;
  size: number;
}

// —— 求租（03 首页预览用列表项） ——
export interface DemandSummary {
  id: string;
  title: string;
  categoryId: string;
  categoryName: string;
  /** YYYY-MM-DD。 */
  startDate: string;
  returnDate: string;
  maxDailyRentCents: number | null;
  requiredAttrs: Record<string, string>;
  publisher: { id: string; nickname: string; avatarFileId: string };
}

export interface DemandListParams {
  categoryId?: string;
  keyword?: string;
  page: number;
  size: number;
}

// —— 订单（03 首页待办用列表项） ——
export type OrderStage =
  | 'PENDING_RESPONSE'
  | 'AWAITING_HANDOVER'
  | 'RENTING'
  | 'AWAITING_RETURN'
  | 'AWAITING_SETTLEMENT'
  | 'COMPLETED'
  | 'CANCELLED'
  | 'ABNORMAL_CLOSED';

export interface OrderSummary {
  id: string;
  orderNo: string;
  orderType: string;
  stage: OrderStage;
  disputeFlag: boolean;
  itemTitle: string;
  itemImage: string | null;
  counterparty: { id: string; nickname: string };
  totalCents: number;
  createdAt: string;
  updatedAt: string;
}

export interface OrderListParams {
  /** bought | sold | rented | rented_out（缺省=全部）。 */
  tab?: string;
  stage?: OrderStage;
  page: number;
  size: number;
}

// —— 处罚（03 首页横幅） ——
export interface SanctionMineItem {
  id: string;
  level: string;
  type: string;
  reason: string;
  effectiveAt: string;
  /** 为空 = 至人工解除。 */
  expiresAt: string | null;
}

export interface SanctionsMeResponse {
  active: SanctionMineItem[];
  recent: SanctionMineItem[];
}

// —— 会话（04 详情页“联系物主”；05 会话与通知） ——
export interface Conversation {
  id: string;
  kind: 'ITEM' | 'ORDER';
  partner: { id: string; nickname: string; avatarFileId: string };
  item: { id: string; title: string; imageFileId: string | null } | null;
  order: { id: string; orderNo: string; orderType: string; stage: string } | null;
  /** 学生端 HIDDEN 消息 text/fileId 不下发（NON_NULL）。 */
  lastMessage: {
    id: string;
    type: string;
    text: string | null;
    fileId: string | null;
    hidden: boolean;
    createdAt: string;
  } | null;
  unreadCount: number;
  status: string;
}

export interface ConversationCreateRequest {
  kind: 'ITEM' | 'ORDER';
  itemId?: string;
  orderId?: string;
}

export interface ConversationListParams {
  page: number;
  size: number;
}

/** 聊天消息（学生端：HIDDEN 时 text/fileId 缺省；后台视图含原文）。 */
export interface Message {
  id: string;
  senderId: string;
  type: 'TEXT' | 'IMAGE';
  text?: string | null;
  fileId?: string | null;
  hidden: boolean;
  createdAt: string;
}

/** 消息查询响应：messages 按 ID 正序；hasMoreOlder 表示还有更早消息。 */
export interface MessagePage {
  messages: Message[];
  hasMoreOlder: boolean;
}

/** 发送消息：text 与 fileId 二选一；clientMsgId 幂等键。 */
export interface MessageSendRequest {
  text?: string;
  fileId?: string;
  clientMsgId: string;
}

export interface ConversationMessageQuery {
  /** 翻历史（取更早）与 afterId 互斥。 */
  beforeId?: string;
  /** 拉新（取更新）。 */
  afterId?: string;
  /** ≤50，缺省 20。 */
  limit?: number;
}

/** 后台会话排查列表项（双参与者）。 */
export interface AdminConversationItem {
  id: string;
  kind: 'ITEM' | 'ORDER';
  participant1: { id: string; nickname: string; avatarFileId: string };
  participant2: { id: string; nickname: string; avatarFileId: string };
  item: { id: string; title: string; imageFileId: string | null } | null;
  order: { id: string; orderNo: string; orderType: string; stage: string } | null;
  lastMessage: Conversation['lastMessage'];
  status: string;
  createdAt: string;
}

export interface AdminConversationListParams {
  kind?: 'ITEM' | 'ORDER';
  participantId?: string;
  page: number;
  size: number;
}

// —— 通知（05） ——
export interface NotificationItem {
  id: string;
  eventType: string;
  /** ORDER/ITEM/FUND/CASE/SANCTION/VERIFICATION/DEMAND；无关联对象时缺省。 */
  refType?: string | null;
  refId?: string | null;
  title: string;
  body: string;
  readAt: string | null;
  createdAt: string;
}

export interface NotificationListParams {
  unreadOnly?: boolean;
  page: number;
  size: number;
}
