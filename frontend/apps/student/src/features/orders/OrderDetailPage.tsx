import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Card,
  DatePicker,
  Divider,
  Input,
  InputNumber,
  Modal,
  Popconfirm,
  Rate,
  Select,
  Space,
  Steps,
  Tag,
  Timeline,
  Typography,
  message,
} from 'antd';
import { ArrowLeftOutlined, MessageOutlined, WarningOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { useNavigate, useParams } from 'react-router-dom';
import {
  acceptChange,
  acceptOrder,
  createCase,
  createConversation,
  createOrderReview,
  errorCode,
  getOrder,
  listMeetingPlaces,
  listOrderHandovers,
  listOrderReviews,
  proposeChange,
  rejectChange,
  rejectOrder,
  withdrawChange,
  withdrawOrder,
} from '@educycle/api';
import type { OrderChangeInline, OrderDetail, HandoverListItem } from '@educycle/api';
import {
  CHANGE_STATUS_META,
  CHANGE_TYPE_META,
  DUE_CONTEXT_META,
  FileImage,
  HANDOVER_KIND_META,
  HANDOVER_STATUS_META,
  LoadingBlock,
  ErrorState,
  ORDER_EVENT_META,
  ORDER_STAGE_META,
  ORDER_TYPE_META,
  SETTLEMENT_META,
  FUND_TYPE_META,
  PageHeader,
  StatusTag,
  formatCentsYuan,
  formatDateTime,
  useReasonModal,
} from '@educycle/shared';
import { useSession } from '../../store/session';
import { FundSection } from './FundSection';

function RowLine({ k, v, strong }: { k: string; v: string; strong?: boolean }) {
  return (
    <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12 }}>
      <span style={{ color: '#6b7280' }}>{k}</span>
      <Typography.Text strong={strong} style={{ color: strong ? '#d4380d' : '#1f2937' }}>
        {v}
      </Typography.Text>
    </div>
  );
}

const REASON_TYPE_OPTIONS = [
  { value: 'MISMATCH', label: '货不对板' },
  { value: 'NO_SHOW', label: '未按时出现' },
  { value: 'DAMAGE', label: '物品损坏' },
  { value: 'FRAUD', label: '欺诈' },
  { value: 'PROHIBITED', label: '禁售物品' },
  { value: 'OFFLINE_INDUCE', label: '引导线下交易' },
  { value: 'LOW_PRICE_BAIT', label: '低价引流' },
  { value: 'SPAM', label: '刷屏' },
  { value: 'PRIVACY', label: '隐私' },
  { value: 'OTHER', label: '其他' },
];

/** 阶段步骤条（按订单类型）；终态由 Alert 展示。 */
function StageSteps({ order }: { order: OrderDetail }) {
  const items =
    order.orderType === 'RENTAL'
      ? ['下单', '待交接', '租出中', '待归还', '待结算', '完成']
      : ['下单', '待交接', '完成'];
  const idx: Record<string, number> = {
    PENDING_RESPONSE: 0,
    AWAITING_HANDOVER: 1,
    RENTING: 2,
    AWAITING_RETURN: 3,
    AWAITING_SETTLEMENT: 4,
    COMPLETED: items.length - 1,
  };
  if (order.stage === 'CANCELLED')
    return <Alert type="warning" showIcon message="订单已取消" />;
  if (order.stage === 'ABNORMAL_CLOSED')
    return <Alert type="error" showIcon message="订单已被后台异常关闭" />;
  const current = idx[order.stage] ?? 0;
  return (
    <Steps
      size="small"
      items={items.map((t) => ({ title: t }))}
      current={current}
      status={order.stage === 'COMPLETED' ? 'finish' : 'process'}
    />
  );
}

