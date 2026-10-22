import { ChangeEvent, ReactNode, useCallback, useEffect, useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Button, Card, Empty, Image, Input, Space, Spin, Tag, Typography } from 'antd';
import {
  ArrowLeftOutlined,
  CloseCircleFilled,
  PictureOutlined,
  SendOutlined,
  VerticalAlignBottomOutlined,
} from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import {
  errorCode,
  getConversation,
  listConversationMessages,
  markConversationRead,
  sendMessage,
  uploadFile,
} from '@educycle/api';
import type { Message } from '@educycle/api';
import {
  AvatarImage,
  CONVERSATION_KIND_META,
  FileImage,
  LoadingBlock,
  StatusTag,
} from '@educycle/shared';
import { useSession } from '../../store/session';
import { useIsMobile } from '../../layout/AppShell';

/** 本地待发消息（发送中/失败；重发复用同一 clientMsgId）。 */
interface PendingMessage {
  clientMsgId: string;
  type: 'TEXT' | 'IMAGE';
  text: string | null;
  fileId: string | null;
  createdAt: string;
  status: 'sending' | 'failed';
}

type ChatEntry = { key: string; server: Message } | { key: string; local: PendingMessage };

const PAGE = 20;
/** 距底部小于该值视为“在底部”（自动滚动判定）。 */
const NEAR_BOTTOM = 80;
/** 拉新轮询间隔（页面隐藏时降频）。 */
const POLL_MS = 3_000;
const POLL_HIDDEN_MS = 5_000;
/** 已读上报防抖间隔。 */
const READ_DEBOUNCE_MS = 2_000;
/** 同一发送人连续消息超过该间隔才重复显示时间。 */
const TIME_GAP_MS = 5 * 60 * 1000;

/**
 * 会话详情（05 §3.2）：
 * - 消息区：初始最新 20 条；上翻历史（游标保位）；3s/5s 拉新轮询（id 去重）；
 * - 气泡：本人右侧/对方左侧；跨天分隔线；同发送人 5 分钟内省略时间；
 * - HIDDEN 灰色占位（无原文缓存）；发送失败可重发（同 clientMsgId）；
 * - 已读：页面可见时防抖上报 + 离开补报；会话列表未读随已读失效重取。
 */
