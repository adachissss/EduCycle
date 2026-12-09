import { api } from './client';
import type {
  AdminAiTaskListItem,
  AdminAiTaskListParams,
  AdminAuditLogItem,
  AdminAuditLogParams,
  AdminCategory,
  AdminMeetingPlace,
  AdminNoticeItem,
  AdminReviewListItem,
  AdminReviewListParams,
  CaptchaResponse,
  CaptchaScene,
  FundLedgerItem,
  FundLedgerParams,
  ItemLifecycle,
  MeetingPlaceUpsertRequest,
  NoticePublishRequest,
  ServiceExpenseRequest,
  ServiceLedgerItem,
  ServiceLedgerParams,
  StatsFunnel,
  StatsSummary,
  PublicReviewPage,
  UserProfile,
  AdminCategoryCreateRequest,
  AdminCategoryUpdateRequest,
  AdminConversationItem,
  AdminConversationListParams,
  AdminItemDetail,
  AdminItemListParams,
  AdminItemListItem,
  AdminOverview,
  AdminUserCreateRequest,
  AdminUserDetail,
  AdminUserListParams,
  AdminUserListUser,
  AdminUserRecovery,
  AdminVerificationItem,
  AdminVerificationListParams,
  Category,
  Conversation,
  ChatUnreadCountResponse,
  ConversationCreateRequest,
  ConversationListParams,
  ConversationMessageQuery,
  AdminDemandDetail,
  AdminDemandListItem,
  AdminDemandListParams,
  Demand,
  DemandContactItem,
  DemandContactRequest,
  DemandContactResponse,
  DemandCreateRequest,
  DemandCreateResponse,
  DemandListParams,
  DemandMatchResponse,
  DemandMineListParams,
  DemandSummary,
  FilePurpose,
  FileUploadResponse,
  ItemCreateRequest,
  ItemDetail,
  ItemListParams,
  ItemPublishResponse,
  ItemShelfResponse,
  ItemSummary,
  ItemUpdateRequest,
  LoginResponse,
  MeResponse,
  Message,
  MessagePage,
  MessageSendRequest,
  MyItem,
  MyItemStatus,
  NoticeDto,
  NotificationItem,
  NotificationListParams,
  AbnormalCloseRequest,
  AdminAppealListItem,
  AdminAppealListParams,
  AdminCaseDetail,
  AdminCaseListItem,
  AdminCaseListParams,
  AdminOrderListItem,
  AdminOrderListParams,
  AdminSanctionListItem,
  AdminSanctionListParams,
  AppealReviewRequest,
  AppealSubmitRequest,
  AppealSubmitResponse,
  CaseDetail,
  CaseIssueSanctionRequest,
  CaseProcessRequest,
  MyCaseListParams,
  MyCaseListItem,
  SanctionLiftRequest,
  AiTaskCreated,
  AiTaskDetail,
  CaseCreateRequest,
  CaseCreateResponse,
  HandoverDetail,
  HandoverListItem,
  HandoverSubmitRequest,
  HandoverTemplate,
  MeetingPlace,
  OrderChangeProposal,
  OrderDetail,
  OrderListParams,
  OrderReviewItem,
  OrderReviewPage,
  OrderSummary,
  Page,
  RegisterRequest,
  RegisterResponse,
  TradeAgreementEditRequest,
  TradeAgreementListResponse,
  TradeAgreementSendRequest,
  TradeAgreementSummary,
  SanctionsMeResponse,
  TokenPair,
  UnreadCountResponse,
  VerificationMeResponse,
  VerificationSubmitRequest,
  VerificationSubmitResponse,
} from './types';

// —— 认证（公开） ——

/** 登录验证码（连续失败达阈值后必填；08 §8.2）。 */
export interface LoginCaptcha {
  captchaId: string;
  captchaAnswer: string;
}

export const login = (username: string, password: string, captcha?: LoginCaptcha) =>
  api.post<LoginResponse>('/auth/login', {
    username,
    password,
    ...(captcha ? { captchaId: captcha.captchaId, captchaAnswer: captcha.captchaAnswer } : {}),
  });

