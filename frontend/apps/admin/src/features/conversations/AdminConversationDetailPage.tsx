import { useCallback, useEffect, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { App, Button, Card, Divider, Drawer, Space, Spin, Table, Tag, Typography } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { ArrowLeftOutlined } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import {
  getAdminConversation,
  hideAdminMessage,
  listAdminConversationAgreements,
  listAdminConversationMessages,
  showAdminMessage,
} from '@educycle/api';
import type { Message, TradeAgreementSummary } from '@educycle/api';
import {
  AiContentReviewBlock,
  CONVERSATION_KIND_META,
  EmptyState,
  ErrorState,
  LoadingBlock,
  MESSAGE_VISIBILITY_META,
  ORDER_STAGE_META,
  PageHeader,
  StatusTag,
  formatCentsYuan,
  formatDateTime,
  orderStageColor,
  orderStageLabel,
  useErrorHandler,
  useFileUrl,
  useReasonModal,
} from '@educycle/shared';

const SIZE = 20;

/**
 * 消息监管详情（05 §3.5）：全量消息（含 HIDDEN 原文，游标翻页，上翻累积）；
 * 行操作：隐藏（原因必填）/ 恢复（确认），均记审计；页面只读，不能代发消息。
 * 操作后刷新消息列表（学生端重进会话页看到占位）。
 */
export function AdminConversationDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const { message, modal } = App.useApp();
  const handleApiError = useErrorHandler({});
  const reasonModal = useReasonModal();

  const [messages, setMessages] = useState<Message[]>([]);
  const [hasMoreOlder, setHasMoreOlder] = useState(false);
  const [loading, setLoading] = useState(false);
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [aiMsg, setAiMsg] = useState<Message | null>(null);

  const convQ = useQuery({
    queryKey: ['admin', 'conversations', 'detail', id],
    queryFn: () => getAdminConversation(id!),
    enabled: !!id,
  });

  // 商品会话的交易约定（只读排查：待确认/历史记录）
  const agreementsQ = useQuery({
    queryKey: ['admin', 'agreements', id],
    queryFn: () => listAdminConversationAgreements(id!),
    enabled: !!id && (convQ.data?.kind === 'ITEM' || convQ.data?.kind === 'DEMAND'),
    retry: false,
  });

  const load = useCallback(async (cursor?: string) => {
    if (!id) return;
    const page = await listAdminConversationMessages(id, { beforeId: cursor, limit: SIZE });
    setMessages((prev) => (cursor ? [...page.messages, ...prev] : page.messages));
    setHasMoreOlder(page.hasMoreOlder);
  }, [id]);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    setMessages([]);
    setHasMoreOlder(false);
    load()
      .catch(() => {})
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  const loadOlder = async () => {
    const oldest = messages[0];
    if (!id || !oldest || !hasMoreOlder || loadingOlder) return;
    setLoadingOlder(true);
    try {
      await load(oldest.id);
    } catch (err) {
      handleApiError(err);
    } finally {
      setLoadingOlder(false);
    }
  };

  const refreshMessages = () => {
    void load().catch((err) => handleApiError(err));
  };

  const senderName = (senderId: string): string => {
    const conv = convQ.data;
    if (!conv) return senderId;
    if (conv.participant1.id === senderId) return conv.participant1.nickname;
    if (conv.participant2.id === senderId) return conv.participant2.nickname;
    return senderId;
  };

  const doHide = async (m: Message) => {
    const reason = await reasonModal.open({
      title: '隐藏消息',
      content: '隐藏后学生端参与者不可再读原文/原图（显示“该消息已被隐藏”）。',
      danger: true,
      okText: '隐藏',
    });
    if (!reason) return;
    try {
      await hideAdminMessage(m.id, reason);
      message.success('已隐藏');
      refreshMessages();
    } catch (err) {
      handleApiError(err);
    }
  };

  const doShow = (m: Message) => {
    modal.confirm({
      title: '恢复消息显示？',
      content: '恢复后学生端参与者可再次看到原文。',
      okText: '恢复',
      onOk: async () => {
        try {
          await showAdminMessage(m.id);
          message.success('已恢复显示');
          refreshMessages();
        } catch (err) {
          handleApiError(err);
        }
      },
    });
  };

  const columns: ColumnsType<Message> = [
    {
      title: '发送人',
      dataIndex: 'senderId',
      width: 130,
      render: (v: string) => <Typography.Text strong>{senderName(v)}</Typography.Text>,
    },
    {
      title: '时间',
      dataIndex: 'createdAt',
      width: 160,
      render: (v: string) => formatDateTime(v),
    },
    {
      title: '类型',
      dataIndex: 'type',
      width: 80,
      render: (v: string) => <Tag>{v === 'IMAGE' ? '图片' : '文本'}</Tag>,
    },
    {
      title: '内容（含隐藏原文）',
      key: 'content',
      render: (_: unknown, m) => <MessageContent m={m} />,
    },
    {
      title: '状态',
      dataIndex: 'hidden',
      width: 90,
      render: (hidden: boolean) => (
        <StatusTag value={hidden ? 'HIDDEN' : 'VISIBLE'} meta={MESSAGE_VISIBILITY_META} />
      ),
    },
    {
      title: '操作',
      key: 'ops',
      width: 150,
      fixed: 'right',
      render: (_: unknown, m) => (
        <Space size={4}>
          {m.hidden ? (
            <Button size="small" onClick={() => doShow(m)}>
              恢复
            </Button>
          ) : (
            <Button size="small" danger ghost onClick={() => void doHide(m)}>
              隐藏
            </Button>
          )}
          <Button size="small" onClick={() => setAiMsg(m)}>
            AI 检查
          </Button>
        </Space>
      ),
    },
  ];

  const conv = convQ.data;
  const targetItem = convQ.data?.item ?? null;
  const targetOrder = convQ.data?.order ?? null;

  if (convQ.isLoading) return <LoadingBlock tip="会话加载中" />;
  if (convQ.isError || !conv) {
    return (
      <div>
        <PageHeader title="消息监管" />
        <Card size="small">
          <ErrorState message="会话不存在或加载失败" onRetry={() => void convQ.refetch()} />
          <div style={{ textAlign: 'center', marginTop: 8 }}>
            <Button onClick={() => navigate('/admin/conversations')}>返回列表</Button>
          </div>
        </Card>
      </div>
    );
  }

  return (
    <div>
      <PageHeader
        title="消息监管"
        extra={
          <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/admin/conversations')}>
            返回列表
          </Button>
        }
      />

      {/* 会话概览：双方 + 关联对象 */}
      <Card size="small" style={{ marginBottom: 12 }}>
        <Space direction="vertical" size={6} style={{ width: '100%' }}>
          <Space size={8} wrap>
            <StatusTag value={conv.kind} meta={CONVERSATION_KIND_META} />
            <Typography.Text strong>{conv.participant1.nickname}</Typography.Text>
            <Typography.Text type="secondary">↔</Typography.Text>
            <Typography.Text strong>{conv.participant2.nickname}</Typography.Text>
          </Space>
          <div style={{ fontSize: 13 }}>
            {targetItem ? (
              <Typography.Link onClick={() => navigate(`/admin/items/${targetItem.id}`)}>
                商品：{targetItem.title}
              </Typography.Link>
            ) : targetOrder ? (
              <Typography.Link onClick={() => navigate(`/admin/orders/${targetOrder.id}`)}>
                订单：{targetOrder.orderNo || targetOrder.id}
              </Typography.Link>
            ) : conv.sourceDemand ? (
              <Typography.Text type="secondary">求租：{conv.sourceDemand.title}</Typography.Text>
            ) : (
              <Typography.Text type="secondary">无关联对象</Typography.Text>
            )}
            <Typography.Text type="secondary" style={{ marginLeft: 12 }}>
              创建于 {formatDateTime(conv.createdAt)}
            </Typography.Text>
          </div>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            监管视图为只读：可隐藏/恢复消息（记审计），不能代发消息。
          </Typography.Text>
        </Space>
      </Card>

      {/* 交易约定（商品会话；只读排查） */}
      {(conv.kind === 'ITEM' || conv.kind === 'DEMAND') &&
        (agreementsQ.data?.currentPending != null || (agreementsQ.data?.records.items.length ?? 0) > 0) && (
          <Card size="small" style={{ marginBottom: 12 }}>
            <Space direction="vertical" size={8} style={{ width: '100%' }}>
              <Typography.Text strong>交易约定</Typography.Text>
              {agreementsQ.data!.currentPending && (
                <AdminAgreementRow a={agreementsQ.data!.currentPending} />
              )}
              {agreementsQ.data!.records.items
                .filter((a) => a.id !== agreementsQ.data!.currentPending?.id)
                .map((a) => (
                  <AdminAgreementRow key={a.id} a={a} />
                ))}
            </Space>
          </Card>
        )}

      {/* 消息列表（游标翻页，含 HIDDEN 原文） */}
      <Card size="small">
        {hasMoreOlder && (
          <div style={{ textAlign: 'center', marginBottom: 8 }}>
            <Button loading={loadingOlder} onClick={() => void loadOlder()}>
              加载更早消息
            </Button>
          </div>
        )}
        {loading ? (
          <LoadingBlock tip="消息加载中" />
        ) : messages.length === 0 ? (
          <EmptyState description="该会话还没有消息" />
        ) : (
          <Table
            rowKey="id"
            size="small"
            columns={columns}
            dataSource={messages}
            pagination={false}
            scroll={{ x: 900 }}
          />
        )}
      </Card>

      {/* AI 内容检查（单条消息，12 §3.6；建议与人工隐藏/恢复分离） */}
      <Drawer
        title="AI 内容检查"
        open={aiMsg != null}
        onClose={() => setAiMsg(null)}
        width={480}
        destroyOnClose
      >
        {aiMsg && (
          <Space direction="vertical" size={12} style={{ width: '100%' }}>
            <MessageContent m={aiMsg} />
            <Divider style={{ margin: '4px 0' }} />
            <AiContentReviewBlock targetType="MESSAGE" targetId={aiMsg.id} />
          </Space>
        )}
      </Drawer>
      {reasonModal.node}
    </div>
  );
}

