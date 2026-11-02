import axios, { AxiosError, AxiosInstance, InternalAxiosRequestConfig } from 'axios';
import type { TokenPair } from './types';

/** 业务错误：保留后端 {code, message, traceId, details?}，不丢 code。 */
export class ApiError extends Error {
  readonly code: string;
  readonly traceId: string | null;
  readonly status: number;
  /** 可选结构化字段（如 {captchaRequired: true}）。 */
  readonly details: Record<string, unknown> | null;

  constructor(status: number, code: string, message: string, traceId: string | null,
            details: Record<string, unknown> | null = null) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.traceId = traceId;
    this.details = details;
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
  /**
   * 会话是否仍“活着”（存在待恢复令牌或已登录时为 true，reset 后为 false）。
   * 迟到的刷新响应仅在会话存活时写回令牌，避免登出后会话复活。
   */
  isLive?(): boolean;
}

/** 这些接口 401 不触发刷新队列（刷新本身、登录、注册、验证码、改密）。 */
const PUBLIC_AUTH_PATHS = ['/auth/login', '/auth/register', '/auth/refresh', '/auth/captcha', '/auth/recovery/apply'];

type RetriableConfig = InternalAxiosRequestConfig & { _retried?: boolean };

async function toApiError(err: unknown): Promise<ApiError> {
  if (isApiError(err)) return err;
  const axiosErr = err as AxiosError<{
    code?: string; message?: string; traceId?: string; details?: Record<string, unknown>;
  }>;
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
  return new ApiError(status, body?.code ?? 'UNKNOWN', body?.message ?? `请求失败（${status}）`,
    body?.traceId ?? null, body?.details ?? null);
}

/** 跨标签页刷新单飞消息（00 §6）：同一浏览器内同一时刻只允许一个刷新请求。 */
type AuthChannelMessage =
  | { type: 'refresh-start'; tabId: string; nonce: number }
  | { type: 'refresh-done'; tabId: string; nonce: number; ok: boolean; tokens?: TokenPair };

/** 等其他标签页刷新完成的兜底超时；超时后自行刷新（后端 60s 宽限保护轮换竞态）。 */
const ADOPT_REMOTE_TIMEOUT_MS = 10_000;

/**
 * 单例 API 客户端（00 §6）：
 * - Bearer 注入；
 * - 401 单飞刷新：同标签页并发 401 只触发一次 POST /auth/refresh，其余挂起重放；
 * - 跨标签页：BroadcastChannel 广播刷新起止，其他标签页挂起采用在途结果；
 * - 刷新失败清会话（onSessionExpired），挂起请求以 UNAUTHENTICATED 结束；
 * - 令牌写回需会话存活（isLive），防止登出后迟到的刷新响应使会话复活。
 */
class ApiClient {
  private http: AxiosInstance;
  private raw: AxiosInstance;
  private bridge: SessionBridge | null = null;
  private refreshPromise: Promise<TokenPair> | null = null;
  private refreshNonce = 0;
  private readonly tabId = Math.random().toString(36).slice(2);
  private bc: BroadcastChannel | null = null;
  /** 其他标签页发起的刷新（nonce + 兜底截止时间）；存在且未过期时本标签页采用它。 */
  private remoteRefresh: { nonce: number; until: number } | null = null;
  /** 采用其他标签页刷新结果的挂起方（401 重放方）。 */
  private remoteWaiters: {
    nonce: number;
    resolve: (t: TokenPair) => void;
    reject: (e: ApiError) => void;
    timer: number;
  }[] = [];