export const register = (req: RegisterRequest) =>
  api.post<RegisterResponse>('/auth/register', req);

/** 获取图形验证码（匿名）：登录场景须带 username（08 §8.2）。 */
export const getCaptcha = (scene: CaptchaScene, username?: string) =>
  api.post<CaptchaResponse>('/auth/captcha', { scene, ...(username ? { username } : {}) });

/** 刷新令牌对（内部由刷新队列调用；页面不直接使用）。 */
export const refresh = (refreshToken: string) =>
  api.post<TokenPair>('/auth/refresh', { refreshToken });

/** 退出：吊销当前 refresh；失败不阻塞（调用方忽略错误）。 */
export const logout = (refreshToken?: string) =>
  api.post<void>('/auth/logout', { refreshToken: refreshToken ?? '' });

/** 凭证改密：成功 204，失败 REFRESH_TOKEN_INVALID。 */
export const applyRecovery = (credential: string, newPassword: string) =>
  api.post<void>('/auth/recovery/apply', { credential, newPassword });

// —— 我的 ——

export const getMe = () => api.get<MeResponse>('/me');

export const patchMe = (patch: { nickname?: string; avatarFileId?: string }) =>
  api.patch<void>('/me', patch);

// —— 校园认证（学生） ——

export const getMyVerification = () =>
  api.get<VerificationMeResponse>('/verifications/me');

export const submitVerification = (req: VerificationSubmitRequest) =>
  api.post<VerificationSubmitResponse>('/verifications', req);

// —— 文件 ——

export const uploadFile = (file: File, purpose: FilePurpose) => {
  const form = new FormData();
  form.append('file', file);
  form.append('purpose', purpose);
  return api.post<FileUploadResponse>('/files', form);
};

/** 鉴权读取文件内容（blob，object URL 由组件管理生命周期）。 */
export const getFileBlob = (fileId: string) =>
  api.get<Blob>(`/files/${fileId}/content`, { responseType: 'blob' });

// —— 平台（学生可读） ——

export const getCurrentNotice = () => api.get<NoticeDto>('/notices/current');

export const getUnreadCount = () =>
  api.get<UnreadCountResponse>('/notifications/unread-count');

// —— 通知（05） ——

export const listNotifications = (params: NotificationListParams) =>
  api.get<Page<NotificationItem>>('/notifications', { params });

/** 标记已读 → 204。 */
export const markNotificationRead = (id: string) =>
  api.post<void>(`/notifications/${id}/read`);

/** 全部已读 → 204。 */
export const markAllNotificationsRead = () => api.post<void>('/notifications/read-all');

// —— 后台：工作台 ——

export const getAdminOverview = () => api.get<AdminOverview>('/admin/overview');

// —— 后台：用户管理（ADMIN） ——

export const listAdminUsers = (params: AdminUserListParams) =>
  api.get<Page<AdminUserListUser>>('/admin/users', { params });

export const createAdminUser = (req: AdminUserCreateRequest) =>
  api.post<AdminUserListUser>('/admin/users', req);

export const getAdminUser = (id: string) =>
  api.get<AdminUserDetail>(`/admin/users/${id}`);

export const changeAdminUserRole = (id: string, role: 'REVIEWER' | 'ADMIN') =>
  api.put<AdminUserListUser>(`/admin/users/${id}/role`, { role });

export const changeAdminUserStatus = (id: string, status: 'ACTIVE' | 'SUSPENDED' | 'DISABLED', reason: string) =>
  api.post<AdminUserListUser>(`/admin/users/${id}/status`, { status, reason });

export const issueUserRecovery = (id: string) =>
  api.post<AdminUserRecovery>(`/admin/users/${id}/recovery`);

// —— 后台：认证审核（REVIEWER / ADMIN） ——

export const listAdminVerifications = (params: AdminVerificationListParams) =>
  api.get<Page<AdminVerificationItem>>('/admin/verifications', { params });

