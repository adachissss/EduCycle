import { ChangeEvent, ReactNode, useCallback, useEffect, useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Alert, Button, Card, Empty, Image, Input, Spin, Typography } from 'antd';
import {
  ArrowLeftOutlined,
  ArrowUpOutlined,
  CloseCircleFilled,
  PictureOutlined,
  VerticalAlignBottomOutlined,
} from '@ant-design/icons';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import {
  errorCode,
  getConversation,
  listConversationMessages,
  listTradeAgreements,
  markConversationRead,
  sendMessage,
  uploadFile,
} from '@educycle/api';
import type { Message, TradeAgreementSummary } from '@educycle/api';
import {
  AvatarImage,
  CONVERSATION_KIND_META,
  FileImage,
  LoadingBlock,
  StatusTag,
  newId,
} from '@educycle/shared';
import { useSession } from '../../store/session';
import { useIsMobile } from '../../layout/AppShell';
import { NewCaseModal } from '../governance/NewCaseModal';
import type { NewCasePreset } from '../governance/NewCaseModal';
import { TradeAgreementCard } from './TradeAgreementCard';
import { TradeMessageCard } from './TradeMessageCard';
import { TradeAgreementDrawer } from './TradeAgreementDrawer';
import { DemandDealDrawer } from '../demands/DemandDealDrawer';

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
  const [casePreset, setCasePreset] = useState<NewCasePreset | null>(null);

  const containerRef = useRef<HTMLDivElement>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const latestIdRef = useRef(0); // 已见最大服务端消息 id（0=尚无消息）
  const readableIdRef = useRef(0); // 已“展示”（在底部可见）的最大 id：未读保留的边界（05 §5.2）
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

  // —— 交易约定（05 §3.5）：卖家发起，双方可修改待确认约定 ——
  const [searchParams] = useSearchParams();
  const demandIdParam = searchParams.get('demand') ?? undefined;
  const [agreementOpen, setAgreementOpen] = useState(false);
  const [editingAgreement, setEditingAgreement] = useState<TradeAgreementSummary | null>(null);
  const [dealOpen, setDealOpen] = useState(false);

  const isItemConv = convQ.data?.kind === 'ITEM' && !!convQ.data.item;
  const isDemandConv = convQ.data?.kind === 'DEMAND' && !!convQ.data.sourceDemand;
  const agreementsQ = useQuery({
    queryKey: ['agreements', id],
    queryFn: () => listTradeAgreements(id!),
    enabled: !!id && isItemConv,
  });
  const currentPending = agreementsQ.data?.currentPending ?? null;
  const refreshAgreements = useCallback(
    () => void queryClient.invalidateQueries({ queryKey: ['agreements'] }),
    [queryClient],
  );
  const openSendDrawer = () => {
    setEditingAgreement(null);
    setAgreementOpen(true);
  };
  const openEditDrawer = useCallback((agreement: TradeAgreementSummary) => {
    setEditingAgreement(agreement);
    setAgreementOpen(true);
  }, []);
  /** 卡片动作成功后：重载最新消息（卡片内容随后端最新态刷新）+ 约定/订单缓存。 */
  const refreshMessages = useCallback(async () => {
    if (!id) return;
    try {
      const page = await listConversationMessages(id, { limit: PAGE });
      if (!unmountedRef.current) {
        for (const m of page.messages) seenIdsRef.current.add(m.id);
        setEntries(page.messages.map((m) => ({ key: m.id, server: m })));
      }
    } catch {
      /* 刷新失败忽略，轮询会补 */
    }
  }, [id]);
  const onTradeChanged = useCallback(() => {
    refreshAgreements();
    void queryClient.invalidateQueries({ queryKey: ['orders'] });
    void queryClient.invalidateQueries({ queryKey: ['items'] });
    void queryClient.invalidateQueries({ queryKey: ['my-items'] });
    void refreshMessages();
  }, [refreshAgreements, queryClient, refreshMessages]);
  /** 修改前读取最新约定，预填当前条件并检查是否仍可编辑。 */
  const onTradeEdit = useCallback(
    async (agreementId: string) => {
      if (!id) return;
      try {
        const { currentPending: agreement } = await queryClient.fetchQuery({
          queryKey: ['agreements', id],
          queryFn: () => listTradeAgreements(id),
          staleTime: 0,
        });
        if (!agreement || agreement.id !== String(agreementId) || !agreement.allowedActions.includes('edit')) {
          message.warning('约定状态已变化，当前无法修改');
          void refreshMessages();
          return;
        }
        openEditDrawer(agreement);
      } catch (err) {
        message.error(err instanceof Error ? err.message : '约定加载失败，请重试');
      }
    },
    [id, queryClient, message, openEditDrawer, refreshMessages],
  );

  // —— 已读：防抖上报（仅“已展示”的消息：页面可见且消息区在底部；上翻/隐藏时保留未读） ——
  const scheduleRead = useCallback(() => {
    if (!id) return;
    const maxId = readableIdRef.current;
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
      // 打开即滚到底部：该批消息视为已展示
      readableIdRef.current = latestIdRef.current;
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
    readableIdRef.current = 0;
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
      try {
        // last=0（会话首条消息前）时拉最新一页，保证新会话首条消息可见
        const page = last > 0
          ? await listConversationMessages(id, { afterId: String(last), limit: 50 })
          : await listConversationMessages(id, { limit: PAGE });
        const fresh = page.messages.filter((m) => !seenIdsRef.current.has(m.id));
        if (fresh.length > 0 && !unmountedRef.current) {
          for (const m of fresh) seenIdsRef.current.add(m.id);
          latestIdRef.current = Math.max(last, ...fresh.map((m) => Number(m.id)));
          setEntries((prev) => [...prev, ...fresh.map((m) => ({ key: m.id, server: m }))]);
          if (fresh.some((m) => m.type === 'TRADE')) refreshAgreements();
          const el = containerRef.current;
          const nearBottom = el
            ? el.scrollHeight - el.scrollTop - el.clientHeight < NEAR_BOTTOM
            : true;
          const mine = fresh.some((m) => m.senderId === meId);
          const shown = nearBottom || mine;
          if (shown) {
            requestAnimationFrame(() => {
              const e2 = containerRef.current;
              if (e2) e2.scrollTop = e2.scrollHeight;
            });
            setHasNew(false);
            readableIdRef.current = latestIdRef.current;
          } else {
            // 上翻查看中：新消息保留未读，回到底部再清除
            setHasNew(true);
          }
          scheduleRead();
        }
      } catch {
        /* 轮询失败忽略，下轮重试 */
      }
      timer = window.setTimeout(tick, document.hidden ? POLL_HIDDEN_MS : POLL_MS);
    };
    timer = window.setTimeout(tick, POLL_MS);
    return () => window.clearTimeout(timer);
  }, [id, meId, scheduleRead, refreshAgreements]);

  // —— 离开：清理防抖、补报已读（当前最大可见 id） ——
  useEffect(() => {
    return () => {
      unmountedRef.current = true;
      if (readTimerRef.current) {
        window.clearTimeout(readTimerRef.current);
        readTimerRef.current = null;
      }
      // 离开补报：仅补报“已展示”部分（上翻未看的新消息保留未读）
      const maxId = readableIdRef.current;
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
    if (nearBottom) {
      setHasNew(false);
      // 回到底部：未展示的新消息转为已展示，补报已读（05 §5.2）
      readableIdRef.current = latestIdRef.current;
      scheduleRead();
    }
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
        // 自己的消息发送后自动滚到底部：视为已展示
        readableIdRef.current = latestIdRef.current;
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
      void send({ fileId: pendingImage.fileId, clientMsgId: newId() });
      return;
    }
    const text = input.trim();
    if (!text) return;
    void send({ text, clientMsgId: newId() });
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
  const sourceDemand = conv.sourceDemand ?? null;
  const demandEnded = !!sourceDemand && sourceDemand.status !== 'ACTIVE';
  const demandResolved = sourceDemand?.status === 'RESOLVED';
  const iAmDemandPublisher = !!sourceDemand && sourceDemand.publisherId === meId;
  // 本会话是否有已完成订单（成交会话不显示“已由其他物主成交”横幅）
  const completedInThisConv = (agreementsQ.data?.records.items ?? []).some((r) => r.stage === 'COMPLETED');
  const showDemandEndedBanner = demandEnded && !completedInThisConv;
  const agreementEntry = isDemandConv ? (
    !iAmDemandPublisher && !demandEnded ? (
      <Button
        type="primary"
        ghost
        size={isMobile ? 'middle' : 'small'}
        block={isMobile}
        onClick={() => setDealOpen(true)}
      >
        选择商品协商
      </Button>
    ) : null
  ) : isItemConv && itemRef && !currentPending && !demandEnded ? (
    <Button
      type="primary"
      ghost
      size={isMobile ? 'middle' : 'small'}
      block={isMobile}
      onClick={openSendDrawer}
    >
      发起交易约定
    </Button>
  ) : null;
  // SUSPENDED 仅可在已有订单会话内发送（后端裁决，前端保守禁用输入栏）
  const canSend = !suspended || conv.kind === 'ORDER';

  return (
    // 三段式：头部/输入区固定高度，消息区占满剩余高度（父级 Layout.Content 提供明确高度，
    // 此处 100% 即其内容区高度，不依赖 100vh 估算，页面本身不产生滚动）
    <div style={{ height: '100%', display: 'flex', flexDirection: 'column', gap: 12, minWidth: 0 }}>
      {/* 头部：返回 + 对方 + 关联对象入口 + 发起交易约定（窄屏分行，避免挤压与横向溢出） */}
      <Card
        size="small"
        style={{ flexShrink: 0, borderRadius: 16 }}
        styles={{ body: { padding: isMobile ? 12 : 16 } }}
      >
        <div style={{ display: 'flex', flexDirection: 'column', gap: isMobile ? 8 : 6, minWidth: 0 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: isMobile ? 8 : 12, minWidth: 0 }}>
            <Button
              icon={<ArrowLeftOutlined />}
              size={isMobile ? 'small' : 'middle'}
              onClick={() => navigate('/conversations')}
              style={{ flexShrink: 0 }}
            >
              返回
            </Button>
            <AvatarImage fileId={conv.partner.avatarFileId} size={isMobile ? 32 : 40} />
            <div style={{ flex: 1, minWidth: 0 }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: 6, minWidth: 0 }}>
                <Typography.Text strong ellipsis style={{ minWidth: 0, fontSize: isMobile ? 14 : 16 }}>
                  {conv.partner.nickname}
                </Typography.Text>
                <span style={{ flexShrink: 0 }}>
                  <StatusTag value={conv.kind} meta={CONVERSATION_KIND_META} />
                </span>
              </div>
              {!isMobile && conversationLinks(itemRef, orderRef, sourceDemand, navigate)}
            </div>
            {!isMobile && agreementEntry}
          </div>

          {/* 窄屏：关联对象单独一行，标题最多两行，超出省略 */}
          {isMobile && (
            <div style={{ minWidth: 0 }}>
              {conversationLinks(itemRef, orderRef, sourceDemand, navigate)}
            </div>
          )}
          {isMobile && agreementEntry}
        </div>
      </Card>

      {showDemandEndedBanner && (
        <Alert
          type="warning"
          showIcon
          style={{ flexShrink: 0 }}
          message={
            demandResolved
              ? '该求租已通过其他物主完成交易（交易已完成），本会话已结束（仍可聊天）'
              : '该求租已关闭或过期，本会话已结束（仍可聊天）'
          }
        />
      )}

      {isDemandConv && iAmDemandPublisher && !demandEnded && (
        <Alert
          type="info"
          showIcon
          style={{ flexShrink: 0 }}
          message="对方如有在租商品，可在本会话选择并发起交易约定；你也可以继续聊天。"
        />
      )}

      {/* 待确认交易约定卡片（会话内展示；默认折叠，头部点击展开；确认/修改/拒绝/撤回动作与订单入口） */}
      {isItemConv && itemRef && currentPending && (
        <div style={{ flexShrink: 0 }}>
          <TradeAgreementCard
            key={`${currentPending.id}:${currentPending.agreementRevision}`}
            agreement={currentPending}
            onEdit={() => void onTradeEdit(currentPending.id)}
            onChanged={onTradeChanged}
          />
        </div>
      )}

      {/* 消息区：占满剩余高度（flex:1 + min-height:0 收缩），仅此处允许纵向滚动 */}
      <Card
        size="small"
        style={{ borderRadius: 16, flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column' }}
        styles={{ body: { flex: 1, minHeight: 0, padding: 0, display: 'flex', flexDirection: 'column', position: 'relative' } }}
      >
        <div
          ref={containerRef}
          onScroll={onScroll}
          style={{
            flex: 1,
            overflowY: 'auto',
            padding: isMobile ? '12px 14px' : '20px 28px',
            minHeight: 0,
            background: '#fafafa',
          }}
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
              {renderMessages(
                entries,
                meId,
                resend,
                (m) =>
                  setCasePreset({
                    kind: 'CONTENT_REPORT',
                    targetType: 'MESSAGE',
                    targetId: m.id,
                    summary: m.text || (m.type === 'TRADE' ? '（交易卡片）' : '（图片消息）'),
                  }),
                onTradeEdit,
                onTradeChanged,
              )}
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

      {/* 输入区：固定高度（textarea 多行增高时消息区自动收缩） */}
      <Card size="small" style={{ flexShrink: 0, borderRadius: 16 }} styles={{ body: { padding: 12 } }}>
        <div style={{ border: '1px solid #e8eaed', borderRadius: 14, padding: '10px 12px 8px', background: '#fff' }}>
          {pendingImage && (
            <div style={{ marginBottom: 8, display: 'inline-block', position: 'relative' }}>
              <Image
                src={pendingImage.url}
                width={72}
                height={72}
                preview={false}
                style={{ objectFit: 'cover', borderRadius: 10 }}
              />
              <CloseCircleFilled
                style={{ position: 'absolute', top: -6, right: -6, color: '#8c8c8c', cursor: 'pointer', fontSize: 16 }}
                onClick={removePendingImage}
              />
            </div>
          )}
          <Input.TextArea
            variant="borderless"
            value={input}
            onChange={(e) => setInput(e.target.value)}
            onPressEnter={(e) => {
              if (!e.shiftKey) {
                e.preventDefault();
                doSend();
              }
            }}
            autoSize={{ minRows: 1, maxRows: 5 }}
            maxLength={2000}
            placeholder={canSend ? '输入消息，Enter 发送' : '账号暂停中，仅可在已有订单会话内发送'}
            disabled={!canSend || !!pendingImage}
            style={{ resize: 'none', padding: 0, background: 'transparent', fontSize: 15 }}
          />
          <div style={{ display: 'flex', alignItems: 'center', gap: 4, marginTop: 6 }}>
            <Button
              type="text"
              size="small"
              icon={<PictureOutlined />}
              onClick={() => fileInputRef.current?.click()}
              disabled={!canSend}
            >
              添加图片
            </Button>
            <div style={{ flex: 1 }} />
            <span style={{ fontSize: 12, color: '#9ca3af' }}>{input.length}/2000</span>
            <Button
              type="primary"
              shape="circle"
              icon={<ArrowUpOutlined />}
              onClick={doSend}
              loading={sending}
              disabled={!canSend || (pendingImage ? false : input.trim().length === 0)}
              style={{ marginLeft: 8 }}
            />
          </div>
        </div>
        <input ref={fileInputRef} type="file" accept="image/*" style={{ display: 'none' }} onChange={onPickImage} />
      </Card>

      {/* 08 举报此消息 */}
      <NewCaseModal open={!!casePreset} preset={casePreset} onClose={() => setCasePreset(null)} />

      {/* 求租沟通会话：选择商品后转商品会话 */}
      {isDemandConv && sourceDemand && (
        <DemandDealDrawer
          open={dealOpen}
          demand={{ id: sourceDemand.id, title: sourceDemand.title }}
          onClose={() => setDealOpen(false)}
        />
      )}

      {/* 交易约定抽屉（商品会话，买卖任一方发起、双方修改约定条件） */}
      {isItemConv && itemRef && (
        <TradeAgreementDrawer
          open={agreementOpen}
          onClose={() => setAgreementOpen(false)}
          conversationId={id!}
          item={{ id: itemRef.id, title: itemRef.title }}
          editing={editingAgreement}
          sourceDemandId={demandIdParam ?? sourceDemand?.id}
          onChanged={onTradeChanged}
        />
      )}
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

/**
 * 消息渲染（分组模型）：
 * - 连续同发送人消息为一组（换人或跨天即断组）；
 * - 组内间距 10px，组间距 24px；时间戳（12px 浅色）统一置于消息组下方；
 * - 跨天插入日期分隔条。
 */
function renderMessages(
  entries: ChatEntry[],
  meId: string,
  onResend: (local: PendingMessage) => void,
  onReport: (m: Message) => void,
  onTradeEdit: (agreementId: string) => void,
  onTradeChanged: () => void,
): ReactNode[] {
  const nodes: ReactNode[] = [];
  let group: { isMine: boolean; items: Array<{ key: string; entry: ChatEntry; time: string }> } | null = null;
  let prevDay: string | null = null;

  const flush = () => {
    if (!group) return;
    const g = group;
    group = null;
    const first = g.items[0];
    const last = g.items[g.items.length - 1];
    nodes.push(
      <div
        key={`g-${first.key}`}
        style={{
          display: 'flex',
          flexDirection: 'column',
          alignItems: g.isMine ? 'flex-end' : 'flex-start',
          marginTop: nodes.length === 0 ? 0 : 24,
        }}
      >
        {g.items.map((m, idx) => (
          <MessageBubble
            key={m.key}
            entry={m.entry}
            isMine={g.isMine}
            margin={idx === 0 ? 0 : 10}
            onResend={onResend}
            onReport={onReport}
            onTradeEdit={onTradeEdit}
            onTradeChanged={onTradeChanged}
          />
        ))}
        <div style={{ fontSize: 12, color: '#9ca3af', marginTop: 4, padding: '0 4px' }}>{last.time}</div>
      </div>,
    );
  };

  entries.forEach((entry, i) => {
    const d = new Date('server' in entry ? entry.server.createdAt : entry.local.createdAt);
    const day = Number.isNaN(d.getTime()) ? '' : dayKeyOf(d);
    const isMine = 'local' in entry ? true : entry.server.senderId === meId;

    if (prevDay !== null && day && day !== prevDay) {
      flush();
      nodes.push(
        <div key={`day-${i}`} style={{ textAlign: 'center', margin: '14px 0 18px' }}>
          <span
            style={{
              background: '#f0f1f3',
              color: '#8c8c8c',
              fontSize: 12,
              padding: '2px 12px',
              borderRadius: 10,
              display: 'inline-block',
            }}
          >
            {dayLabelOf(d)}
          </span>
        </div>,
      );
    }

    if (group && group.isMine !== isMine) flush();
    if (!group) group = { isMine, items: [] };
    group.items.push({ key: entry.key, entry, time: groupTimeOf(d, day) });
    if (day) prevDay = day;
  });
  flush();

  return nodes;
}

/** 组时间戳：当天只显示 HH:mm，跨天显示 MM-DD HH:mm。 */
function groupTimeOf(d: Date, day: string): string {
  if (Number.isNaN(d.getTime())) return '';
  if (day === dayKeyOf(new Date())) return clockOf(d);
  return formatDateTime(d.toISOString());
}

/** 单条气泡（组内使用；组间距/时间戳由 renderMessages 处理）。 */
function MessageBubble({
  entry,
  isMine,
  margin,
  onResend,
  onReport,
  onTradeEdit,
  onTradeChanged,
}: {
  entry: ChatEntry;
  isMine: boolean;
  margin: number;
  onResend: (local: PendingMessage) => void;
  onReport: (m: Message) => void;
  onTradeEdit: (agreementId: string) => void;
  onTradeChanged: () => void;
}) {
  if ('local' in entry) {
    const p = entry.local;
    const failed = p.status === 'failed';
    return (
      <div
        style={{
          display: 'flex',
          flexDirection: 'column',
          alignItems: 'flex-end',
          maxWidth: '72%',
          marginTop: margin,
        }}
      >
        {p.type === 'IMAGE' && p.fileId ? (
          <FileImage fileId={p.fileId} size={{ width: 180, height: 135 }} />
        ) : (
          <BubbleBox isMine>{p.text}</BubbleBox>
        )}
        {(p.status === 'sending' || failed) && (
          <div style={{ fontSize: 12, marginTop: 4, color: failed ? '#ff4d4f' : '#9ca3af' }}>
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
        )}
      </div>
    );
  }

  const m = entry.server;

  if (m.hidden) {
    return (
      <div style={{ marginTop: margin, fontSize: 12, color: '#bfbfbf', fontStyle: 'italic', padding: '6px 4px' }}>
        该消息已被隐藏
      </div>
    );
  }

  // TRADE 卡片：独立布局（不套气泡），trade 视图缺失时回退文本气泡
  if (m.type === 'TRADE' && m.trade) {
    return (
      <div style={{ display: 'flex', flexDirection: 'column', alignItems: isMine ? 'flex-end' : 'flex-start', marginTop: margin }}>
        <TradeMessageCard
          card={m.trade}
          fallbackText={m.text ?? ''}
          onEdit={() => onTradeEdit(m.trade!.orderId)}
          onChanged={onTradeChanged}
        />
        {!isMine && (
          <div style={{ marginTop: 2, padding: '0 4px' }}>
            <Typography.Link style={{ fontSize: 12, color: '#bfbfbf' }} onClick={() => onReport(m)}>
              举报此消息
            </Typography.Link>
          </div>
        )}
      </div>
    );
  }

  return (
    <div
      style={{
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'flex-start',
        maxWidth: '72%',
        marginTop: margin,
      }}
    >
      {m.type === 'IMAGE' ? (
        <FileImage fileId={m.fileId ?? null} size={{ width: 180, height: 135 }} />
      ) : (
        <BubbleBox isMine={isMine}>{m.text}</BubbleBox>
      )}
      {!isMine && (
        <div style={{ marginTop: 2, padding: '0 4px' }}>
          <Typography.Link style={{ fontSize: 12, color: '#bfbfbf' }} onClick={() => onReport(m)}>
            举报此消息
          </Typography.Link>
        </div>
      )}
    </div>
  );
}

/** 气泡本体：15px 字号、12/16 内边距、圆角（来源侧收角）；宽度随行限宽（72%）。 */
function BubbleBox({ isMine, children }: { isMine: boolean; children: ReactNode }) {
  return (
    <div
      style={{
        padding: '12px 16px',
        fontSize: 15,
        lineHeight: 1.5,
        whiteSpace: 'pre-wrap',
        wordBreak: 'break-word',
        borderRadius: isMine ? '16px 16px 4px 16px' : '16px 16px 16px 4px',
        background: isMine ? '#1677ff' : '#fff',
        color: isMine ? '#fff' : 'rgba(0,0,0,.85)',
        boxShadow: isMine ? 'none' : '0 1px 3px rgba(0,0,0,0.06)',
      }}
    >
      {children}
    </div>
  );
}

function formatDateTime(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  return `${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${clockOf(d)}`;
}

/** 会话头部关联对象入口：商品/订单 + 来源求租；窄屏商品标题最多两行。 */
function conversationLinks(
  itemRef: { id: string; title: string } | null,
  orderRef: { id: string; orderNo: string } | null,
  sourceDemand: { id: string; title: string } | null,
  navigate: (path: string) => void,
) {
  const clamp2: React.CSSProperties = {
    display: '-webkit-box',
    WebkitLineClamp: 2,
    WebkitBoxOrient: 'vertical',
    overflow: 'hidden',
    wordBreak: 'break-word',
  };
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 4, minWidth: 0, fontSize: 13 }}>
      {itemRef ? (
        <Typography.Link
          onClick={() => navigate(`/items/${itemRef.id}`)}
          style={clamp2}
          title={`查看商品：${itemRef.title}`}
        >
          查看商品：{itemRef.title}
        </Typography.Link>
      ) : orderRef ? (
        <Typography.Link
          onClick={() => navigate(`/orders/${orderRef.id}`)}
          ellipsis
          title={`查看订单：${orderRef.orderNo || orderRef.id}`}
        >
          查看订单：{orderRef.orderNo || orderRef.id}
        </Typography.Link>
      ) : null}
      {sourceDemand && (
        <Typography.Link
          onClick={() => navigate(`/demands/${sourceDemand.id}`)}
          ellipsis
          title={`来自求租：${sourceDemand.title}`}
        >
          来自求租：{sourceDemand.title}
        </Typography.Link>
      )}
    </div>
  );
}