  constructor(baseURL: string) {
    this.http = axios.create({ baseURL, timeout: 30_000 });
    this.raw = axios.create({ baseURL, timeout: 30_000 });

    if (typeof BroadcastChannel !== 'undefined') {
      this.bc = new BroadcastChannel('educycle-auth');
      this.bc.onmessage = (ev) => this.onAuthMessage(ev.data as AuthChannelMessage);
    }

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

  /**
   * 刷新入口：
   * 1. 本标签页已有刷新在途 → 直接复用；
   * 2. 其他标签页刷新在途（10s 内）→ 挂起等待其结果；
   * 3. 否则发起刷新并广播。
   */
  private refreshTokens(): Promise<TokenPair> {
    if (this.refreshPromise) return this.refreshPromise;

    const current = this.bridge?.getTokens();
    if (!current) {
      this.refreshPromise = Promise.reject(
        new ApiError(401, 'REFRESH_TOKEN_INVALID', '登录状态已失效，请重新登录', null),
      );
    } else if (this.remoteRefresh && Date.now() < this.remoteRefresh.until) {
      const nonce = this.remoteRefresh.nonce;
      this.refreshPromise = this.waitRemote(nonce);
    } else {
      this.refreshNonce += 1;
      const nonce = this.refreshNonce;
      this.remoteRefresh = null;
      this.broadcast({ type: 'refresh-start', tabId: this.tabId, nonce });
      this.refreshPromise = this.doRefresh(current)
        .then((pair) => {
          this.broadcast({ type: 'refresh-done', tabId: this.tabId, nonce, ok: true, tokens: pair });
          return pair;
        })
        .catch((err: unknown) => {
          this.broadcast({ type: 'refresh-done', tabId: this.tabId, nonce, ok: false });
          throw err;
        });
    }
    // 完成后清空引用，保证下一次 401 可再触发；吞掉派生链的未处理拒绝（拒绝由 401 调用方处理）
    this.refreshPromise.finally(() => {
      this.refreshPromise = null;
    }).catch(() => {
      /* 见上 */
    });
    return this.refreshPromise;
  }

  /** 挂起等待指定 nonce 的 refresh-done。 */
  private waitRemote(nonce: number): Promise<TokenPair> {
    return new Promise<TokenPair>((resolve, reject) => {
      const timer = window.setTimeout(() => {
        this.dropWaiter(waiter);
        this.remoteRefresh = null;
        // 超时兜底：自行刷新（后端宽限窗口保证轮换竞态安全）
        const current = this.bridge?.getTokens();
        if (current) {
          this.refreshNonce += 1;
          this.broadcast({ type: 'refresh-start', tabId: this.tabId, nonce: this.refreshNonce });
          this.doRefresh(current).then(resolve, reject).catch(() => {
            /* 拒绝已交给 reject 处理 */
          });
        } else {
          reject(new ApiError(401, 'REFRESH_TOKEN_INVALID', '登录状态已失效，请重新登录', null));
        }
      }, ADOPT_REMOTE_TIMEOUT_MS);
      const waiter = { nonce, resolve, reject, timer };
      this.remoteWaiters.push(waiter);
    });
  }

  /** 其他标签页的刷新起止消息。 */
  private onAuthMessage(msg: AuthChannelMessage): void {
    if (!msg || msg.tabId === this.tabId) return;
    if (msg.type === 'refresh-start') {
      this.remoteRefresh = { nonce: msg.nonce, until: Date.now() + ADOPT_REMOTE_TIMEOUT_MS };
      return;
    }
    // refresh-done
    if (!msg.ok) {
      for (const w of this.takeWaiters(msg.nonce)) {
        window.clearTimeout(w.timer);
        w.reject(new ApiError(401, 'REFRESH_TOKEN_INVALID', '登录状态已失效，请重新登录', null));
      }
      this.remoteRefresh = null;
      return;
    }
    if (msg.tokens) {
      // 其他标签页轮换成功：同步本标签页内存令牌（会话存活时）
      if (this.bridge?.isLive?.() !== false) this.bridge?.setTokens(msg.tokens);
    }
    for (const w of this.takeWaiters(msg.nonce)) {
      window.clearTimeout(w.timer);
      w.resolve(msg.tokens as TokenPair);
    }
    this.remoteRefresh = null;
  }

  private takeWaiters(nonce: number) {
    const taken = this.remoteWaiters.filter((w) => w.nonce === nonce);
    this.remoteWaiters = this.remoteWaiters.filter((w) => w.nonce !== nonce);
    return taken;
  }

  private dropWaiter(w: { timer: number; nonce: number }) {
    this.remoteWaiters = this.remoteWaiters.filter((x) => x !== w);
  }

  /** 执行刷新并写回令牌。 */
  private doRefresh(current: TokenPair): Promise<TokenPair> {
    return this.raw
      .post<TokenPair>('/auth/refresh', { refreshToken: current.refreshToken })
      .then((res) => {
        const pair: TokenPair = {
          accessToken: res.data.accessToken,
          refreshToken: res.data.refreshToken,
          accessExpiresAt: res.data.accessExpiresAt,
        };
        if (this.bridge?.isLive?.() !== false) {
          this.bridge?.setTokens(pair);
        }
        return pair;
      });
  }

  private broadcast(msg: AuthChannelMessage): void {
    try {
      this.bc?.postMessage(msg);
    } catch {
      /* 通道异常不影响主流程 */
    }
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