export const approveVerification = (id: string) =>
  api.post<void>(`/admin/verifications/${id}/approve`);

export const rejectVerification = (id: string, reason: string) =>
  api.post<void>(`/admin/verifications/${id}/reject`, { reason });

// —— 品类（学生可读 + 发布表单） ——

export const listCategories = () => api.get<Category[]>('/categories');

// —— 商品（04） ——

export const listItems = (params: ItemListParams) =>
  api.get<Page<ItemSummary>>('/items', { params });

export const listMyItems = (status: MyItemStatus = 'all', page = 0, size = 20) =>
  api.get<Page<MyItem>>('/items/mine', { params: { status, page, size } });

export const getItem = (id: string) => api.get<ItemDetail>(`/items/${id}`);

/** 发布；submit=true 进 PENDING，false 存 DRAFT。 */
export const createItem = (req: ItemCreateRequest) =>
  api.post<ItemPublishResponse>('/items', req);

export const updateItem = (id: string, req: ItemUpdateRequest) =>
  api.patch<ItemPublishResponse>(`/items/${id}`, req);

/** 草稿提交审核（仅 DRAFT → PENDING，其余 CONFLICT）。 */
export const publishItem = (id: string) =>
  api.post<ItemPublishResponse>(`/items/${id}/publish`);

/** 上/下架（on=true 上架，需 APPROVED + OFF_SHELF）。 */
export const setItemShelf = (id: string, on: boolean) =>
  api.post<ItemShelfResponse>(`/items/${id}/shelf`, { on });

// —— 求租（03 首页预览 / 09 求租墙） ——

export const listDemands = (params: DemandListParams) =>
  api.get<Page<DemandSummary>>('/demands', { params });

export const createDemand = (req: DemandCreateRequest) =>
  api.post<DemandCreateResponse>('/demands', req);

export const listMyDemands = (params: DemandMineListParams) =>
  api.get<Page<Demand>>('/demands/mine', { params });

export const getDemand = (id: string) => api.get<Demand>(`/demands/${id}`);

/** 规则匹配候选（仅 ACTIVE 且未过期需求；硬条件已过滤）。 */
export const getDemandMatches = (id: string) =>
  api.get<DemandMatchResponse>(`/demands/${id}/matches`);

/** 物主主动联系求租者：201 新建会话 / 200 已有联系记录返回原会话。 */
export const contactDemand = (id: string, req: DemandContactRequest) =>
  api.post<DemandContactResponse>(`/demands/${id}/contact`, req);

/** 需求回应列表（发布者/后台）。 */
export const listDemandContacts = (id: string) =>
  api.get<DemandContactItem[]>(`/demands/${id}/contacts`);

/** 修改：DRAFT 保持草稿；ACTIVE 回到 PENDING 重新审核。 */
export const updateDemand = (id: string, req: DemandCreateRequest) =>
  api.patch<DemandCreateResponse>(`/demands/${id}`, req);

/** 草稿提交审核（清空驳回原因）。 */
export const submitDemand = (id: string) =>
  api.post<DemandCreateResponse>(`/demands/${id}/submit`);

/** 关闭：resolved=true 已满足（RESOLVED），false 关闭（CLOSED）。 */
export const closeDemand = (id: string, resolved?: boolean) =>
  api.post<DemandCreateResponse>(`/demands/${id}/close`, { resolved });

// —— 后台：求租审核（09） ——

export const listAdminDemands = (params: AdminDemandListParams) =>
  api.get<Page<AdminDemandListItem>>('/admin/demands', { params });

export const getAdminDemand = (id: string) =>
  api.get<AdminDemandDetail>(`/admin/demands/${id}`);

/** 通过 → 学生端 ACTIVE 并通知发布者。 */
export const approveAdminDemand = (id: string) =>
  api.post<Record<string, string>>(`/admin/demands/${id}/approve`);

export const rejectAdminDemand = (id: string, reason: string) =>
  api.post<Record<string, string>>(`/admin/demands/${id}/reject`, { reason });

