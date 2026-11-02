import { useCallback, useEffect, useRef, useState } from 'react';
import { App } from 'antd';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useLocation, useNavigate } from 'react-router-dom';
import { listConversations } from '@educycle/api';
import type { Conversation } from '@educycle/api';
import { useSession } from '../store/session';
import { useChatUnread } from './useChatUnread';

/** 提醒设置（localStorage）：弹窗默认开、声音默认关（04 §2.3）。 */
export interface ChatReminderSettings {
  popup: boolean;
  sound: boolean;
}

const STORAGE_KEY = 'educycle.chat.reminder';
const BASE_TITLE = '校循环AI';
const POLL_MS = 15_000;
/** 同一会话弹窗间隔。 */
const SAME_CONV_GAP_MS = 30_000;
/** 可见时标题闪烁时长。 */
const FLASH_MS = 5_000;

function loadSettings(): ChatReminderSettings {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw) as Partial<ChatReminderSettings>;
      return { popup: parsed.popup !== false, sound: parsed.sound === true };
    }
  } catch {
    /* 忽略损坏的本地配置 */
  }
  return { popup: true, sound: false };
}

function messagePreview(conv: Conversation): string {
  const m = conv.lastMessage;
  if (!m) return '新消息';
  if (m.hidden) return '[已隐藏消息]';
  if (m.type === 'IMAGE') return '[图片]';
  if (m.type === 'TRADE') return m.text ?? '[交易卡片]';
  const text = (m.text ?? '').trim();
  return text.length > 60 ? `${text.slice(0, 60)}…` : text || '新消息';
}

/** 短提示音（Web Audio，无需音频资源；浏览器未授权播放时静默失败）。 */
function playBeep() {
  try {
    const Ctor = window.AudioContext
      ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!Ctor) return;
    const ctx = new Ctor();
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = 'sine';
    osc.frequency.value = 880;
    gain.gain.setValueAtTime(0.0001, ctx.currentTime);
    gain.gain.exponentialRampToValueAtTime(0.18, ctx.currentTime + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.0001, ctx.currentTime + 0.32);
    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start();
    osc.stop(ctx.currentTime + 0.36);
    osc.onended = () => void ctx.close();
  } catch {
    /* 忽略音频异常 */
  }
}

/**
 * 聊天新消息提醒（04 §2.3）：
 * - 复用会话列表轮询（15s）比较各会话未读数增量，只有增量才提醒；
 * - 站内弹窗 + 标题闪烁；同一会话 30s 内只弹一次，展示最新一条并折叠条数；
 * - 正在该会话页时不弹；点击弹窗进入会话；
 * - 设置存 localStorage，默认弹窗开、声音关；不做桌面通知/Web Push。
 */
