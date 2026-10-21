import { create } from 'zustand';
import { getMe, type MeResponse, type TokenPair } from '@educycle/api';
import { SESSION_KEY } from '../config';

export type SessionStatus = 'loading' | 'authenticated' | 'anonymous';

interface SessionState {
  user: MeResponse | null;
  tokens: TokenPair | null;
  status: SessionStatus;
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

export const useSession = create<SessionState>((set, get) => ({
  user: null,
  tokens: readStored(),
  status: 'loading',

  setTokens: (tokens) => {
    persist(tokens);
    set({ tokens });
  },

  setUser: (user) => set({ user, status: 'authenticated' }),

  reset: () => {
    persist(null);
    set({ user: null, tokens: null, status: 'anonymous' });
  },

  loadInitial: async () => {
    const tokens = readStored();
    if (!tokens) {
      set({ status: 'anonymous', tokens: null });
      return;
    }
    try {
      const me = await getMe();
      set({ user: me, status: 'authenticated' });
    } catch {
      // 刷新失败时 onSessionExpired 已清会话（tokens 为 null）→ 匿名
      if (get().tokens == null) {
        set({ status: 'anonymous' });
      } else {
        // 非 401 错误：保留会话，/me 失败不阻塞渲染，页面按需重取
        set({ status: 'authenticated', user: null });
      }
    }
  },
}));