export const closeAdminDemand = (id: string, reason: string) =>
  api.post<Record<string, string>>(`/admin/demands/${id}/close`, { reason });

// —— 订单（03 首页待办；tab 缺省=全部） ——

export const listOrders = (params: OrderListParams) =>
  api.get<Page<OrderSummary>>('/orders', { params });

// —— 订单：详情 / 动作（05） ——
export const getOrder = (id: string) => api.get<OrderDetail>(`/orders/${id}`);

/** 确认约定：对当前修订号的确认；双方确认同一修订后锁定。 */
export const acceptOrder = (id: string, revision: number) =>
  api.post<void>(`/orders/${id}/accept`, { revision });

export const rejectOrder = (id: string, reason: string) =>
  api.post<void>(`/orders/${id}/reject`, { reason });

export const withdrawOrder = (id: string) => api.post<void>(`/orders/${id}/withdraw`);

// —— 交易约定（05 §3.5，商品会话内由卖家发起；双方可修改） ——

/** 发送约定：仅卖家（物主）可发起。 */
export const sendTradeAgreement = (conversationId: string, req: TradeAgreementSendRequest) =>
  api.post<TradeAgreementSummary>(`/conversations/${conversationId}/agreements`, req);

/** 修改约定：参与者均可；revision 乐观校验，修改清空双方确认。 */
export const editTradeAgreement = (conversationId: string, agreementId: string, req: TradeAgreementEditRequest) =>
  api.patch<TradeAgreementSummary>(`/conversations/${conversationId}/agreements/${agreementId}`, req);

/** 约定记录 + 当前待确认约定（标准分页）。 */
export const listTradeAgreements = (conversationId: string, page = 0, size = 10) =>
  api.get<TradeAgreementListResponse>(`/conversations/${conversationId}/agreements`, {
    params: { page, size },
  });

export const proposeChange = (req: { orderId: string; changeType: string; proposal: OrderChangeProposal }) =>
  api.post<void>('/orders/changes', req);

export const acceptChange = (id: string) => api.post<void>(`/orders/changes/${id}/accept`);

export const rejectChange = (id: string, reason: string) =>
  api.post<void>(`/orders/changes/${id}/reject`, { reason });

export const withdrawChange = (id: string) => api.post<void>(`/orders/changes/${id}/withdraw`);

// —— 交接单（07） ——
export const listOrderHandovers = (orderId: string) =>
  api.get<HandoverListItem[]>(`/orders/${orderId}/handovers`);

export const getHandoverTemplate = (orderId: string, kind: string) =>
  api.get<HandoverTemplate>('/handovers/template', { params: { orderId, kind } });

export const submitHandover = (orderId: string, req: HandoverSubmitRequest) =>
  api.post<void>(`/orders/${orderId}/handovers`, req);

export const getHandover = (id: string) => api.get<HandoverDetail>(`/handovers/${id}`);

export const confirmHandover = (id: string) => api.post<void>(`/handovers/${id}/confirm`);

// —— 订单评价（10 数据，06 详情内提交） ——
export const listOrderReviews = (orderId: string, page = 0, size = 10) =>
  api.get<OrderReviewPage>(`/orders/${orderId}/reviews`, { params: { page, size } });

export const createOrderReview = (orderId: string, req: { score: number; content?: string }) =>
  api.post<OrderReviewItem>(`/orders/${orderId}/reviews`, req);

// —— 面交点 ——
export const listMeetingPlaces = () => api.get<MeetingPlace[]>('/meeting-places');

// —— 案件（08 数据，06 订单详情纠纷入口） ——
export const createCase = (req: CaseCreateRequest) => api.post<CaseCreateResponse>('/cases', req);

export const listMyCases = (params: MyCaseListParams) => api.get<Page<MyCaseListItem>>('/cases/mine', { params });

export const getCase = (id: string) => api.get<CaseDetail>(`/cases/${id}`);