/** 消息内容：TEXT 原文 / IMAGE 预览；隐藏消息附标记（原文仍可读）。 */
function MessageContent({ m }: { m: Message }) {
  if (m.type === 'IMAGE') {
    return (
      <Space size={8}>
        <AdminImagePreview fileId={m.fileId ?? null} />
        {m.hidden && <Tag color="warning">已对学生端隐藏</Tag>}
      </Space>
    );
  }
  return (
    <Space size={8} wrap>
      <Typography.Text
        style={{
          whiteSpace: 'pre-wrap',
          wordBreak: 'break-word',
          maxWidth: 480,
          display: 'inline-block',
        }}
      >
        {m.text || '—'}
      </Typography.Text>
      {m.hidden && <Tag color="warning">已对学生端隐藏</Tag>}
    </Space>
  );
}

/** 监管端图片预览（鉴权 blob；隐藏消息原文图仍可读）。 */
function AdminImagePreview({ fileId }: { fileId: string | null }) {
  const { url, error } = useFileUrl(fileId);
  if (!fileId) return <span style={{ color: '#bfbfbf', fontSize: 12 }}>（无图片）</span>;
  if (error) return <span style={{ color: '#ff4d4f', fontSize: 12 }}>图片加载失败</span>;
  if (!url) return <Spin size="small" />;
  return (
    <img
      src={url}
      alt="消息图片"
      style={{ maxHeight: 96, maxWidth: 160, borderRadius: 6, display: 'block' }}
    />
  );
}

