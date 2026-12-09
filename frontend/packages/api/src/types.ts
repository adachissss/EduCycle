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
  | 'support_image'
  | 'item_image'
  | 'verification_proof'
  | 'avatar'
  | 'handover_photo'
  | 'handover_video'
  | 'chat_image'
  | 'evidence';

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
  /** 验证码开启时必填（08 §8.2）。 */
  captchaId?: string;
  captchaAnswer?: string;
}

export interface RegisterResponse {
  id: string;
  username: string;
  nickname: string;
  authStatus: AuthStatus;
}

export type CaptchaScene = 'REGISTER' | 'LOGIN';

export interface CaptchaResponse {
  captchaId: string;
  imageDataUrl: string;
  expiresAt: string;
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

/** 全局聊天未读：count=未读消息数，conversationCount=未读会话数。 */
export interface ChatUnreadCountResponse {
  count: number;
  conversationCount: number;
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

/** 管理端品类新增。 */
export interface AdminCategoryCreateRequest extends AdminCategoryUpdateRequest {
  code: string;
  name: string;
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
  /** 占用本商品的订单（OCCUPIED/RENTING_OUT 时非空；待确认租赁约定不占用）。 */
  occupyingOrderId: string | null;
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
  /** available（缺省）| occupied | renting_out | all（可交易+已预约+租出中）。 */
  availability?: 'available' | 'occupied' | 'renting_out' | 'all';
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

// —— 求租（03 首页预览 / 09 求租墙列表项） ——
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
  publisher: { id: string; nickname: string; avatarFileId: string | null };
  createdAt: string;
}

export interface DemandListParams {
  categoryId?: string;
  keyword?: string;
  page: number;
  size: number;
}

// —— 求租（09） ——
export type DemandStatus = 'DRAFT' | 'PENDING' | 'ACTIVE' | 'RESOLVED' | 'CLOSED' | 'EXPIRED';

export interface DemandPublisher {
  id: string;
  nickname: string;
  avatarFileId: string | null;
}

/** 求租需求详情 / 我的求租列表项（GET /demands/{id}、/demands/mine）。 */
export interface Demand {
  id: string;
  title: string;
  purpose: string;
  categoryId: string;
  categoryName: string;
  /** YYYY-MM-DD。 */
  startDate: string;
  /** YYYY-MM-DD。 */
  returnDate: string;
  maxDailyRentCents: number;
  /** key 必须来自品类 attributeSchema。 */
  requiredAttrs: Record<string, string>;
  /** 软条件，仅提示不拦截。 */
  depositBudgetCents: number | null;
  /** 平台面交点 id（未选平台面交点时为 null）。 */
  meetingPlaceId: string | null;
  /** 自定义面交点偏好（与 meetingPlaceId 二选一）。 */
  meetingPlaceText: string | null;
  /** 展示用：平台面交点名称或自定义地点。 */
  meetingPlaceName: string | null;
  /** 有效期 = 归还日期 + 7 天。 */
  expiresAt: string;
  status: DemandStatus;
  /** 驳回退回草稿时保留。 */
  reviewReason: string | null;
  publisher: DemandPublisher;
  createdAt: string;
}

/** 发布 / 修改求租共用（POST /demands、PATCH /demands/{id}）。 */
export interface DemandCreateRequest {
  title: string;
  purpose?: string;
  categoryId: string;
  /** YYYY-MM-DD（≥ 今天）。 */
  startDate: string;
  /** YYYY-MM-DD（> startDate，租期 ≤ 30 天）。 */
  returnDate: string;
  maxDailyRentCents: number;
  requiredAttrs?: Record<string, string>;
  depositBudgetCents?: number;
  /** 平台面交点 id；与 meetingPlaceText 二选一，id 优先。 */
  meetingPlaceId?: string;
  /** 自定义面交点偏好（≤ 40 字）。 */
  meetingPlaceText?: string;
  /** true=提交审核（PENDING），false=保存草稿（DRAFT）。 */
  submit?: boolean;
}

export interface DemandCreateResponse {
  id: string;
  status: DemandStatus;
}

export interface DemandMineListParams {
  /** all / draft / pending / active / resolved / closed / expired。 */
  status?: DemandStatus | 'all';
  page: number;
  size: number;
}

/** 规则匹配候选（硬条件已过滤；unmet 为软条件提示，不拦截）。 */
export interface DemandMatchCandidate {
  itemId: string;
  title: string;
  images: string[];
  dailyRentCents: number;
  depositCents: number;
  matchReasons: string[];
  unmet: string[];
}

export interface DemandMatchResponse {
  candidates: DemandMatchCandidate[];
  count: number;
}

// —— 求租反向联系（物主主动联系求租者） ——

/** POST /demands/{id}/contact */
export interface DemandContactRequest {
  /** 可选带上的商品（本人所有、审核通过、启用出租、当前可租）；不传则先建立求租沟通会话。 */
  itemId?: string;
  /** 可选招呼语（写入会话首条消息）。 */
  message?: string;
}

/** 201 新建 / 200 已存在（幂等返原会话）。 */
export interface DemandContactResponse {
  conversationId: string;
  contactId: string;
}

/** 需求回应（GET /demands/{id}/contacts，发布者/后台可见）。 */
export interface DemandContactItem {
  id: string;
  owner: DemandPublisher;
  /** 联系时可选带上的商品；先沟通未选商品时为 null。 */
  item: {
    id: string;
    title: string;
    image: string | null;
    dailyRentCents: number | null;
  } | null;
  conversationId: string;
  status: 'OPEN' | 'ORDERED' | 'CLOSED';
  orderId: string | null;
  createdAt: string;
}

// —— 后台：求租审核（09） ——
export interface AdminDemandListItem {
  id: string;
  title: string;
  categoryName: string;
  startDate: string;
  returnDate: string;
  maxDailyRentCents: number;
  status: DemandStatus;
  reviewReason: string | null;
  publisherNickname: string;
  createdAt: string;
}

/** 管理端求租详情（GET /admin/demands/{id}，审核 Drawer 用）。 */
export interface AdminDemandDetail {
  id: string;
  title: string;
  purpose: string;
  categoryId: string;
  categoryName: string;
  startDate: string;
  returnDate: string;
  maxDailyRentCents: number;
  requiredAttrs: Record<string, string>;
  depositBudgetCents: number | null;
  meetingPlaceName: string | null;
  expiresAt: string;
  status: DemandStatus;
  reviewReason: string | null;
  /** 审核人昵称（审核过才有值）。 */
  reviewerName: string | null;
  reviewedAt: string | null;
  publisher: DemandPublisher;
  createdAt: string;
}

export interface AdminDemandListParams {
  status?: DemandStatus;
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
  /** 物主响应截止时间（PENDING_RESPONSE 倒计时用，本地展示）。 */
  responseDeadlineAt: string | null;
}

export interface OrderListParams {
  /** bought | sold | rented | rented_out（缺省=全部）。 */
  tab?: string;
  stage?: OrderStage;
  page: number;
  size: number;
}

export interface UserBrief {
  id: string;
  nickname: string;
}

// —— 订单详情 ——
export interface OrderDetailItem {
  id: string;
  title: string;
  image: string | null;
  categoryName: string | null;
}

export interface OrderAmounts {
  unitPriceCents: number | null;
  rentDays: number | null;
  baseRentCents: number | null;
  depositCents: number | null;
  /** 面交处理金额（SALE=最终价；RENTAL=总租金+押金），线下处理。 */
  totalCents: number | null;
}

export interface OrderSchedule {
  startDate: string | null;
  returnDueDate: string | null;
  meetingPlaceId: string | null;
  meetingPlace: string | null;
  meetingTime: string | null;
  returnMeetingPlaceId: string | null;
  returnMeetingPlace: string | null;
  returnMeetingTime: string | null;
}

export interface OrderChangeInline {
  id: string;
  type: string;
  status: string;
  /** 发起方昵称。 */
  proposedBy: string;
  /** 发起方用户 id。 */
  proposedById: string;
  /** 提议内容（按 type 解析：CANCEL reason / RESCHEDULE 面交点+时间 / RETURN_SCHEDULE 归还安排 / AMOUNT_ADJUST 款项字段）。 */
  proposal: Record<string, unknown>;
  /** 拒绝原因（REJECTED 时）。 */
  responseNote: string | null;
  createdAt: string;
}

export interface OrderHandoverInline {
  kind: string;
  revision: number;
  status: string;
  /** 提交人昵称。 */
  submittedBy: string;
  itemState: string | null;
  /** 线下款项处理声明（RETURN 含押金退还/扣减）。 */
  settlementSummary: Record<string, unknown> | null;
  createdAt: string;
}

export interface OrderEvent {
  type: string;
  at: string;
  actorId: string | null;
}

export interface OrderDetail {
  id: string;
  orderNo: string;
  orderType: string;
  stage: OrderStage;
  disputeFlag: boolean;
  sourceDemandId: string | null;
  /** 来源求租摘要（无则 null；订单详情回溯需求）。 */
  sourceDemand?: { id: string; title: string; status: DemandStatus } | null;
  /** 来源商品会话：协商、约定、交接、归还、评价入口均在该会话。 */
  sourceConversationId: string | null;
  /** 历史订单会话（新流程不再创建；旧数据兼容）。 */
  orderConversationId: string | null;
  /** 待确认截止时间（PENDING_RESPONSE 有效）。 */
  responseDeadlineAt: string | null;
  item: OrderDetailItem;
  buyer: UserBrief;
  owner: UserBrief;
  /** 约定发起方用户 ID 与角色（OWNER|BUYER）。 */
  initiatorId: string;
  initiatedBy: 'OWNER' | 'BUYER';
  amounts: OrderAmounts;
  schedule: OrderSchedule;
  /** 约定成交依据（修订/双方确认/锁定/线下处理金额）。 */
  agreement: OrderAgreement;
  handovers: OrderHandoverInline[];
  changes: OrderChangeInline[];
  timeline: OrderEvent[];
  /** 后端按阶段与身份给出：confirm/edit/reject/withdraw/submitHandover/requestReturnChange/proposeCancel。 */
  allowedActions: string[];
}

/** 订单详情内嵌约定摘要（来自下单快照）。 */
export interface OrderAgreement {
  revision: number;
  ownerConfirmed: boolean;
  buyerConfirmed: boolean;
  locked: boolean;
  listPriceCents: number | string | null;
  finalPriceCents: number | string | null;
  baseRentCents: number | string | null;
  depositCents: number | string | null;
  dueAtHandoverCents: number | string | null;
  dueAtReturnCents: number | string | null;
  agreementNote: string | null;
}

// —— 交易约定（05 §3.5，商品会话内任一参与者可发起；金额单位分，双方可修改） ——

/** 发送交易约定：ITEM 会话任一参与者（物主或买方）可发起。 */
export interface TradeAgreementSendRequest {
  /** 求租沟通会话固定 RENTAL；ITEM 会话按商品可选。 */
  orderType: 'SALE' | 'RENTAL';
  /** 求租沟通会话必填：本次约定使用的商品（须为发起方所有）；ITEM 会话忽略。 */
  itemId?: string;
  /** 出售最终价（分，> 0），缺省取商品标价。 */
  finalPriceCents?: number | string;
  /** 租赁总租金（分，> 0），缺省取参考日租×租期。 */
  baseRentCents?: number | string;
  /** 租赁押金（分，≥ 0），缺省取商品押金。 */
  depositCents?: number | string;
  /** 租期（天，1–30），租赁必填。 */
  rentDays?: number;
  /** 起租日期 YYYY-MM-DD，租赁必填。 */
  startDate?: string;
  /** 平台面交点 id；与 meetingPlaceText 二选一，id 优先。 */
  meetingPlaceId?: string;
  /** 自定义面交地点（≤ 40 字）。 */
  meetingPlaceText?: string;
  meetingTime: string;
  /** 归还地点，租赁可空（默认取面交地点）。 */
  returnMeetingPlaceId?: string;
  /** 自定义归还地点（≤ 40 字），留空则同面交地点。 */
  returnMeetingPlaceText?: string;
  /** 归还时间，租赁可空。 */
  returnMeetingTime?: string;
  agreementNote?: string;
  /** 来源求租需求（由需求匹配进入时携带）。 */
  sourceDemandId?: string;
  /** 幂等键（newId()），网络重试复用。 */
  idempotencyKey: string;
}

/** 修改约定：参与者均可；revision 为当前修订号（乐观校验）。 */
export interface TradeAgreementEditRequest {
  revision: number;
  finalPriceCents?: number | string;
  baseRentCents?: number | string;
  depositCents?: number | string;
  rentDays?: number;
  startDate?: string;
  meetingPlaceId?: string;
  meetingPlaceText?: string;
  meetingTime: string;
  returnMeetingPlaceId?: string;
  returnMeetingPlaceText?: string;
  returnMeetingTime?: string;
  agreementNote?: string;
}

/** 约定条件（当前最新）。 */
export interface TradeAgreementTerms {
  listPriceCents: number | string | null;
  finalPriceCents: number | string | null;
  baseRentCents: number | string | null;
  depositCents: number | string | null;
  rentDays: number | null;
  startDate: string | null;
  returnDueDate: string | null;
  meetingPlaceId: string | null;
  meetingPlace: string | null;
  meetingTime: string | null;
  returnMeetingPlaceId: string | null;
  returnMeetingPlace: string | null;
  returnMeetingTime: string | null;
  agreementNote: string | null;
  /** 面交处理金额（出售=最终价；租赁=总租金+押金），线下处理。 */
  dueAtHandoverCents: number | string | null;
  dueAtReturnCents: number | string | null;
  /** 待确认截止时间（PENDING_RESPONSE 有效）。 */
  responseDeadlineAt: string | null;
}

/** 约定记录（卡片与列表）。 */
export interface TradeAgreementSummary {
  id: string;
  orderNo: string;
  orderType: 'SALE' | 'RENTAL';
  stage: OrderStage;
  terms: TradeAgreementTerms;
  /** 约定商品（求租沟通会话由发起时选择）。 */
  itemId: string;
  itemTitle: string;
  agreementRevision: number;
  /** 发起方用户 ID 与角色（OWNER|BUYER）。 */
  initiatorId: string;
  initiatedBy: 'OWNER' | 'BUYER';
  ownerConfirmed: boolean;
  buyerConfirmed: boolean;
  /** 双方已确认同一修订（stage 非 PENDING_RESPONSE）。 */
  locked: boolean;
  createdAt: string;
  allowedActions: string[];
}

/** 商品会话的约定记录（标准分页）+ 当前待双方确认的约定。 */
export interface TradeAgreementListResponse {
  records: Page<TradeAgreementSummary>;
  currentPending: TradeAgreementSummary | null;
}

// —— 聊天交易卡片（TRADE 消息的 trade 字段，订单当前最新状态） ——

export interface TradeCardAgreement {
  listPriceCents: number | string | null;
  finalPriceCents: number | string | null;
  baseRentCents: number | string | null;
  depositCents: number | string | null;
  rentDays: number | null;
  startDate: string | null;
  returnDueDate: string | null;
  meetingPlace: string | null;
  meetingTime: string | null;
  returnMeetingPlace: string | null;
  returnMeetingTime: string | null;
  agreementNote: string | null;
  dueAtHandoverCents: number | string | null;
  dueAtReturnCents: number | string | null;
  responseDeadlineAt: string | null;
  revision: number;
  ownerConfirmedAt: string | null;
  buyerConfirmedAt: string | null;
  locked: boolean;
}

export interface TradeCardHandover {
  id: string;
  kind: string;
  revision: number;
  status: string;
  submittedBy: string;
  itemState: string | null;
  settlementSummary: Record<string, unknown> | null;
}

export interface TradeCardView {
  eventType: string;
  orderId: string;
  /** 关联的交接单/变更单 ID（HANDOVER/CHANGE 类事件）。 */
  targetId: string | null;
  /** 卡片摘要（与消息文本一致）。 */
  summary: string;
  orderType: string;
  /** 事件时刻的阶段（最新事件即当前阶段）。 */
  stage: string;
  itemTitle: string;
  /** 约定发起方用户 ID 与角色（OWNER|BUYER）。 */
  initiatorId: string;
  initiatedBy: 'OWNER' | 'BUYER';
  agreement: TradeCardAgreement | null;
  handover: TradeCardHandover | null;
  allowedActions: string[];
  /** 是否该订单最新事件卡（可操作）；历史卡为 false。 */
  live: boolean;
}

// —— 订单变更（已锁定约定仅支持取消申请） ——
export interface OrderChangeProposal {
  /** CANCEL：取消原因。 */
  reason?: string;
}

// —— 交接单 ——
export interface HandoverChecklistItem {
  label: string;
  result: 'OK' | 'BAD' | 'NA';
  note?: string;
}

export interface HandoverTemplate {
  baseChecklist: string[];
  defects: string[];
  accessories: string[];
  aiExtraItems: string[];
  shootHints: string[];
}

export interface HandoverListItem {
  id: string;
  kind: string;
  revision: number;
  status: string;
  submittedBy: string;
  itemState: string | null;
  /** 线下款项处理声明（RETURN 含押金退还/扣减）。 */
  settlementSummary: Record<string, unknown> | null;
  confirmedBy: string[];
  createdAt: string;
}

export interface HandoverDetail {
  id: string;
  orderId: string;
  kind: string;
  revision: number;
  status: string;
  submittedBy: string;
  checklist: HandoverChecklistItem[];
  flaws: string | null;
  accessories: string[];
  note: string | null;
  itemState: string | null;
  /** 线下款项处理声明（RETURN 含押金退还/扣减）。 */
  settlementSummary: Record<string, unknown> | null;
  confirmedBy: string[];
  photoFileIds: string[];
  videoFileIds: string[];
  createdAt: string;
}

/** 线下款项处理声明：offlineSettled 必填；RETURN 且押金>0 时退还+扣减=押金。 */
export interface SettlementSummary {
  offlineSettled: boolean;
  /** RETURN 且押金>0：退还押金（分）。 */
  depositRefundCents?: number | string;
  /** RETURN 且押金>0：扣减押金（分），>0 时须填 deductionReason。 */
  depositDeductionCents?: number | string;
  deductionReason?: string;
}

export interface HandoverSubmitRequest {
  kind: string;
  checklist: HandoverChecklistItem[];
  flaws?: string;
  accessories: string[];
  fileIds: string[];
  note?: string;
  /** 仅 RETURN 且物主提交。 */
  itemState?: 'AVAILABLE' | 'OFF_SHELF';
  settlementSummary: SettlementSummary;
}

// —— 面交点 ——
export interface MeetingPlace {
  id: string;
  name: string;
  area: string | null;
  note: string | null;
  active: boolean;
}

// —— 订单评价 ——
export interface OrderReviewItem {
  id: string;
  reviewerNickname: string;
  score: number;
  content: string | null;
  status: string;
  createdAt: string;
}

export interface OrderReviewPage {
  items: OrderReviewItem[];
  page: number;
  size: number;
  total: number;
}

// —— 案件（08 数据，06 订单详情纠纷入口） ——
export interface CaseCreateRequest {
  kind: 'DISPUTE' | 'CONTENT_REPORT';
  targetType: 'ORDER' | 'ITEM' | 'MESSAGE' | 'USER' | 'DEMAND';
  targetId: string;
  reasonType: string;
  description?: string;
  evidenceFileIds?: string[];
}

export interface CaseCreateResponse {
  id: string;
}

// —— AI 任务（12 通用） ——
export interface AiTaskCreated {
  taskId: string;
  status: string;
}

export interface AiTaskDetail {
  id: string;
  flowType: string;
  status: string;
  output: Record<string, unknown> | null;
  /** 稳定业务错误码（如 AI_NOT_CONFIGURED / AI_TIMEOUT）。 */
  error: string | null;
  durationMs: number | null;
  createdAt: string;
  finishedAt: string | null;
}

export interface AdminAiTaskListParams {
  flowType?: string;
  status?: string;
  /** ISO-8601 时间，按创建时间过滤。 */
  from?: string;
  to?: string;
  page: number;
  size: number;
}

/** 后台任务监控列表行（12 §3.7；敏感字段后端已裁剪）。 */
export interface AdminAiTaskListItem {
  id: string;
  flowType: string;
  /** 发起人用户 ID。 */
  initiatorId: string | null;
  refType: string | null;
  refId: string | null;
  promptConfigKey: string | null;
  modelId: string | null;
  status: string;
  /** 稳定业务错误码，失败时。 */
  error: string | null;
  durationMs: number | null;
  inputSummary: Record<string, unknown> | null;
  output: Record<string, unknown> | null;
  createdAt: string;
  finishedAt: string | null;
}

// —— 后台订单（06） ——
export interface AdminOrderListParams {
  stage?: string;
  orderType?: string;
  dispute?: boolean;
  buyerId?: string;
  ownerId?: string;
  createdFrom?: string;
  createdTo?: string;
  page: number;
  size: number;
}

export interface AdminOrderListItem {
  id: string;
  orderNo: string;
  orderType: string;
  stage: OrderStage;
  disputeFlag: boolean;
  itemId: string | null;
  itemTitle: string | null;
  buyerId: string;
  buyerName: string;
  ownerId: string;
  ownerName: string;
  totalCents: number;
  createdAt: string;
  updatedAt: string;
}

export interface AdminCaseListItem {
  id: string;
  kind: string;
  reasonType: string;
  status: string;
  refType: string | null;
  refId: string | null;
  orderId: string | null;
  reporterId: string;
  reporterName: string;
  targetUserId: string;
  targetUserName: string;
  description: string;
  evidenceCount: number;
  createdAt: string;
}

export interface AdminCaseListParams {
  kind?: string;
  status?: string;
  reasonType?: string;
  page: number;
  size: number;
}

export interface AbnormalCloseRequest {
  reason: string;
  itemWhereabouts: string;
  itemAvailability: 'AVAILABLE' | 'OFF_SHELF';
  fundSummary: string;
  caseIds?: string[];
}

// —— 案件（08 治理） ——
export interface CaseBriefUser {
  id: string;
  nickname: string;
}

export interface CaseBriefOrder {
  id: string;
  orderNo: string;
  stage: string;
}

/** GET /cases/mine 列表项（学生端）。 */
export interface MyCaseListItem {
  id: string;
  kind: string;
  reasonType: string;
  status: string;
  refType: string | null;
  refId: string | null;
  orderId: string | null;
  reporterId: string;
  reporterName: string;
  description: string;
  createdAt: string;
}

export interface MyCaseListParams {
  tab?: 'REPORTED' | 'INVOLVED';
  page: number;
  size: number;
}

/** GET /cases/{id}（学生端详情；targetUser/order 可能为 null）。 */
export interface CaseDetail {
  id: string;
  kind: string;
  targetType: string;
  targetId: string;
  reasonType: string;
  description: string | null;
  status: string;
  result: string | null;
  reporter: CaseBriefUser | null;
  targetUser: CaseBriefUser | null;
  order: CaseBriefOrder | null;
  evidence: string[];
  createdAt: string;
  resolvedAt: string | null;
}

export interface CaseSanctionBrief {
  id: string;
  level: string;
  type: string;
  reason: string;
  status: string;
  expiresAt: string | null;
  effectiveAt: string | null;
}

export interface CaseAppealBrief {
  id: string;
  sanctionId: string;
  content: string;
  status: string;
  result: string | null;
  reviewNote: string | null;
  submittedAt: string;
}

export interface CaseEventBrief {
  id: string;
  eventType: string;
  fromStage: string | null;
  toStage: string | null;
  reason: string | null;
  createdAt: string;
}

/** GET /admin/cases/{id}（管理端详情）。 */
export interface AdminCaseDetail {
  caseDetail: CaseDetail;
  evidence: string[];
  sanctions: CaseSanctionBrief[];
  appeals: CaseAppealBrief[];
  orderEvents: CaseEventBrief[];
  sanctionIds: string[];
}

/** POST /admin/cases/{id}/process。 */
export interface CaseProcessRequest {
  status: 'PROCESSING' | 'RESOLVED' | 'DISMISSED';
  result?: string;
}

/** POST /admin/cases/{id}/sanction。 */
export interface CaseIssueSanctionRequest {
  level: 'L1' | 'L2' | 'L3' | 'L4';
  sanctionTypes: string[];
  reason: string;
  durationDays?: number;
}

// —— 处罚（03 首页横幅 / 08 治理） ——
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

// —— 处罚 / 申诉（08 管理端） ——
export interface AdminSanctionListItem {
  id: string;
  userId: string;
  userName: string;
  level: string;
  type: string;
  reason: string;
  status: string;
  effectiveAt: string;
  expiresAt: string | null;
  caseId: string | null;
  createdAt: string;
}

export interface AdminSanctionListParams {
  status?: string;
  userId?: string;
  page: number;
  size: number;
}

/** POST /admin/sanctions/{id}/lift */
export interface SanctionLiftRequest {
  reason: string;
}

/** POST /sanctions/{id}/appeals */
export interface AppealSubmitRequest {
  content: string;
  evidenceFileIds?: string[];
}

export interface AppealSubmitResponse {
  id: string;
  status: string;
  reviewDueAt: string;
}

export interface AdminAppealListItem {
  id: string;
  userId: string;
  userName: string;
  userNickname: string;
  sanctionLevel: string;
  sanctionType: string;
  sanctionReason: string;
  content: string;
  evidenceFileIds: string[];
  submittedAt: string;
  reviewDueAt: string;
  overdue: boolean;
  status: string;
}

export interface AdminAppealListParams {
  status?: string;
  page: number;
  size: number;
}

/** POST /admin/appeals/{id}/review */
export interface AppealReviewRequest {
  result: 'UPHOLDED' | 'REDUCED' | 'REVERSED';
  note: string;
  reduced?: {
    level?: string;
    sanctionTypes?: string[];
    durationDays?: number;
  };
}

// —— 会话（04 详情页“联系物主”；05 会话与通知） ——
export interface Conversation {
  id: string;
  kind: 'ITEM' | 'ORDER' | 'DEMAND';
  partner: { id: string; nickname: string; avatarFileId: string };
  item: { id: string; title: string; imageFileId: string | null } | null;
  order: { id: string; orderNo: string; orderType: string; stage: string } | null;
  /** 来源求租（求租沟通 / 需求匹配进入的商品会话）；无则缺省。 */
  sourceDemand?: { id: string; title: string; status: DemandStatus; publisherId: string } | null;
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
  /** DEMAND：求租发布者从匹配发起，需 itemId + sourceDemandId。 */
  kind: 'ITEM' | 'ORDER' | 'DEMAND';
  itemId?: string;
  orderId?: string;
  /** 从求租匹配进入时携带，固化会话来源需求。 */
  sourceDemandId?: string;
}

export interface ConversationListParams {
  page: number;
  size: number;
}

/** 聊天消息（学生端：HIDDEN 时 text/fileId/trade 缺省；后台视图含原文）。 */
export interface Message {
  id: string;
  senderId: string;
  type: 'TEXT' | 'IMAGE' | 'TRADE';
  text?: string | null;
  fileId?: string | null;
  hidden: boolean;
  createdAt: string;
  /** TRADE 卡片：订单当前最新状态；事件或订单缺失时缺省（回退文本展示）。 */
  trade?: TradeCardView | null;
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
  kind: 'ITEM' | 'ORDER' | 'DEMAND';
  participant1: { id: string; nickname: string; avatarFileId: string };
  participant2: { id: string; nickname: string; avatarFileId: string };
  item: { id: string; title: string; imageFileId: string | null } | null;
  order: { id: string; orderNo: string; orderType: string; stage: string } | null;
  sourceDemand?: { id: string; title: string; status: DemandStatus; publisherId: string } | null;
  lastMessage: Conversation['lastMessage'];
  status: string;
  createdAt: string;
}

export interface AdminConversationListParams {
  kind?: 'ITEM' | 'ORDER' | 'DEMAND';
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

// —— 评价（10） ——
export type ReviewStatus = 'VISIBLE' | 'HIDDEN';

/** 用户公开资料（用户主页/评价页头部）。 */
export interface UserProfile {
  id: string;
  nickname: string;
  avatarFileId: string | null;
  /** 校园认证是否已通过。 */
  verified: boolean;
  createdAt: string;
}

/** 用户公开评价项（仅 VISIBLE）。 */
export interface PublicReviewItem {
  score: number;
  content: string | null;
  createdAt: string;
  /** SALE | RENTAL */
  orderType: string;
}

export interface PublicReviewPage {
  items: PublicReviewItem[];
  avgScore: number;
  count: number;
  page: number;
  size: number;
}

/** 后台评价治理列表项。 */
export interface AdminReviewListItem {
  id: string;
  orderId: string;
  orderNo: string;
  reviewerNickname: string;
  targetNickname: string;
  score: number;
  content: string | null;
  status: ReviewStatus;
  createdAt: string;
}

export interface AdminReviewListParams {
  status?: ReviewStatus;
  page: number;
  size: number;
}

// —— 运营统计（10） ——
/** 转化漏斗：同一发布批次 + 当前观察截止。 */
export interface StatsFunnel {
  batch: { from: string; to: string; itemsInBatch: number };
  itemsPublished: number;
  itemsApproved: number;
  consultations: number;
  ordersCreated: number;
  ordersAccepted: number;
  handoversDone: number;
  /** { sale: n, rental: n } */
  completed: Record<string, number>;
}

export interface StatsSummary {
  period: { from: string; to: string };
  /** 平台用户（累计口径）：registered 含未认证，verified 为已认证。 */
  users: { registered: number; verified: number };
  orders: { created: number; completedSale: number; completedRental: number };
  amounts: {
    saleAmountCents: number;
    rentAmountCents: number;
    /** 确认租金 ÷ 计费天数合计；无租赁完成单为 null。 */
    avgDailyRentCents: number | null;
  };
  avgCycleHours: {
    /** 上架至首次完成出售平均小时数；无样本为 null。 */
    sale: number | null;
    /** 上架至首次完成租赁平均小时数；无样本为 null。 */
    firstRental: number | null;
  };
  platform: {
    serviceIncomeCents: number;
    serviceCostCents: number;
    serviceNetCents: number;
  };
  /** rate 为 null 表示区间内无订单。 */
  disputes: { count: number; rate: number | null };
  reviews: { count: number; avgScore: number | null; distribution: Record<string, number> };
  ai: { calls: number; successRate: number | null; avgDurationMs: number | null; adoptions: number };
}

/** 单件资产周转：收益归属物主；未售出时 sale 为 null。 */
export interface ItemLifecycle {
  itemId: string;
  rentals: Array<{ orderNo: string; rentDays: number; rentCents: number; completedAt: string }>;
  sale: { orderNo: string; amountCents: number; completedAt: string } | null;
  totalRentDays: number;
  totalRentCents: number;
  lifecycleTotalCents: number;
}

// —— 台账（11） ——
export type LedgerDirection = 'INCOME' | 'EXPENSE';
/** SALE_PAYMENT | RENT | DEPOSIT | DEPOSIT_RETURN | SERVICE_FEE | ADJUSTMENT */
export type FundType =
  | 'SALE_PAYMENT'
  | 'RENT'
  | 'DEPOSIT'
  | 'DEPOSIT_RETURN'
  | 'SERVICE_FEE'
  | 'ADJUSTMENT';
/** CASH | QR_DIRECT | OFFLINE | DEPOSIT_OFFSET */
export type SettlementMethod = 'CASH' | 'QR_DIRECT' | 'OFFLINE' | 'DEPOSIT_OFFSET';

/** 线下款项台账项。 */
export interface FundLedgerItem {
  orderNo: string;
  fundId: string;
  type: FundType;
  amountCents: number;
  payerNickname: string;
  payeeNickname: string;
  settlement: SettlementMethod;
  /** 收取时点（如"下单时/归还验收后"）。 */
  dueContext: string;
  payerDeclaredAt: string | null;
  payeeConfirmedAt: string | null;
  note: string | null;
}

export interface FundLedgerParams {
  /** 必填，YYYY-MM-DD。 */
  from: string;
  to: string;
  fundType?: FundType;
  orderNo?: string;
  settlement?: SettlementMethod;
  /** 仅双方已确认。 */
  confirmed?: boolean;
  page: number;
  size: number;
}

/** 服务收支台账项。 */
export interface ServiceLedgerItem {
  id: string;
  itemName: string;
  direction: LedgerDirection;
  amountCents: number;
  orderNo: string | null;
  fundId: string | null;
  providerNickname: string;
  payeeNickname: string;
  confirmedByNickname: string | null;
  evidenceFileId: string | null;
  note: string | null;
  createdAt: string;
}

export interface ServiceLedgerParams {
  from: string;
  to: string;
  direction?: LedgerDirection;
  page: number;
  size: number;
}

/** 手工录入成本（仅 EXPENSE，凭证或说明至少其一由服务端校验）。 */
export interface ServiceExpenseRequest {
  itemName: string;
  amountCents: number;
  orderId?: string;
  providerId: string;
  payeeId: string;
  evidenceFileId?: string;
  note?: string;
}

// —— 平台配置（11） ——
export interface AdminMeetingPlace {
  id: string;
  name: string;
  area: string | null;
  note: string | null;
  active: boolean;
  createdAt: string;
}

export interface MeetingPlaceUpsertRequest {
  name: string;
  area?: string;
  note?: string;
}

/** 交易须知版本。 */
export interface AdminNoticeItem {
  id: string;
  title: string;
  content: string;
  isCurrent: boolean;
  publishedBy: string;
  publishedAt: string;
}

export interface NoticePublishRequest {
  title: string;
  content: string;
}

export interface AdminAuditLogItem {
  id: string;
  actor: { id: string; nickname: string };
  action: string;
  targetType: string;
  targetId: string | null;
  reason: string | null;
  createdAt: string;
}

export interface AdminAuditLogParams {
  actorId?: string;
  action?: string;
  /** ISO datetime。 */
  from?: string;
  to?: string;
  page: number;
  size: number;
}