export const submitAppeal = (sanctionId: string, req: AppealSubmitRequest) =>
  api.post<AppealSubmitResponse>(`/sanctions/${sanctionId}/appeals`, req);

// —— 后台案件处理（08） ——
export const getAdminCase = (id: string) => api.get<AdminCaseDetail>(`/admin/cases/${id}`);

export const processCase = (id: string, req: CaseProcessRequest) =>
  api.post<Record<string, string>>(`/admin/cases/${id}/process`, req);

export const issueCaseSanction = (id: string, req: CaseIssueSanctionRequest) =>
  api.post<Record<string, unknown>>(`/admin/cases/${id}/sanction`, req);

// —— 后台处罚 / 申诉（08） ——
export const listAdminSanctions = (params: AdminSanctionListParams) =>
  api.get<Page<AdminSanctionListItem>>('/admin/sanctions', { params });

export const liftSanction = (id: string, req: SanctionLiftRequest) =>
  api.post<Record<string, string>>(`/admin/sanctions/${id}/lift`, req);

export const listAdminAppeals = (params: AdminAppealListParams) =>
  api.get<Page<AdminAppealListItem>>('/admin/appeals', { params });

export const reviewAppeal = (id: string, req: AppealReviewRequest) =>
  api.post<Record<string, string>>(`/admin/appeals/${id}/review`, req);

// —— AI 任务（12 通用） ——
export const createAiTask = (flowType: string, input: Record<string, unknown>, refType?: string, refId?: string) =>
  api.post<AiTaskCreated>('/ai/tasks', { flowType, refType, refId, input });

export const getAiTask = (id: string) => api.get<AiTaskDetail>(`/ai/tasks/${id}`);

/** 后台任务监控（12 §3.7）。 */
export const listAdminAiTasks = (params: AdminAiTaskListParams) =>
  api.get<Page<AdminAiTaskListItem>>('/admin/ai/tasks', { params });

// —— 后台订单（06） ——
export const listAdminOrders = (params: AdminOrderListParams) =>
  api.get<Page<AdminOrderListItem>>('/admin/orders', { params });

export const getAdminOrder = (id: string) => api.get<OrderDetail>(`/admin/orders/${id}`);

// —— 管理端案件（订单监控关联） ——
export const listAdminCases = (params: AdminCaseListParams) =>
  api.get<Page<AdminCaseListItem>>('/admin/cases', { params });

export const abnormalCloseOrder = (id: string, req: AbnormalCloseRequest) =>
  api.post<void>(`/admin/orders/${id}/abnormal-close`, req);

// —— 处罚（03 首页横幅） ——

export const getMySanctions = () => api.get<SanctionsMeResponse>('/sanctions/me');

// —— 会话（04 详情页联系物主；05 会话与通知；幂等） ——

export const createConversation = (req: ConversationCreateRequest) =>
  api.post<Conversation>('/conversations', req);

export const listConversations = (params: ConversationListParams) =>
  api.get<Page<Conversation>>('/conversations', { params });

/** 全局聊天未读 {count, conversationCount}（导航角标；与列表未读同口径）。 */
export const getChatUnreadCount = () =>
  api.get<ChatUnreadCountResponse>('/conversations/unread-count');

/** 单会话详情（对方、关联对象、未读数；详情页刷新后自足）。 */
export const getConversation = (id: string) => api.get<Conversation>(`/conversations/${id}`);

/** 后台单会话详情（参与者、关联对象、最近消息）。 */
export const getAdminConversation = (id: string) =>
  api.get<AdminConversationItem>(`/admin/conversations/${id}`);

/** 消息查询：beforeId 翻历史 / afterId 拉新 / 缺省最新 limit 条。 */
export const listConversationMessages = (
  conversationId: string,
  query: ConversationMessageQuery = {},
) =>
  api.get<MessagePage>(`/conversations/${conversationId}/messages`, {
    params: {
      beforeId: query.beforeId,
      afterId: query.afterId,
      limit: query.limit ?? 20,
    },
  });