export function ConversationDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const { message } = App.useApp();
  const queryClient = useQueryClient();
  const me = useSession((s) => s.user);
  const meId = me?.id ?? '';
  const suspended = me?.accountStatus === 'SUSPENDED';
  const isMobile = useIsMobile();

  const [entries, setEntries] = useState<ChatEntry[]>([]);
  const [hasMoreOlder, setHasMoreOlder] = useState(false);
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [initialError, setInitialError] = useState(false);
  const [input, setInput] = useState('');
  const [pendingImage, setPendingImage] = useState<{ fileId: string; url: string } | null>(null);
  const [sending, setSending] = useState(false);
  const [hasNew, setHasNew] = useState(false);

  const containerRef = useRef<HTMLDivElement>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const latestIdRef = useRef(0); // 已见最大服务端消息 id（0=尚无消息）
  const seenIdsRef = useRef<Set<string>>(new Set());
  const readMarkedRef = useRef(0); // 已上报已读的最大 id
  const readTimerRef = useRef<number | null>(null);
  const loadingOlderRef = useRef(false);
  const unmountedRef = useRef(false);
  const loadSeqRef = useRef(0); // 会话切换竞态守卫（id 变化递增）

  const convQ = useQuery({
    queryKey: ['conversations', 'detail', id],
    queryFn: () => getConversation(id!),
    enabled: !!id,
  });

  // —— 已读：防抖上报（页面可见时；隐藏时由离开补报兜底） ——
  const scheduleRead = useCallback(() => {
    if (!id) return;
    const maxId = latestIdRef.current;
    if (maxId <= readMarkedRef.current || document.hidden) return;
    if (readTimerRef.current) window.clearTimeout(readTimerRef.current);
    readTimerRef.current = window.setTimeout(() => {
      readTimerRef.current = null;
      void markConversationRead(id, String(maxId))
        .then(() => {
          readMarkedRef.current = maxId;
          void queryClient.invalidateQueries({ queryKey: ['conversations'] });
        })
        .catch(() => {});
    }, READ_DEBOUNCE_MS);
  }, [id, queryClient]);

  // —— 初始加载（最新 PAGE 条，正序渲染，滚到底部） ——
  const loadInitial = useCallback(async () => {
    if (!id) return;
    const seq = ++loadSeqRef.current;
    setInitialError(false);
    try {
      const page = await listConversationMessages(id, { limit: PAGE });
      if (seq !== loadSeqRef.current || unmountedRef.current) return;
      for (const m of page.messages) seenIdsRef.current.add(m.id);
      latestIdRef.current = page.messages.length
        ? Math.max(...page.messages.map((m) => Number(m.id)))
        : 0;
      setHasMoreOlder(page.hasMoreOlder);
      setEntries(page.messages.map((m) => ({ key: m.id, server: m })));
      requestAnimationFrame(() => {
        const el = containerRef.current;
        if (el) el.scrollTop = el.scrollHeight;
      });
      scheduleRead();
    } catch {
      if (seq === loadSeqRef.current && !unmountedRef.current) setInitialError(true);
    }
  }, [id, scheduleRead]);

  // 挂载 / 切换会话（同路由不同 :id）：重置每会话状态并重新加载
  useEffect(() => {
    if (!id) return;
    seenIdsRef.current = new Set();
    latestIdRef.current = 0;
    readMarkedRef.current = 0;
    setEntries([]);
    setHasMoreOlder(false);
    setHasNew(false);
    unmountedRef.current = false;
    void loadInitial();
  }, [id, loadInitial]);

  // —— 拉新轮询：3s（页面隐藏 5s）；仅追加未见消息 ——
  useEffect(() => {
    if (!id) return;
    let timer: number;
    const tick = async () => {
      const last = latestIdRef.current;
      if (last > 0) {
        try {
          const page = await listConversationMessages(id, { afterId: String(last), limit: 50 });
          const fresh = page.messages.filter((m) => !seenIdsRef.current.has(m.id));
          if (fresh.length > 0 && !unmountedRef.current) {
            for (const m of fresh) seenIdsRef.current.add(m.id);
            latestIdRef.current = Math.max(last, ...fresh.map((m) => Number(m.id)));
            setEntries((prev) => [...prev, ...fresh.map((m) => ({ key: m.id, server: m }))]);
            const el = containerRef.current;
            const nearBottom = el
              ? el.scrollHeight - el.scrollTop - el.clientHeight < NEAR_BOTTOM
              : true;
            const mine = fresh.some((m) => m.senderId === meId);
            if (nearBottom || mine) {
              requestAnimationFrame(() => {
                const e2 = containerRef.current;
                if (e2) e2.scrollTop = e2.scrollHeight;
              });
              setHasNew(false);
            } else {
              setHasNew(true);
            }
            scheduleRead();
          }
        } catch {
          /* 轮询失败忽略，下轮重试 */
        }
      }
      timer = window.setTimeout(tick, document.hidden ? POLL_HIDDEN_MS : POLL_MS);
    };
    timer = window.setTimeout(tick, POLL_MS);
    return () => window.clearTimeout(timer);
  }, [id, meId, scheduleRead]);

  // —— 离开：清理防抖、补报已读（当前最大可见 id） ——
  useEffect(() => {
    return () => {
      unmountedRef.current = true;
      if (readTimerRef.current) {
        window.clearTimeout(readTimerRef.current);
        readTimerRef.current = null;
      }
      const maxId = latestIdRef.current;
      if (maxId > readMarkedRef.current && id) {
        void markConversationRead(id, String(maxId))
          .then(() => {
            readMarkedRef.current = maxId;
            void queryClient.invalidateQueries({ queryKey: ['conversations'] });
          })
          .catch(() => {});
      }
    };
  }, [id, queryClient]);

  // —— 上翻历史：前插并保留滚动位置 ——
  const loadOlder = useCallback(async () => {
    if (!id || loadingOlderRef.current) return;
    const first = entries.find((e) => 'server' in e)?.server;
    if (!first) return;
    loadingOlderRef.current = true;
    setLoadingOlder(true);
    try {
      const page = await listConversationMessages(id, { beforeId: first.id, limit: PAGE });
      if (page.messages.length > 0) {
        const el = containerRef.current;
        const prevHeight = el?.scrollHeight ?? 0;
        for (const m of page.messages) seenIdsRef.current.add(m.id);
        setEntries((prev) => [...page.messages.map((m) => ({ key: m.id, server: m })), ...prev]);
        setHasMoreOlder(page.hasMoreOlder);
        requestAnimationFrame(() => {
          const e2 = containerRef.current;
          if (e2 && prevHeight) e2.scrollTop = e2.scrollHeight - prevHeight;
        });
      } else {
        setHasMoreOlder(false);
      }
    } catch {
      /* 保留当前列表，再次上翻可重试 */
    } finally {
      loadingOlderRef.current = false;
      setLoadingOlder(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id, entries]);

  const onScroll = () => {
    const el = containerRef.current;
    if (!el) return;
    const nearBottom = el.scrollHeight - el.scrollTop - el.clientHeight < NEAR_BOTTOM;
    if (nearBottom) setHasNew(false);
    if (el.scrollTop < 60 && hasMoreOlder) void loadOlder();
  };

  // —— 发送（幂等：201 追加；200 同 key 原消息替换本地气泡；失败可重发） ——
  const send = useCallback(
    async (opts: { text?: string; fileId?: string; clientMsgId: string }) => {
      if (!id) return;
      setSending(true);
      const key = `local-${opts.clientMsgId}`;
      const local: PendingMessage = {
        clientMsgId: opts.clientMsgId,
        type: opts.fileId ? 'IMAGE' : 'TEXT',
        text: opts.text ?? null,
        fileId: opts.fileId ?? null,
        createdAt: new Date().toISOString(),
        status: 'sending',
      };
      setEntries((prev) => [...prev, { key, local }]);
      requestAnimationFrame(() => {
        const el = containerRef.current;
        if (el) el.scrollTop = el.scrollHeight;
      });
      try {
        const msg = await sendMessage(id, {
          text: opts.text,
          fileId: opts.fileId,
          clientMsgId: opts.clientMsgId,
        });
        seenIdsRef.current.add(msg.id);
        latestIdRef.current = Math.max(latestIdRef.current, Number(msg.id));
        setEntries((prev) => prev.map((e) => (e.key === key ? { key: msg.id, server: msg } : e)));
        if (!unmountedRef.current) {
          setInput('');
          setPendingImage((prev) => {
            if (prev) URL.revokeObjectURL(prev.url);
            return null;
          });
          scheduleRead();
        }
      } catch (err) {
        const code = errorCode(err);
        const remove = () => setEntries((prev) => prev.filter((e) => e.key !== key));
        if (code === 'DUPLICATE_CLIENT_KEY') {
          remove();
          message.warning('消息内容已变更，请重新发送');
        } else if (code === 'RATE_LIMITED') {
          remove();
          message.warning(err instanceof Error ? err.message : '发送过于频繁，请稍后再试');
          if (opts.text) setInput(opts.text);
        } else if (code === 'VERIFICATION_REQUIRED') {
          remove();
          message.warning('完成校园认证后即可发送消息');
          if (opts.text) setInput(opts.text);
        } else if (code === 'SANCTION_BLOCKED') {
          remove();
          message.warning(err instanceof Error ? err.message : '账号暂停中，仅可在已有订单会话内发送');
          if (opts.text) setInput(opts.text);
        } else {
          setEntries((prev) =>
            prev.map((e) =>
              e.key === key && 'local' in e ? { ...e, local: { ...e.local, status: 'failed' } } : e,
            ),
          );
        }
      } finally {
        if (!unmountedRef.current) setSending(false);
      }
    },
    [id, message, scheduleRead],
  );

  const doSend = () => {
    if (sending || !id) return;
    if (pendingImage) {
      void send({ fileId: pendingImage.fileId, clientMsgId: crypto.randomUUID() });
      return;
    }
    const text = input.trim();
    if (!text) return;
    void send({ text, clientMsgId: crypto.randomUUID() });
  };

  const resend = (local: PendingMessage) => {
    void send({
      text: local.text ?? undefined,
      fileId: local.fileId ?? undefined,
      clientMsgId: local.clientMsgId,
    });
  };

  const onPickImage = async (e: ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    try {
      const res = await uploadFile(file, 'chat_image');
      setPendingImage((prev) => {
        if (prev) URL.revokeObjectURL(prev.url);
        return { fileId: res.fileId, url: URL.createObjectURL(file) };
      });
    } catch (err) {
      message.error(err instanceof Error ? err.message : '图片上传失败，请重试');
    }
  };

  const removePendingImage = () => {
    setPendingImage((prev) => {
      if (prev) URL.revokeObjectURL(prev.url);
      return null;
    });
  };

  // 待发图片 object URL 卸载释放
  useEffect(
    () => () => {
      setPendingImage((prev) => {
        if (prev) URL.revokeObjectURL(prev.url);
        return prev;
      });
    },
    [],
  );

  const scrollBottom = () => {
    const el = containerRef.current;
    if (el) el.scrollTop = el.scrollHeight;
  };

  if (convQ.isLoading) return <LoadingBlock tip="会话加载中" />;
  if (convQ.isError || !convQ.data) {
    return (
      <div style={{ maxWidth: 860, margin: '0 auto' }}>
        <Card size="small">
          <Empty description="会话不存在或已失效" />
          <div style={{ textAlign: 'center', marginTop: 8 }}>
            <Button onClick={() => navigate('/conversations')}>返回会话列表</Button>
          </div>
        </Card>
      </div>
    );
  }

  const conv = convQ.data;
  const itemRef = conv.item;
  const orderRef = conv.order;
  const chatHeight = `calc(100vh - ${isMobile ? 80 : 104}px${suspended ? ' - 50px' : ''})`;
  // SUSPENDED 仅可在已有订单会话内发送（后端裁决，前端保守禁用输入栏）
  const canSend = !suspended || conv.kind === 'ORDER';

  return (
    <div style={{ maxWidth: 860, margin: '0 auto' }}>
      {/* 头部：返回 + 对方 + 关联对象入口 */}
      <Card size="small" style={{ marginBottom: 12 }}>
        <Space align="center" size={12}>
          <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/conversations')}>
            返回
          </Button>
          <AvatarImage fileId={conv.partner.avatarFileId} size={40} />
          <div style={{ minWidth: 0 }}>
            <Space size={8}>
              <Typography.Text strong>{conv.partner.nickname}</Typography.Text>
              <StatusTag value={conv.kind} meta={CONVERSATION_KIND_META} />
            </Space>
            <div style={{ marginTop: 2, fontSize: 13 }}>
              {itemRef ? (
                <Typography.Link onClick={() => navigate(`/items/${itemRef.id}`)}>
                  查看商品：{itemRef.title}
                </Typography.Link>
              ) : orderRef ? (
                <Typography.Link onClick={() => navigate(`/orders/${orderRef.id}`)}>
                  查看订单：{orderRef.orderNo || orderRef.id}
                </Typography.Link>
              ) : null}
            </div>
          </div>
        </Space>
      </Card>

      {/* 消息区（内部滚动） */}
      <Card
        size="small"
        styles={{ body: { padding: 0, height: chatHeight, display: 'flex', flexDirection: 'column', position: 'relative' } }}
      >
        <div
          ref={containerRef}
          onScroll={onScroll}
          style={{ flex: 1, overflowY: 'auto', padding: '12px 16px', minHeight: 0 }}
        >
          {initialError ? (
            <div style={{ textAlign: 'center', padding: 48 }}>
              <Typography.Text type="danger">消息加载失败</Typography.Text>
              <div style={{ marginTop: 8 }}>
                <Button
                  onClick={() => {
                    seenIdsRef.current = new Set();
                    latestIdRef.current = 0;
                    setEntries([]);
                    void loadInitial();
                  }}
                >
                  重试
                </Button>
              </div>
            </div>
          ) : entries.length === 0 ? (
            <>
              {loadingOlder && (
                <div style={{ textAlign: 'center', padding: 4 }}>
                  <Spin size="small" />
                </div>
              )}
              {!hasMoreOlder && !loadingOlder && (
                <Empty
                  description="还没有消息，打个招呼吧"
                  image={Empty.PRESENTED_IMAGE_SIMPLE}
                  style={{ paddingTop: 48 }}
                />
              )}
            </>
          ) : (
            <>
              {loadingOlder && (
                <div style={{ textAlign: 'center', padding: 4 }}>
                  <Spin size="small" />
                </div>
              )}
              {!hasMoreOlder && !loadingOlder && (
                <div style={{ textAlign: 'center', padding: '4px 0 8px', color: '#bfbfbf', fontSize: 12 }}>
                  没有更早的消息了
                </div>
              )}
              {renderMessages(entries, meId, resend)}
            </>
          )}
        </div>

        {/* 有新消息（用户不在底部）悬浮按钮 */}
        {hasNew && (
          <Button
            shape="circle"
            icon={<VerticalAlignBottomOutlined />}
            style={{ position: 'absolute', right: 20, bottom: 16, zIndex: 2 }}
            onClick={scrollBottom}
          />
        )}
      </Card>

      {/* 输入栏 */}
      <Card size="small" style={{ marginTop: 12 }}>
        {pendingImage && (
          <div style={{ marginBottom: 8, display: 'inline-block', position: 'relative' }}>
            <Image
              src={pendingImage.url}
              width={64}
              height={64}
              preview={false}
              style={{ objectFit: 'cover', borderRadius: 8 }}
            />
            <CloseCircleFilled
              style={{ position: 'absolute', top: -6, right: -6, color: '#8c8c8c', cursor: 'pointer', fontSize: 16 }}
              onClick={removePendingImage}
            />
          </div>
        )}
        <Space.Compact style={{ width: '100%' }}>
          <Input.TextArea
            value={input}
            onChange={(e) => setInput(e.target.value)}
            onPressEnter={(e) => {
              if (!e.shiftKey) {
                e.preventDefault();
                doSend();
              }
            }}
            autoSize={{ minRows: 1, maxRows: 4 }}
            maxLength={2000}
            placeholder={
              canSend ? '输入消息，Enter 发送，Shift+Enter 换行' : '账号暂停中，仅可在已有订单会话内发送'
            }
            disabled={!canSend || !!pendingImage}
            style={{ flex: 1, borderRadius: 8 }}
          />
          <Button
            icon={<PictureOutlined />}
            onClick={() => fileInputRef.current?.click()}
            disabled={!canSend}
            style={{ borderRadius: '0 0 0 0' }}
          >
            图片
          </Button>
          <Button
            type="primary"
            icon={<SendOutlined />}
            onClick={doSend}
            loading={sending}
            disabled={!canSend || (pendingImage ? false : input.trim().length === 0)}
            style={{ borderRadius: '0 8px 8px 0' }}
          >
            发送
          </Button>
        </Space.Compact>
        <div style={{ textAlign: 'right', fontSize: 12, color: '#bfbfbf', marginTop: 4 }}>
          {input.length}/2000
        </div>
        <input ref={fileInputRef} type="file" accept="image/*" style={{ display: 'none' }} onChange={onPickImage} />
      </Card>
    </div>
  );
}

// —— 消息渲染 ——

function pad2(n: number): string {
  return String(n).padStart(2, '0');
}

function dayKeyOf(d: Date): string {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
}

function dayLabelOf(d: Date): string {
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日`;
}

function clockOf(d: Date): string {
  return `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

/** 跨天插入日期分隔线；同发送人 5 分钟内省略重复时间。 */
function renderMessages(
  entries: ChatEntry[],
  meId: string,
  onResend: (local: PendingMessage) => void,
): ReactNode[] {
  const nodes: ReactNode[] = [];
  let prevTime: number | null = null;
  let prevSender: string | null = null;
  let prevDay: string | null = null;

  entries.forEach((entry, i) => {
    const d = new Date('server' in entry ? entry.server.createdAt : entry.local.createdAt);
    const t = d.getTime();
    const day = Number.isNaN(t) ? '' : dayKeyOf(d);

    if (prevDay !== null && day && day !== prevDay) {
      nodes.push(
        <div key={`day-${i}`} style={{ textAlign: 'center', margin: '12px 0' }}>
          <Tag>{dayLabelOf(d)}</Tag>
        </div>,
      );
    }

    const isMine = 'local' in entry ? true : entry.server.senderId === meId;
    const showTime =
      prevTime === null || prevSender !== (isMine ? meId : 'other') || t - prevTime > TIME_GAP_MS;

    nodes.push(
      <MessageBubble
        key={entry.key}
        entry={entry}
        isMine={isMine}
        showTime={showTime}
        onResend={onResend}
      />,
    );

    prevTime = t;
    prevSender = isMine ? meId : 'other';
    prevDay = day;
  });

  return nodes;
}

function MessageBubble({
  entry,
  isMine,
  showTime,
  onResend,
}: {
  entry: ChatEntry;
  isMine: boolean;
  showTime: boolean;
  onResend: (local: PendingMessage) => void;
}) {
  if ('local' in entry) {
    const p = entry.local;
    const failed = p.status === 'failed';
    return (
      <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-end', margin: '8px 0' }}>
        <div style={{ maxWidth: '72%', display: 'flex', flexDirection: 'column', alignItems: 'flex-end' }}>
          {p.type === 'IMAGE' && p.fileId ? (
            <FileImage fileId={p.fileId} size={{ width: 160, height: 120 }} />
          ) : (
            <div
              style={{
                padding: '8px 12px',
                borderRadius: 10,
                background: '#1677ff',
                color: '#fff',
                fontSize: 14,
                whiteSpace: 'pre-wrap',
                wordBreak: 'break-word',
              }}
            >
              {p.text}
            </div>
          )}
        </div>
        <div style={{ fontSize: 12, marginTop: 2, color: failed ? '#ff4d4f' : '#bfbfbf' }}>
          {p.status === 'sending' ? '发送中…' : null}
          {failed ? (
            <span>
              发送失败{' '}
              <a style={{ color: '#1677ff' }} onClick={() => onResend(p)}>
                重发
              </a>
            </span>
          ) : null}
        </div>
      </div>
    );
  }

  const m = entry.server;

  if (m.hidden) {
    return (
      <div
        style={{
          textAlign: isMine ? 'right' : 'left',
          margin: '8px 0',
          fontSize: 12,
          color: '#bfbfbf',
          fontStyle: 'italic',
        }}
      >
        该消息已被隐藏
      </div>
    );
  }

  return (
    <div
      style={{
        display: 'flex',
        flexDirection: 'column',
        alignItems: isMine ? 'flex-end' : 'flex-start',
        margin: '8px 0',
      }}
    >
      <div style={{ maxWidth: '72%' }}>
        {m.type === 'IMAGE' ? (
          <FileImage fileId={m.fileId ?? null} size={{ width: 160, height: 120 }} />
        ) : (
          <div
            style={{
              padding: '8px 12px',
              borderRadius: 10,
              background: isMine ? '#1677ff' : '#fff',
              color: isMine ? '#fff' : 'rgba(0,0,0,.88)',
              fontSize: 14,
              whiteSpace: 'pre-wrap',
              wordBreak: 'break-word',
              boxShadow: '0 1px 2px rgba(0,0,0,.06)',
            }}
          >
            {m.text}
          </div>
        )}
      </div>
      {showTime && <TimeLabel iso={m.createdAt} />}
    </div>
  );
}

function TimeLabel({ iso }: { iso: string }) {
  return (
    <div style={{ fontSize: 12, color: '#bfbfbf', marginTop: 2 }}>{formatDateTime(iso)}</div>
  );
}

function formatDateTime(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  return `${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${clockOf(d)}`;
}