/** 变更提议内容摘要。 */
function ProposalText({ c, placeName }: { c: OrderChangeInline; placeName: (id: string) => string }) {
  const p = c.proposal ?? {};
  switch (c.type) {
    case 'CANCEL':
      return <span>原因：{String(p.reason ?? '—')}</span>;
    case 'RESCHEDULE':
      return (
        <span>
          新面交点：{placeName(String(p.meetingPlaceId ?? ''))} · 新时间：{formatDateTime(p.meetingTime as string)}
        </span>
      );
    case 'RETURN_SCHEDULE':
      return (
        <span>
          归还日期：{String(p.returnDate ?? '—')} · {placeName(String(p.returnMeetingPlaceId ?? ''))} ·{' '}
          {formatDateTime(p.returnMeetingTime as string)}
          {p.note ? ` · 备注：${String(p.note)}` : ''}
        </span>
      );
    case 'AMOUNT_ADJUST': {
      const amt = typeof p.amountCents === 'number' ? formatCentsYuan(p.amountCents as number) : '—';
      return (
        <span>
          {FUND_TYPE_META[String(p.fundType)]?.label ?? String(p.fundType)} {amt} · 结算：
          {SETTLEMENT_META[String(p.settlement)]?.label ?? String(p.settlement ?? '—')}
          {p.note ? ` · 备注：${String(p.note)}` : ''}
        </span>
      );
    }
    default:
      return null;
  }
}

/**
 * 订单详情（06 §3.3）：阶段步骤、商品快照与金额、动作区、变更协商、交接摘要、
 * 款项区（07）、评价、时间线。动作后统一重取详情 + 交接 + 款项 + 列表。
 */
