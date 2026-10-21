import { api } from './client';
import type {
  AdminCategory,
  AdminCategoryUpdateRequest,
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
  ConversationCreateRequest,
  DemandListParams,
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
  MyItem,
  MyItemStatus,
  NoticeDto,
  OrderListParams,
  OrderSummary,
  Page,
  RegisterRequest,
  RegisterResponse,
  SanctionsMeResponse,
  TokenPair,
  UnreadCountResponse,
  VerificationMeResponse,
  VerificationSubmitRequest,
  VerificationSubmitResponse,
} from './types';

// —— 认证（公开） ——

export const login = (username: string, password: string) =>
  api.post<LoginResponse>('/auth/login', { username, password });

export const register = (req: RegisterRequest) =>
  api.post<RegisterResponse>('/auth/register', req);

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

// —— 求租（03 首页预览） ——

export const listDemands = (params: DemandListParams) =>
  api.get<Page<DemandSummary>>('/demands', { params });

// —— 订单（03 首页待办；tab 缺省=全部） ——

export const listOrders = (params: OrderListParams) =>
  api.get<Page<OrderSummary>>('/orders', { params });

// —— 处罚（03 首页横幅） ——

export const getMySanctions = () => api.get<SanctionsMeResponse>('/sanctions/me');

// —— 会话（04 详情页联系物主；幂等） ——

export const createConversation = (req: ConversationCreateRequest) =>
  api.post<Conversation>('/conversations', req);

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

export const updateAdminCategory = (id: string, req: AdminCategoryUpdateRequest) =>
  api.put<AdminCategory>(`/admin/categories/${id}`, req);
