import { api } from './client';
import type {
  AdminOverview,
  AdminUserCreateRequest,
  AdminUserDetail,
  AdminUserListParams,
  AdminUserListUser,
  AdminUserRecovery,
  AdminVerificationItem,
  AdminVerificationListParams,
  FilePurpose,
  FileUploadResponse,
  LoginResponse,
  MeResponse,
  NoticeDto,
  Page,
  RegisterRequest,
  RegisterResponse,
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