/** 发送消息（201 新建；同 clientMsgId 重发 200 返回原消息）。 */
export const sendMessage = (conversationId: string, req: MessageSendRequest) =>
  api.post<Message>(`/conversations/${conversationId}/messages`, req);

/** 已读游标（只进不退）→ 204。 */
export const markConversationRead = (conversationId: string, messageId: string) =>
  api.post<void>(`/conversations/${conversationId}/read`, { messageId });

// —— 后台：商品审核（REVIEWER / ADMIN） ——

export const listAdminItems = (params: AdminItemListParams) =>
  api.get<Page<AdminItemListItem>>('/admin/items', { params });

export const getAdminItem = (id: string) =>
  api.get<AdminItemDetail>(`/admin/items/${id}`);

/** 通过/驳回/下架均 204 无体。 */
export const approveAdminItem = (id: string) =>
  api.post<void>(`/admin/items/${id}/approve`);

export const rejectAdminItem = (id: string, reason: string) =>
  api.post<void>(`/admin/items/${id}/reject`, { reason });

export const takedownAdminItem = (id: string, reason: string) =>
  api.post<void>(`/admin/items/${id}/takedown`, { reason });

// —— 后台：品类配置（ADMIN） ——

export const listAdminCategories = () => api.get<AdminCategory[]>('/admin/categories');

export const createAdminCategory = (req: AdminCategoryCreateRequest) =>
  api.post<AdminCategory>('/admin/categories', req);

export const updateAdminCategory = (id: string, req: AdminCategoryUpdateRequest) =>
  api.put<AdminCategory>(`/admin/categories/${id}`, req);

// —— 后台：会话监管（REVIEWER / ADMIN，05） ——

export const listAdminConversations = (params: AdminConversationListParams) =>
  api.get<Page<AdminConversationItem>>('/admin/conversations', { params });

/** 全量消息（含 HIDDEN 原文），游标翻页。 */
export const listAdminConversationMessages = (
  conversationId: string,
  query: { beforeId?: string; limit?: number } = {},
) =>
  api.get<MessagePage>(`/admin/conversations/${conversationId}/messages`, {
    params: { beforeId: query.beforeId, limit: query.limit ?? 20 },
  });

/** 商品会话的交易约定记录（含当前待确认约定）。 */
export const listAdminConversationAgreements = (conversationId: string, page = 0, size = 10) =>
  api.get<TradeAgreementListResponse>(`/admin/conversations/${conversationId}/agreements`, {
    params: { page, size },
  });

/** 隐藏消息（原因必填）→ 204。 */
export const hideAdminMessage = (messageId: string, reason: string) =>
  api.post<void>(`/admin/messages/${messageId}/hide`, { reason });

/** 恢复显示 → 204。 */
export const showAdminMessage = (messageId: string) =>
  api.post<void>(`/admin/messages/${messageId}/show`);

// —— 10 评价与统计 ——
/** 用户公开资料（评价页头部；404 = 用户不存在）。 */
export const getUserProfile = (userId: string) => api.get<UserProfile>(`/users/${userId}`);

/** 公开主页：该用户的在售/在租商品（APPROVED + AVAILABLE）。 */
export const listUserItems = (userId: string, page = 0, size = 6) =>
  api.get<Page<ItemSummary>>(`/users/${userId}/items`, { params: { page, size } });

/** 公开主页：该用户 ACTIVE 且未过期的求租。 */
export const listUserDemands = (userId: string, page = 0, size = 6) =>
  api.get<Page<DemandSummary>>(`/users/${userId}/demands`, { params: { page, size } });

/** 用户公开评价（仅 VISIBLE；404 = 用户不存在）。 */
export const listUserReviews = (userId: string, page = 0, size = 10) =>
  api.get<PublicReviewPage>(`/users/${userId}/reviews`, { params: { page, size } });

export const listAdminReviews = (params: AdminReviewListParams) =>
  api.get<Page<AdminReviewListItem>>('/admin/reviews', { params });

