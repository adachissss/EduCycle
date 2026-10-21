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