/** 交易约定行（只读）：状态 + 约定摘要 + 订单入口。 */
function AdminAgreementRow({ a }: { a: TradeAgreementSummary }) {
  const navigate = useNavigate();
  const pending = a.stage === 'PENDING_RESPONSE';
  const sale = a.orderType === 'SALE';
  const t = a.terms;
  return (
    <div style={{ background: '#fafafa', borderRadius: 10, padding: 10 }}>
      <Space size={8} wrap>
        <StatusTag
          value={a.stage}
          meta={{
            ...ORDER_STAGE_META,
            [a.stage]: {
              label: orderStageLabel(a.stage, sale ? 'SALE' : 'RENTAL'),
              color: orderStageColor(a.stage),
            },
          }}
        />
        <Typography.Text strong style={{ fontSize: 13 }}>
          {sale ? '出售' : '租赁'}约定 {a.orderNo}（第 {a.agreementRevision} 版{a.locked ? ' · 已锁定' : ''}）
        </Typography.Text>
        {sale ? (
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            最终价 {formatCentsYuan(Number(t.finalPriceCents ?? 0))}
          </Typography.Text>
        ) : (
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            {t.startDate ?? '—'} 起 {t.rentDays ?? '—'} 天，{t.returnDueDate ?? '—'} 应还
          </Typography.Text>
        )}
        {!sale && (
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            总租金 {formatCentsYuan(Number(t.baseRentCents ?? 0))} · 押金 {
              Number(t.depositCents ?? 0) > 0 ? formatCentsYuan(Number(t.depositCents)) : '无'
            }
          </Typography.Text>
        )}
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          面交时应付 {formatCentsYuan(Number(t.dueAtHandoverCents ?? 0))}
        </Typography.Text>
        {pending && t.responseDeadlineAt && (
          <Typography.Text type="warning" style={{ fontSize: 12 }}>
            待双方确认，{formatDateTime(t.responseDeadlineAt)} 前处理
          </Typography.Text>
        )}
      </Space>
      {t.agreementNote && (
        <div style={{ marginTop: 4 }}>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            说明：{t.agreementNote}
          </Typography.Text>
        </div>
      )}
      <div style={{ marginTop: 6 }}>
        <Button size="small" type="link" style={{ padding: 0 }} onClick={() => navigate(`/admin/orders/${a.id}`)}>
          查看订单 →
        </Button>
      </div>
    </div>
  );
}