/** 隐藏（原因必填）。 */
export const hideAdminReview = (id: string, reason: string) =>
  api.post<{ status: string }>(`/admin/reviews/${id}/hide`, { reason });

/** 恢复显示。 */
export const showAdminReview = (id: string) =>
  api.post<{ status: string }>(`/admin/reviews/${id}/show`);

export const getStatsFunnel = (from: string, to: string) =>
  api.get<StatsFunnel>('/admin/reports/funnel', { params: { from, to } });

export const getStatsSummary = (from: string, to: string, includeDemo = false) =>
  api.get<StatsSummary>('/admin/reports/summary', { params: { from, to, includeDemo } });

export const getItemLifecycle = (itemId: string) =>
  api.get<ItemLifecycle>('/admin/reports/item-lifecycle', { params: { itemId } });

// —— 11 台账与平台 ——
export const listFundLedger = (params: FundLedgerParams) =>
  api.get<Page<FundLedgerItem>>('/admin/ledger/funds', { params });

export const listServiceLedger = (params: ServiceLedgerParams) =>
  api.get<Page<ServiceLedgerItem>>('/admin/ledger/service', { params });

/** 手工录入成本（仅 EXPENSE，凭证或说明至少其一）。 */
export const createServiceExpense = (req: ServiceExpenseRequest) =>
  api.post<ServiceLedgerItem>('/admin/ledger/service', req);

/** 台账 CSV 导出（FUNDS | SERVICE | ORDERS），blob 下载；文件名取 Content-Disposition。 */
export async function exportLedgerCsv(
  type: 'FUNDS' | 'SERVICE' | 'ORDERS',
  from: string,
  to: string,
  extra: Record<string, string | number | boolean | undefined> = {},
): Promise<{ blob: Blob; filename: string }> {
  const res = await api.getRaw<Blob>('/admin/ledger/export', {
    params: { type, from, to, ...extra },
    responseType: 'blob',
  });
  const cd = res.headers['content-disposition'] as string | undefined;
  const m = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(cd ?? '');
  const filename = m?.[1] ? decodeURIComponent(m[1]) : `export-${type.toLowerCase()}-${from}_${to}.csv`;
  return { blob: res.data, filename };
}

/** 运营汇总统计 CSV 导出，blob 下载；文件名取 Content-Disposition。 */
export async function exportSummaryCsv(
  from: string,
  to: string,
  includeDemo: boolean,
): Promise<{ blob: Blob; filename: string }> {
  const res = await api.getRaw<Blob>('/admin/reports/summary/export', {
    params: { from, to, includeDemo },
    responseType: 'blob',
  });
  const cd = res.headers['content-disposition'] as string | undefined;
  const m = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(cd ?? '');
  const filename = m?.[1] ? decodeURIComponent(m[1]) : `summary-${from}_${to}.csv`;
  return { blob: res.data, filename };
}

/** 触发浏览器下载。 */
export function downloadBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

export const listAdminMeetingPlaces = () =>
  api.get<AdminMeetingPlace[]>('/admin/meeting-places');

export const createAdminMeetingPlace = (req: MeetingPlaceUpsertRequest) =>
  api.post<AdminMeetingPlace>('/admin/meeting-places', req);

export const updateAdminMeetingPlace = (id: string, req: MeetingPlaceUpsertRequest) =>
  api.put<AdminMeetingPlace>(`/admin/meeting-places/${id}`, req);

export const setAdminMeetingPlaceActive = (id: string, active: boolean) =>
  api.put<AdminMeetingPlace>(`/admin/meeting-places/${id}/active`, { active });

export const listAdminNotices = () => api.get<AdminNoticeItem[]>('/admin/notices');

export const publishAdminNotice = (req: NoticePublishRequest) =>
  api.post<AdminNoticeItem>('/admin/notices', req);

export const listAdminAuditLogs = (params: AdminAuditLogParams) =>
  api.get<Page<AdminAuditLogItem>>('/admin/audit-logs', { params });