export function useChatReminder() {
  const status = useSession((s) => s.status);
  const navigate = useNavigate();
  const location = useLocation();
  const { notification } = App.useApp();
  const queryClient = useQueryClient();
  const unreadQ = useChatUnread();

  const [settings, setSettingsState] = useState<ChatReminderSettings>(loadSettings);
  const settingsRef = useRef(settings);
  settingsRef.current = settings;

  const prevUnreadRef = useRef<Map<string, number> | null>(null);
  const lastNotifiedRef = useRef<Map<string, number>>(new Map());
  const countRef = useRef(0);
  const flashTimerRef = useRef<number | null>(null);
  const flashStopRef = useRef<number | null>(null);

  const setSettings = useCallback((patch: Partial<ChatReminderSettings>) => {
    setSettingsState((prev) => {
      const next = { ...prev, ...patch };
      try {
        localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
      } catch {
        /* 忽略存储异常 */
      }
      return next;
    });
  }, []);

  const stopFlash = useCallback(() => {
    if (flashTimerRef.current) {
      window.clearInterval(flashTimerRef.current);
      flashTimerRef.current = null;
    }
    if (flashStopRef.current) {
      window.clearTimeout(flashStopRef.current);
      flashStopRef.current = null;
    }
  }, []);

  /** 标题闪烁（显示最新未读条数）；可见时 5s 后恢复，隐藏时保持到切回。 */
  const flashTitle = useCallback(
    (n: number) => {
      stopFlash();
      if (!settingsRef.current.popup) return;
      let on = false;
      flashTimerRef.current = window.setInterval(() => {
        on = !on;
        document.title = on ? `【${n} 条新消息】${BASE_TITLE}` : `(${n}) ${BASE_TITLE}`;
      }, 800);
      if (!document.hidden) {
        flashStopRef.current = window.setTimeout(() => {
          stopFlash();
          document.title = BASE_TITLE;
        }, FLASH_MS);
      }
    },
    [stopFlash],
  );

  // 会话列表轮询：未读增量来源（与 05 会话列表共享 queryKey 第 0 页）
  const listQ = useQuery({
    queryKey: ['conversations', 'list', 0],
    queryFn: () => listConversations({ page: 0, size: 20 }),
    enabled: status === 'authenticated',
    staleTime: 10_000,
    refetchInterval: POLL_MS,
    refetchOnWindowFocus: true,
  });

  // 通知 + 标题闪烁
  useEffect(() => {
    const items = listQ.data?.items;
    if (!items) return;
    const current = new Map(items.map((c) => [c.id, c.unreadCount]));
    const prev = prevUnreadRef.current;
    prevUnreadRef.current = current;
    if (!prev) return; // 首次加载不提醒

    const changed = items.filter((c) => c.unreadCount > (prev.get(c.id) ?? 0));
    if (changed.length === 0) return;

    const totalDelta = changed.reduce((sum, c) => sum + (c.unreadCount - (prev.get(c.id) ?? 0)), 0);
    // 让 TopBar/侧栏未读数立即刷新
    void queryClient.invalidateQueries({ queryKey: ['conversations', 'unread-count'] });
    if (document.hidden || settingsRef.current.popup) {
      flashTitle(totalDelta);
    }
    if (!settingsRef.current.popup) return;

    // 只提醒最近活跃的一个会话，避免多会话同时刷屏
    const target = [...changed].sort((a, b) => {
      const ta = a.lastMessage?.createdAt ?? '';
      const tb = b.lastMessage?.createdAt ?? '';
      return tb.localeCompare(ta);
    })[0];
    if (location.pathname === `/conversations/${target.id}`) return;

    const now = Date.now();
    const last = lastNotifiedRef.current.get(target.id) ?? 0;
    if (now - last < SAME_CONV_GAP_MS) return;
    lastNotifiedRef.current.set(target.id, now);

    const delta = target.unreadCount - (prev.get(target.id) ?? 0);
    const key = `chat-remind-${target.id}`;
    notification.open({
      key,
      placement: 'topRight',
      duration: 6,
      message: `${target.partner.nickname} 发来新消息`,
      description: (
        <div style={{ fontSize: 13 }}>
          <div style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
            {messagePreview(target)}
          </div>
          <div style={{ color: '#8c8c8c', fontSize: 12, marginTop: 2 }}>
            {delta > 1 ? `+${delta} 条新消息` : '1 条新消息'} · 点击进入会话
          </div>
        </div>
      ),
      onClick: () => {
        notification.destroy(key);
        navigate(`/conversations/${target.id}`);
      },
      style: { cursor: 'pointer' },
    });
    if (settingsRef.current.sound) playBeep();
  }, [listQ.data, location.pathname, notification, navigate, queryClient, flashTitle]);

  // 隐藏时标题显示未读数；切回后恢复
  useEffect(() => {
    countRef.current = unreadQ.data?.count ?? 0;
    if (document.hidden && countRef.current > 0) {
      document.title = `(${countRef.current}) ${BASE_TITLE}`;
    }
  }, [unreadQ.data?.count]);

  useEffect(() => {
    const onVisibility = () => {
      if (document.hidden) {
        if (countRef.current > 0) {
          document.title = `(${countRef.current}) ${BASE_TITLE}`;
        }
      } else {
        stopFlash();
        document.title = BASE_TITLE;
      }
    };
    document.addEventListener('visibilitychange', onVisibility);
    return () => {
      document.removeEventListener('visibilitychange', onVisibility);
      stopFlash();
      document.title = BASE_TITLE;
    };
  }, [stopFlash]);

  return { settings, setSettings };
}
