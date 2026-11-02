import { create } from 'zustand';
import { getMe, type MeResponse, type TokenPair } from '@educycle/api';
import { SESSION_KEY } from '../config';

export type SessionStatus = 'loading' | 'authenticated' | 'anonymous';

interface SessionState {
  user: MeResponse | null;
  tokens: TokenPair | null;
  status: SessionStatus;
  /** 会话存活：存在待恢复令牌或已登录时为 true，reset 后为 false。 */
  live: boolean;
  setTokens: (tokens: TokenPair | null) => void;
  setUser: (user: MeResponse) => void;
  reset: () => void;
  /** 应用启动：读本地 token → GET /me（401 走刷新队列）→ 填充会话。 */
  loadInitial: () => Promise<void>;
}

function readStored(): TokenPair | null {
  try {
    const raw = localStorage.getItem(SESSION_KEY);
    return raw ? (JSON.parse(raw) as TokenPair) : null;
  } catch {
    return null;
  }
}

function persist(tokens: TokenPair | null): void {
  if (tokens) localStorage.setItem(SESSION_KEY, JSON.stringify(tokens));
  else localStorage.removeItem(SESSION_KEY);
}

const initialTokens = readStored();

export const useSession = create<SessionState>((set, get) => ({
  user: null,
  tokens: initialTokens,
  status: 'loading',
  live: initialTokens != null,

  setTokens: (tokens) => {
    persist(tokens);
    set({ tokens, live: tokens != null });
  },

  setUser: (user) => set({ user, status: 'authenticated', live: true }),

  reset: () => {
    persist(null);
    set({ user: null, tokens: null, status: 'anonymous', live: false });
  },

  loadInitial: async () => {
    const tokens = readStored();
    if (!tokens) {
      set({ status: 'anonymous', tokens: null, live: false });
      return;
    }
    try {
      const me = await getMe();
      if (!get().live || get().tokens == null) return;
      set({ user: me, status: 'authenticated', live: true });
    } catch {
      // 刷新失败时 onSessionExpired 已清会话（tokens 为 null）→ 匿名
      if (get().tokens == null) {
        set({ status: 'anonymous', live: false });
      } else {
        // 非 401 错误：保留会话，/me 失败不阻塞渲染，页面按需重取
        set({ status: 'authenticated', user: null, live: true });
      }
    }
  },
}));

/**
 * 跨标签页同步：其他标签页轮换/登出（storage 事件，仅其他标签页触发）→ 本标签页内存同步。
 * 与 BroadcastChannel 刷新单飞互补：后者在途采用，这里兜底最终一致。
 */
if (typeof window !== 'undefined') {
  window.addEventListener('storage', (e) => {
    if (e.key !== SESSION_KEY) return;
    const s = useSession.getState();
    const next: TokenPair | null = e.newValue ? (() => {
      try {
        return JSON.parse(e.newValue as string) as TokenPair;
      } catch {
        return null;
      }
    })() : null;
    const current = s.tokens;
    if (!next && current) {
      // 其他标签页登出/清会话
      s.reset();
    } else if (next && (!current || current.refreshToken !== next.refreshToken)) {
      // 其他标签页登录或令牌轮换
      s.setTokens(next);
      if (s.status === 'anonymous') s.setUser(s.user as MeResponse);
    }
  });
}