export function OrderDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const qc = useQueryClient();
  const myId = useSession((s) => s.user?.id);
  const myNick = useSession((s) => s.user?.nickname ?? '');

  const orderQ = useQuery({
    queryKey: ['orders', 'detail', id],
    queryFn: () => getOrder(id!),
    retry: 0,
  });
  const handoversQ = useQuery({
    queryKey: ['orders', 'handovers', id],
    queryFn: () => listOrderHandovers(id!),
    retry: 0,
    enabled: !!id,
  });
  const placesQ = useQuery({ queryKey: ['meeting-places'], queryFn: listMeetingPlaces, staleTime: 10 * 60_000 });

  const order = orderQ.data;
  const iAmOwner = order && myId != null && order.owner.id === myId;

  const refresh = () => {
    void orderQ.refetch();
    void handoversQ.refetch();
    qc.invalidateQueries({ queryKey: ['orders', 'funds', id] });
    qc.invalidateQueries({ queryKey: ['orders', 'reviews', id] });
    qc.invalidateQueries({ queryKey: ['orders', 'list'] });
  };

  const reasonModal = useReasonModal();

  // —— 订单动作 ——
  const orderAct = useMutation({
    mutationFn: (a: 'accept' | 'reject' | 'withdraw') => {
      if (a === 'accept') return acceptOrder(id!);
      if (a === 'reject') return rejectOrder(id!, pendingRejectReason);
      return withdrawOrder(id!);
    },
    onSuccess: () => {
      message.success('操作成功');
      refresh();
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'ORDER_RESPONSE_EXPIRED') {
        message.warning('响应已超时，订单已自动取消');
        refresh();
        return;
      }
      message.error(err instanceof Error ? err.message : '操作失败，请刷新');
      refresh();
    },
  });
  const [pendingRejectReason, setPendingRejectReason] = useState<string | undefined>(undefined);

  // —— 变更 ——
  const [changeType, setChangeType] = useState<'CANCEL' | 'RESCHEDULE' | 'RETURN_SCHEDULE' | 'AMOUNT_ADJUST' | null>(null);
  const [cReason, setCReason] = useState('');
  const [cPlace, setCPlace] = useState<string | undefined>(undefined);
  const [cTime, setCTime] = useState<dayjs.Dayjs | null>(null);
  const [cReturnDate, setCReturnDate] = useState<dayjs.Dayjs | null>(null);
  const [cReturnPlace, setCReturnPlace] = useState<string | undefined>(undefined);
  const [cReturnTime, setCReturnTime] = useState<dayjs.Dayjs | null>(null);
  const [cNote, setCNote] = useState('');
  const [cFundType, setCFundType] = useState('ADJUSTMENT');
  const [cAmount, setCAmount] = useState<number | null>(null);
  const [cPayer, setCPayer] = useState('');
  const [cSettlement, setCSettlement] = useState('CASH');
  const [cAgainst, setCAgainst] = useState<string | undefined>(undefined);

  const changeMut = useMutation({
    mutationFn: (a: { action: 'propose' | 'accept' | 'reject' | 'withdraw'; change?: OrderChangeInline; reason?: string }) => {
      if (a.action === 'accept' && a.change) return acceptChange(a.change.id);
      if (a.action === 'reject' && a.change) return rejectChange(a.change.id, a.reason ?? '');
      if (a.action === 'withdraw' && a.change) return withdrawChange(a.change.id);
      const proposal: Record<string, unknown> = {};
      if (changeType === 'CANCEL') proposal.reason = cReason;
      if (changeType === 'RESCHEDULE') {
        proposal.meetingPlaceId = cPlace;
        proposal.meetingTime = cTime?.toISOString();
      }
      if (changeType === 'RETURN_SCHEDULE') {
        proposal.returnDate = cReturnDate?.format('YYYY-MM-DD');
        proposal.returnMeetingPlaceId = cReturnPlace;
        proposal.returnMeetingTime = cReturnTime?.toISOString();
        if (cNote) proposal.note = cNote;
      }
      if (changeType === 'AMOUNT_ADJUST') {
        proposal.fundType = cFundType;
        proposal.amountCents = Math.round((cAmount ?? 0) * 100);
        proposal.payerId = cPayer;
        proposal.payeeId = iAmOwner ? order!.buyer.id : order!.owner.id;
        proposal.settlement = cSettlement;
        if (cSettlement === 'DEPOSIT_OFFSET') proposal.againstFundId = cAgainst;
        if (cNote) proposal.note = cNote;
      }
      return proposeChange({ orderId: id!, changeType: changeType!, proposal });
    },
    onSuccess: () => {
      message.success('操作成功');
      setChangeType(null);
      refresh();
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'CONFLICT') message.warning('已有同类变更待处理');
      else message.error(err instanceof Error ? err.message : '操作失败，请重试');
    },
  });

  // —— 联系对方 / 发起纠纷 ——
  const contactMut = useMutation({
    mutationFn: () => createConversation({ kind: 'ORDER', orderId: id! }),
    onSuccess: (conv) => navigate(`/conversations/${conv.id}`),
    onError: (err) => message.error(err instanceof Error ? err.message : '创建会话失败'),
  });

  const [disputeOpen, setDisputeOpen] = useState(false);
  const [dReason, setDReason] = useState('OTHER');
  const [dDesc, setDDesc] = useState('');
  const [dFiles, setDFiles] = useState<string[]>([]);
  const disputeMut = useMutation({
    mutationFn: () =>
      createCase({
        kind: 'DISPUTE',
        targetType: 'ORDER',
        targetId: id!,
        reasonType: dReason,
        description: dDesc || undefined,
        evidenceFileIds: dFiles,
      }),
    onSuccess: () => {
      message.success('纠纷已提交，等待平台处理');
      setDisputeOpen(false);
      refresh();
    },
    onError: (err) => message.error(err instanceof Error ? err.message : '提交失败'),
  });

  // —— 评价 ——
  const reviewsQ = useQuery({
    queryKey: ['orders', 'reviews', id],
    queryFn: () => listOrderReviews(id!, 0, 10),
    enabled: !!order && order.stage === 'COMPLETED',
    retry: 0,
  });
  const [reviewOpen, setReviewOpen] = useState(false);
  const [rScore, setRScore] = useState(0);
  const [rContent, setRContent] = useState('');
  const reviewMut = useMutation({
    mutationFn: () => createOrderReview(id!, { score: rScore, content: rContent || undefined }),
    onSuccess: () => {
      message.success('评价已提交');
      setReviewOpen(false);
      setRScore(0);
      setRContent('');
      refresh();
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'CONFLICT' || code === 'VALIDATION_ERROR') message.warning('该订单你已评价过');
      else message.error(err instanceof Error ? err.message : '评价失败');
      refresh();
    },
  });

  if (orderQ.isLoading) return <LoadingBlock tip="订单加载中" />;
  if (orderQ.isError)
    return (
      <div style={{ maxWidth: 880, margin: '0 auto' }}>
        <ErrorState message="订单加载失败" onRetry={() => void orderQ.refetch()} />
      </div>
    );
  if (!order) return null;

  const actions = order.allowedActions ?? [];
  const terminal = ['COMPLETED', 'CANCELLED', 'ABNORMAL_CLOSED'].includes(order.stage);
  const placeName = (pid: string) => placesQ.data?.find((p) => p.id === pid)?.name ?? '—';
  const depositRow = order.funds.find((f) => f.type === 'DEPOSIT');
  const handoverKind =
    order.stage === 'AWAITING_HANDOVER'
      ? order.orderType === 'RENTAL'
        ? 'RENT_OUT'
        : 'SALE'
      : order.stage === 'RENTING' || order.stage === 'AWAITING_RETURN'
        ? 'RETURN'
        : null;

  const myReview = reviewsQ.data?.items.find((r) => r.reviewerNickname === myNick);
  const openChange = (t: 'CANCEL' | 'RESCHEDULE' | 'RETURN_SCHEDULE' | 'AMOUNT_ADJUST') => {
    setChangeType(t);
    setCReason('');
    setCPlace(undefined);
    setCTime(null);
    setCReturnDate(null);
    setCReturnPlace(undefined);
    setCReturnTime(null);
    setCNote('');
    setCFundType('ADJUSTMENT');
    setCAmount(null);
    setCPayer(myId ?? '');
    setCSettlement('CASH');
    setCAgainst(undefined);
  };

  return (
    <div style={{ maxWidth: 880, margin: '0 auto' }}>
      <PageHeader
        title={
          <Space size={8} wrap>
            <Button type="text" icon={<ArrowLeftOutlined />} onClick={() => navigate('/orders')} style={{ padding: '0 4px' }} />
            订单详情
          </Space>
        }
        extra={
          <Space size={6} wrap>
            <StatusTag value={order.orderType} meta={ORDER_TYPE_META} />
            <StatusTag value={order.stage} meta={ORDER_STAGE_META} />
            {order.disputeFlag && <Tag color="red">争议中</Tag>}
          </Space>
        }
      >
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          单号 {order.orderNo} · 创建 {formatDateTime(order.timeline?.length ? [...order.timeline].sort((a, b) => (a.at < b.at ? -1 : 1))[0].at : null)}
        </Typography.Text>
      </PageHeader>

      <Space direction="vertical" size={14} style={{ width: '100%' }}>
        {/* ① 阶段 */}
        <Card size="small" style={{ borderRadius: 12 }}>
          <StageSteps order={order} />
        </Card>

        {/* ② 商品快照 + 金额 + 安排 */}
        <Card size="small" style={{ borderRadius: 12 }}>
          <div style={{ display: 'flex', gap: 12, alignItems: 'flex-start' }}>
            {order.item.image ? <FileImage fileId={order.item.image} width={72} height={72} /> : null}
            <div style={{ minWidth: 0, flex: 1 }}>
              <Typography.Link onClick={() => navigate(`/items/${order.item.id}`)} strong style={{ fontSize: 14 }}>
                {order.item.title}
              </Typography.Link>
              {order.item.categoryName && (
                <div>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    品类：{order.item.categoryName}
                  </Typography.Text>
                </div>
              )}
            </div>
          </div>
          <Divider style={{ margin: '10px 0' }} />
          <div style={{ display: 'flex', flexDirection: 'column', gap: 4, fontSize: 13 }}>
            <RowLine k={order.orderType === 'RENTAL' ? `日租 × ${order.amounts.rentDays ?? '—'} 天` : '售价'} v={formatCentsYuan(order.orderType === 'RENTAL' ? order.amounts.baseRentCents : order.amounts.unitPriceCents)} />
            {order.orderType === 'RENTAL' && (
              <RowLine k="押金" v={order.amounts.depositCents > 0 ? formatCentsYuan(order.amounts.depositCents) : '无押金'} />
            )}
            {order.amounts.fees.map((f, i) => (
              <RowLine key={i} k={`${FUND_TYPE_META[f.type]?.label ?? f.type}${f.note ? `（${f.note}）` : ''}`} v={formatCentsYuan(f.amountCents)} />
            ))}
            <RowLine k="订单总额" v={formatCentsYuan(order.amounts.totalCents)} strong />
          </div>
          <Divider style={{ margin: '10px 0' }} />
          <div style={{ display: 'flex', flexDirection: 'column', gap: 4, fontSize: 13 }}>
            {order.orderType === 'RENTAL' && <RowLine k="开始日期" v={order.schedule.startDate ?? '—'} />}
            {order.orderType === 'RENTAL' && <RowLine k="应归还日期" v={order.schedule.returnDueDate ?? '—'} />}
            <RowLine k="面交点" v={order.schedule.meetingPlace ?? '—'} />
            <RowLine k="面交时间" v={formatDateTime(order.schedule.meetingTime, true)} />
            {order.schedule.returnMeetingPlace && <RowLine k="归还面交点" v={order.schedule.returnMeetingPlace} />}
            {order.schedule.returnMeetingTime && <RowLine k="归还时间" v={formatDateTime(order.schedule.returnMeetingTime, true)} />}
            <RowLine
              k="双方"
              v={`${order.buyer.nickname}（买方/承租方）· ${order.owner.nickname}（物主/出租方）`}
            />
          </div>
        </Card>

        {/* ③ 动作区 */}
        {!terminal && (
          <Card size="small" style={{ borderRadius: 12 }}>
            <Space wrap size={10}>
              {actions.includes('accept') && (
                <Popconfirm title="确认接单？" description="接单后请按约定时间完成面交。" onConfirm={() => orderAct.mutate('accept')}>
                  <Button type="primary" loading={orderAct.isPending}>
                    接单
                  </Button>
                </Popconfirm>
              )}
              {actions.includes('reject') && (
                <Button
                  danger
                  loading={orderAct.isPending}
                  onClick={async () => {
                    const r = await reasonModal.open({ title: '拒单原因', danger: true });
                    if (r) {
                      setPendingRejectReason(r);
                      orderAct.mutate('reject');
                    }
                  }}
                >
                  拒单
                </Button>
              )}
              {actions.includes('withdraw') && (
                <Popconfirm title="确认撤单？" description="撤单后订单关闭，商品释放占用。" onConfirm={() => orderAct.mutate('withdraw')}>
                  <Button loading={orderAct.isPending}>撤单</Button>
                </Popconfirm>
              )}
              {actions.includes('proposeCancel') && (
                <Button danger onClick={() => openChange('CANCEL')}>
                  申请取消
                </Button>
              )}
              {actions.includes('proposeReschedule') && <Button onClick={() => openChange('RESCHEDULE')}>改约面交</Button>}
              {actions.includes('proposeReturnSchedule') && <Button onClick={() => openChange('RETURN_SCHEDULE')}>归还安排</Button>}
              {actions.includes('proposeAmountAdjust') && <Button onClick={() => openChange('AMOUNT_ADJUST')}>金额调整</Button>}
              {actions.includes('submitHandover') && handoverKind && (
                <Button type="primary" ghost onClick={() => navigate(`/orders/${order.id}/handover/${handoverKind}`)}>
                  填写{HANDOVER_KIND_META[handoverKind]?.label ?? '交接单'}
                </Button>
              )}
              <Button icon={<MessageOutlined />} onClick={() => contactMut.mutate()}>
                联系对方
              </Button>
              <Button icon={<WarningOutlined />} danger type="text" onClick={() => setDisputeOpen(true)}>
                发起纠纷
              </Button>
            </Space>
          </Card>
        )}

        {/* ④ 变更协商 */}
        {order.changes.length > 0 && (
          <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>变更协商</Typography.Text>}>
            <Space direction="vertical" size={10} style={{ width: '100%' }}>
              {[...order.changes].reverse().map((c) => {
                const iAmProposer = myId != null && c.proposedById === myId;
                return (
                  <div key={c.id} style={{ background: '#fafafa', borderRadius: 10, padding: 10 }}>
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                      <Space size={8}>
                        <StatusTag value={c.type} meta={CHANGE_TYPE_META} />
                        <StatusTag value={c.status} meta={CHANGE_STATUS_META} />
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                          {c.proposedBy} 发起 · {formatDateTime(c.createdAt)}
                        </Typography.Text>
                      </Space>
                      {c.status === 'PENDING' && !iAmProposer && (
                        <Space size={6}>
                          <Button size="small" type="primary" loading={changeMut.isPending} onClick={() => changeMut.mutate({ action: 'accept', change: c })}>
                            接受
                          </Button>
                          <Button
                            size="small"
                            danger
                            loading={changeMut.isPending}
                            onClick={async () => {
                              const r = await reasonModal.open({ title: '拒绝原因', danger: true });
                              if (r) changeMut.mutate({ action: 'reject', change: c, reason: r });
                            }}
                          >
                            拒绝
                          </Button>
                        </Space>
                      )}
                      {c.status === 'PENDING' && iAmProposer && (
                        <Button size="small" loading={changeMut.isPending} onClick={() => changeMut.mutate({ action: 'withdraw', change: c })}>
                          撤回
                        </Button>
                      )}
                    </div>
                    <div style={{ marginTop: 6 }}>
                      <Typography.Text style={{ fontSize: 13 }}>
                        <ProposalText c={c} placeName={placeName} />
                      </Typography.Text>
                    </div>
                    {c.responseNote && (
                      <div style={{ marginTop: 4 }}>
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                          处理说明：{c.responseNote}
                        </Typography.Text>
                      </div>
                    )}
                  </div>
                );
              })}
            </Space>
          </Card>
        )}

        {/* ⑤ 交接区 */}
        <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>交接单</Typography.Text>}>
          {(handoversQ.data ?? []).length === 0 ? (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {handoverKind ? '尚未提交交接单。' : '当前阶段暂无交接单。'}
            </Typography.Text>
          ) : (
            <Space direction="vertical" size={8} style={{ width: '100%' }}>
              {handoversQ.data!.map((h) => (
                <HandoverRow
                  key={`${h.kind}-${h.revision}`}
                  h={h}
                  submitterName={h.submittedBy === order.buyer.id ? order.buyer.nickname : order.owner.nickname}
                  onOpen={() => navigate(`/orders/${order.id}/handover/${h.kind}`)}
                />
              ))}
            </Space>
          )}
        </Card>

        {/* ⑥ 款项区（07） */}
        <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>款项</Typography.Text>}>
          <FundSection order={order} onChanged={refresh} />
        </Card>

        {/* ⑦ 评价区 */}
        {order.stage === 'COMPLETED' && (
          <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>评价</Typography.Text>}>
            {!reviewsQ.data || reviewsQ.data.items.length === 0 ? (
              myReview == null ? (
                <Space>
                  <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                    订单已完成，评价对方吧。
                  </Typography.Text>
                  <Button type="primary" size="small" onClick={() => setReviewOpen(true)}>
                    写评价
                  </Button>
                </Space>
              ) : (
                <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                  等待对方评价…
                </Typography.Text>
              )
            ) : (
              <Space direction="vertical" size={10} style={{ width: '100%' }}>
                {reviewsQ.data.items.map((r) => (
                  <div key={r.id} style={{ background: '#fafafa', borderRadius: 10, padding: 10 }}>
                    <Space size={8}>
                      <Rate disabled value={r.score} style={{ fontSize: 14 }} />
                      <Typography.Text strong style={{ fontSize: 13 }}>
                        {r.reviewerNickname}
                      </Typography.Text>
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        {formatDateTime(r.createdAt)}
                      </Typography.Text>
                    </Space>
                    {r.content && (
                      <div style={{ marginTop: 4 }}>
                        <Typography.Text style={{ fontSize: 13 }}>{r.content}</Typography.Text>
                      </div>
                    )}
                  </div>
                ))}
              </Space>
            )}
          </Card>
        )}

        {/* ⑧ 时间线 */}
        <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>时间线</Typography.Text>}>
          <Timeline
            items={[...order.timeline]
              .sort((a, b) => (a.at < b.at ? 1 : -1))
              .map((e) => ({
                color: e.type.includes('REJECT') || e.type.includes('DISPUTE') ? 'red' : e.type.includes('CONFIRM') || e.type.includes('ACCEPT') || e.type.includes('COMPLETED') ? 'green' : 'blue',
                children: (
                  <div>
                    <Typography.Text style={{ fontSize: 13 }}>{ORDER_EVENT_META[e.type] ?? e.type}</Typography.Text>
                    <div>
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        {formatDateTime(e.at)} · {e.actorId ? (myId == null ? '参与方' : e.actorId === myId ? '我' : '对方') : '系统'}
                      </Typography.Text>
                    </div>
                  </div>
                ),
              }))}
          />
        </Card>
      </Space>

      {reasonModal.node}

      {/* 变更表单 */}
      <Modal
        title={changeType ? CHANGE_TYPE_META[changeType]?.label : ''}
        open={changeType != null}
        onCancel={() => setChangeType(null)}
        onOk={() => changeMut.mutate({ action: 'propose' })}
        confirmLoading={changeMut.isPending}
        okText="提交提议"
      >
        <Space direction="vertical" size={10} style={{ width: '100%' }}>
          {changeType === 'CANCEL' && (
            <Input.TextArea value={cReason} onChange={(e) => setCReason(e.target.value)} placeholder="取消原因（必填）" rows={3} maxLength={255} />
          )}
          {changeType === 'RESCHEDULE' && (
            <>
              <Select placeholder="新面交点" value={cPlace} onChange={setCPlace} style={{ width: '100%' }} options={(placesQ.data ?? []).map((p) => ({ value: p.id, label: p.name }))} />
              <DatePicker showTime value={cTime} onChange={setCTime} placeholder="新面交时间" style={{ width: '100%' }} disabledDate={(d) => d.isBefore(dayjs().startOf('day'))} />
            </>
          )}
          {changeType === 'RETURN_SCHEDULE' && (
            <>
              <DatePicker value={cReturnDate} onChange={setCReturnDate} placeholder="归还日期" style={{ width: '100%' }} disabledDate={(d) => d.isBefore(dayjs().startOf('day'))} />
              <Select placeholder="归还面交点" value={cReturnPlace} onChange={setCReturnPlace} style={{ width: '100%' }} options={(placesQ.data ?? []).map((p) => ({ value: p.id, label: p.name }))} />
              <DatePicker showTime value={cReturnTime} onChange={setCReturnTime} placeholder="归还时间" style={{ width: '100%' }} />
              <Input.TextArea value={cNote} onChange={(e) => setCNote(e.target.value)} placeholder="备注（可选）" rows={2} maxLength={255} />
            </>
          )}
          {changeType === 'AMOUNT_ADJUST' && (
            <>
              <Select value={cFundType} onChange={setCFundType} style={{ width: '100%' }} options={[{ value: 'ADJUSTMENT', label: '调整' }, { value: 'DEPOSIT_RETURN', label: '退还押金' }]} />
              <InputNumber value={cAmount} onChange={setCAmount} min={0.01} precision={2} addonBefore="¥" placeholder="金额（元）" style={{ width: '100%' }} />
              {!iAmOwner && (
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  付款方：{order.buyer.nickname}（我） → 收款方：{order.owner.nickname}
                </Typography.Text>
              )}
              {iAmOwner && (
                <Select
                  value={cPayer}
                  onChange={setCPayer}
                  style={{ width: '100%' }}
                  options={[
                    { value: order.owner.id, label: `${order.owner.nickname}（我，物主）付款` },
                    { value: order.buyer.id, label: `${order.buyer.nickname}（对方）付款` },
                  ]}
                />
              )}
              <Select value={cSettlement} onChange={setCSettlement} style={{ width: '100%' }} options={Object.entries(SETTLEMENT_META).map(([k, v]) => ({ value: k, label: v.label }))} />
              {cSettlement === 'DEPOSIT_OFFSET' && (
                <Select
                  value={cAgainst}
                  onChange={setCAgainst}
                  style={{ width: '100%' }}
                  placeholder="选择抵扣的押金款项"
                  options={depositRow ? [{ value: depositRow.id, label: `押金 ${formatCentsYuan(depositRow.amountCents)}` }] : []}
                />
              )}
              <Input.TextArea value={cNote} onChange={(e) => setCNote(e.target.value)} placeholder="备注（可选）" rows={2} maxLength={255} />
            </>
          )}
        </Space>
      </Modal>

      {/* 发起纠纷 */}
      <Modal
        title="发起纠纷"
        open={disputeOpen}
        onCancel={() => setDisputeOpen(false)}
        onOk={() => {
          if (!dDesc.trim()) {
            message.warning('请填写纠纷描述');
            return;
          }
          disputeMut.mutate();
        }}
        confirmLoading={disputeMut.isPending}
        okText="提交"
      >
        <Space direction="vertical" size={10} style={{ width: '100%' }}>
          <Select value={dReason} onChange={setDReason} style={{ width: '100%' }} options={REASON_TYPE_OPTIONS} />
          <Input.TextArea value={dDesc} onChange={(e) => setDDesc(e.target.value)} placeholder="纠纷描述（必填）" rows={4} maxLength={500} />
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            提交后订单进入争议状态，由平台介入处理。
          </Typography.Text>
        </Space>
      </Modal>

      {/* 写评价 */}
      <Modal
        title="评价对方"
        open={reviewOpen}
        onCancel={() => setReviewOpen(false)}
        onOk={() => {
          if (!rScore) {
            message.warning('请选择评分');
            return;
          }
          reviewMut.mutate();
        }}
        confirmLoading={reviewMut.isPending}
        okText="提交"
      >
        <Space direction="vertical" size={10} style={{ width: '100%' }}>
          <Rate value={rScore} onChange={setRScore} />
          <Input.TextArea value={rContent} onChange={(e) => setRContent(e.target.value)} placeholder="评价内容（可选，≤200 字）" rows={3} maxLength={200} />
        </Space>
      </Modal>
    </div>
  );
}

function HandoverRow({ h, submitterName, onOpen }: { h: HandoverListItem; submitterName: string; onOpen: () => void }) {
  return (
    <div onClick={onOpen} style={{ background: '#fafafa', borderRadius: 10, padding: 10, cursor: 'pointer', display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
      <Space size={8}>
        <StatusTag value={h.kind} meta={HANDOVER_KIND_META} />
        <Typography.Text style={{ fontSize: 13 }}>
          第 {h.revision} 版
        </Typography.Text>
        <StatusTag value={h.status} meta={HANDOVER_STATUS_META} />
      </Space>
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        {submitterName} · {formatDateTime(h.createdAt)}
      </Typography.Text>
    </div>
  );
}

