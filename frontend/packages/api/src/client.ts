import axios, { AxiosError, AxiosInstance, InternalAxiosRequestConfig } from 'axios';
import type { TokenPair } from './types';

/** 业务错误：保留后端 {code, message, traceId}，不丢 code。 */
export class ApiError extends Error {
  readonly code: string;
  readonly traceId: string | null;
  readonly status: number;

  constructor(status: number, code: string, message: string, traceId: string | null) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.traceId = traceId;
  }
}

export function isApiError(err: unknown): err is ApiError {
  return err instanceof ApiError;
}

/** 从任意错误提取 code（页面分支用）。 */
export function errorCode(err: unknown): string {
  if (isApiError(err)) return err.code;
  if (err instanceof Error) return 'UNKNOWN';
  return 'UNKNOWN';
}

/** 会话桥：由应用注入（token 存取 + 会话失效回调），两端各自实现、存储键隔离。 */
export interface SessionBridge {
  getTokens(): TokenPair | null;
  setTokens(tokens: TokenPair | null): void;
  /** 刷新失败：应用清会话与查询缓存并回登录页。 */
  onSessionExpired(): void;
}

/** 这些接口 401 不触发刷新队列（刷新本身、登录、注册、改密）。 */
const PUBLIC_AUTH_PATHS = ['/auth/login', '/auth/register', '/auth/refresh', '/auth/recovery/apply'];

type RetriableConfig = InternalAxiosRequestConfig & { _retried?: boolean };

async function toApiError(err: unknown): Promise<ApiError> {
  if (isApiError(err)) return err;
  const axiosErr = err as AxiosError<{ code?: string; message?: string; traceId?: string }>;
  const status = axiosErr?.response?.status ?? 0;
  if (status === 0) {
    return new ApiError(0, 'NETWORK_ERROR', '网络异常，请重试', null);
  }
  let body = axiosErr?.response?.data;
  // blob 响应（CSV 导出等）的错误体也是 Blob：读出 JSON 还原业务码与 traceId
  if (body instanceof Blob) {
    try {
      body = JSON.parse(await body.text());
    } catch {
      /* 非 JSON 错误体，走兜底文案 */
    }
  }
  return new ApiError(status, body?.code ?? 'UNKNOWN', body?.message ?? `请求失败（${status}）`, body?.traceId ?? null);
}

/**
 * 单例 API 客户端（00 §6）：
 * - Bearer 注入；
 * - 401 单飞刷新队列：同一时刻只有一个刷新请求，其余挂起重放；
 * - 刷新失败清会话（onSessionExpired），挂起请求以 UNAUTHENTICATED 结束。
 */
class ApiClient {
  private http: AxiosInstance;
  private raw: AxiosInstance;
  private bridge: SessionBridge | null = null;
  private refreshPromise: Promise<TokenPair> | null = null;

  constructor(baseURL: string) {
    this.http = axios.create({ baseURL, timeout: 30_000 });
    this.raw = axios.create({ baseURL, timeout: 30_000 });

    this.http.interceptors.request.use((config) => {
      const tokens = this.bridge?.getTokens();
      if (tokens) config.headers.Authorization = `Bearer ${tokens.accessToken}`;
      return config;
    });

    this.http.interceptors.response.use(undefined, async (error: AxiosError) => {
      const config = error.config as RetriableConfig | undefined;
      const status = error.response?.status ?? 0;
      if (status === 401 && config && !config._retried && this.bridge) {
        const path = (config.url ?? '').split('?')[0];
        const isPublicAuth = PUBLIC_AUTH_PATHS.some((p) => path.endsWith(p));
        if (!isPublicAuth) {
          try {
            const tokens = await this.refreshTokens();
            config._retried = true;
            config.headers.Authorization = `Bearer ${tokens.accessToken}`;
            return await this.http.request(config);
          } catch {
            this.bridge.onSessionExpired();
            throw new ApiError(401, 'UNAUTHENTICATED', '登录状态已失效，请重新登录', null);
          }
        }
      }
      throw await toApiError(error);
    });
  }

  setSessionBridge(bridge: SessionBridge): void {
    this.bridge = bridge;
  }

  /** 单飞刷新：并发 401 只触发一次 POST /auth/refresh。 */
  private refreshTokens(): Promise<TokenPair> {
    if (!this.refreshPromise) {
      const current = this.bridge?.getTokens();
      if (!current) {
        this.refreshPromise = Promise.reject(
          new ApiError(401, 'REFRESH_TOKEN_INVALID', '登录状态已失效，请重新登录', null),
        );
      } else {
        this.refreshPromise = this.raw
          .post<TokenPair>('/auth/refresh', { refreshToken: current.refreshToken })
          .then((res) => {
            const pair: TokenPair = {
              accessToken: res.data.accessToken,
              refreshToken: res.data.refreshToken,
              accessExpiresAt: res.data.accessExpiresAt,
            };
            this.bridge?.setTokens(pair);
            return pair;
          });
      }
      // finally 清空，保证下一次 401 可以再触发
      this.refreshPromise.finally(() => {
        this.refreshPromise = null;
      });
    }
    return this.refreshPromise;
  }

  get<T>(url: string, config?: { params?: object; responseType?: 'blob' }) {
    return this.http.get<T>(url, config as never).then((r) => r.data);
  }

  /** 返回完整响应（含 headers，用于 CSV 导出读 Content-Disposition 文件名）。 */
  getRaw<T>(url: string, config?: { params?: object; responseType?: 'blob' }) {
    return this.http.get<T>(url, config as never);
  }

  post<T>(url: string, body?: unknown) {
    return this.http.post<T>(url, body).then((r) => r.data);
  }

  patch<T>(url: string, body?: unknown) {
    return this.http.patch<T>(url, body).then((r) => r.data);
  }

  put<T>(url: string, body?: unknown) {
    return this.http.put<T>(url, body).then((r) => r.data);
  }
}

export const api = new ApiClient('/api/v1');

/** 应用启动时注入会话桥。 */
export function bindSession(bridge: SessionBridge): void {
  api.setSessionBridge(bridge);
}
