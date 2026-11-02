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
import { ArrowLeftOutlined, CheckCircleOutlined, FormOutlined, MessageOutlined, WarningOutlined } from '@ant-design/icons';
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
  PlaceInput,
  StatusTag,
  formatCentsYuan,
  formatDateTime,
  orderStageLabel,
  placeInputPayload,
  orderStageColor,
  useReasonModal,
} from '@educycle/shared';
import { useSession } from '../../store/session';
import { NewCaseModal } from '../governance/NewCaseModal';
import type { NewCasePreset } from '../governance/NewCaseModal';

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



/** 阶段步骤条（按订单类型）；终态由 Alert 展示。租赁首步为约定确认（商品会话内发起）。 */
function StageSteps({ order }: { order: OrderDetail }) {
  const items =
    order.orderType === 'RENTAL'
      ? ['约定确认', '待交接', '租出中', '待归还', '待结算', '完成']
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

/** 订单“下一步”行动条：按阶段、交接单与本人身份给出唯一主操作（前后端同一份 allowedActions/手交数据）。 */
interface NextStep {
  text: string;
  hint?: string;
  action?: 'confirmAgreement' | 'submitHandover' | 'confirmHandover';
  button?: string;
  handoverKind?: string;
}

function nextStepOf(
  order: OrderDetail,
  handovers: HandoverListItem[],
  myId: string | undefined,
): NextStep | null {
  const actions = order.allowedActions ?? [];
  const latestOf = (kind: string) =>
    handovers.filter((h) => h.kind === kind).sort((a, b) => b.revision - a.revision)[0];
  const iAmOwner = order.owner.id === myId;
  const pendingChange = order.changes?.find((c) => c.status === 'PENDING');
  if (pendingChange) {
    const mine = pendingChange.proposedById === myId;
    return {
      text: mine ? '变更待对方确认' : '对方发起变更，请处理',
      hint: '请在下方“变更协商”中确认、拒绝或撤回。',
    };
  }

  switch (order.stage) {
    case 'PENDING_RESPONSE': {
      const meConfirmed = iAmOwner ? order.agreement.ownerConfirmed : order.agreement.buyerConfirmed;
      if (actions.includes('confirm')) {
        return {
          text: '下一步：确认对方发起的交易约定',
          hint: '双方确认同一修订后商品锁定；修改约定会清空双方确认。',
          action: 'confirmAgreement',
          button: '确认约定',
        };
      }
      return {
        text: meConfirmed ? '已确认当前修订，等待对方确认' : '等待对方确认交易约定',
        hint: '对方确认同一修订后锁定商品；你仍可修改或撤回。',
      };
    }
    case 'AWAITING_HANDOVER': {
      const kind = order.orderType === 'RENTAL' ? 'RENT_OUT' : 'SALE';
      const latest = latestOf(kind);
      if (!latest) {
        return actions.includes('submitHandover')
          ? {
              text: '下一步：完成面交后提交交接单',
              hint: '拍照留痕并填写检查项；对方确认后进入下一阶段。',
              action: 'submitHandover',
              button: '提交交接单',
              handoverKind: kind,
            }
          : { text: '等待对方提交交接单', hint: '对方提交后你确认，交接即完成。' };
      }
      if (latest.status === 'SUBMITTED') {
        return latest.submittedBy !== myId
          ? {
              text: '对方已提交交接单，等待你确认',
              hint: '核对检查项与附件后确认；确认后交接内容冻结。',
              action: 'confirmHandover',
              button: '确认交接单',
              handoverKind: kind,
            }
          : { text: '已提交交接单，等待对方确认' };
      }
      return { text: '交接已确认，等待阶段推进' };
    }
    case 'RENTING': {
      const latest = latestOf('RETURN');
      if (!latest) {
        return actions.includes('submitHandover')
          ? {
              text: '下一步：归还时提交归还交接单',
              hint: '归还交接双方确认后订单完成，商品按物品状态恢复。',
              action: 'submitHandover',
              button: '提交归还交接单',
              handoverKind: 'RETURN',
            }
          : { text: '等待物主发起归还交接' };
      }
      if (latest.status === 'SUBMITTED' && latest.submittedBy !== myId) {
        return {
          text: '对方已提交归还交接单，等待你确认',
          action: 'confirmHandover',
          button: '确认交接单',
          handoverKind: 'RETURN',
        };
      }
      return { text: '已提交归还交接单，等待对方确认' };
    }
    case 'AWAITING_RETURN': {
      const latest = latestOf('RETURN');
      if (latest?.status === 'SUBMITTED' && latest.submittedBy !== myId) {
        return {
          text: '对方已提交归还交接单，等待你确认',
          action: 'confirmHandover',
          button: '确认交接单',
          handoverKind: 'RETURN',
        };
      }
      return { text: '等待双方确认归还交接单' };
    }
    default:
      return null;
  }
}

/** 变更提议内容摘要。 */
function ProposalText({ c, placeName }: { c: OrderChangeInline; placeName: (id: string) => string }) {
  const p = c.proposal ?? {};
  /** 地点展示：自定义文本优先，其次按平台面交点 id 查名称。 */
  const place = (idKey: string, textKey: string) => {
    const text = p[textKey];
    return typeof text === 'string' && text.trim() ? text : placeName(String(p[idKey] ?? ''));
  };
  switch (c.type) {
    case 'CANCEL':
      return <span>原因：{String(p.reason ?? '—')}</span>;
    case 'RESCHEDULE':
      return (
        <span>
          新面交点：{place('meetingPlaceId', 'meetingPlaceText')} · 新时间：{formatDateTime(p.meetingTime as string)}
        </span>
      );
    case 'RETURN_SCHEDULE': {
      const adj = Number(p.rentAdjustmentCents ?? 0);
      const dir = p.direction === 'EARLY' ? '提前归还' : '延期归还';
      return (
        <span>
          {dir} · 归还日期：{String(p.returnDate ?? '—')} · {place('returnMeetingPlaceId', 'returnMeetingPlaceText')} ·{' '}
          {formatDateTime(p.returnMeetingTime as string)}
          {adj !== 0 && ` · 租金${adj > 0 ? '补收' : '退还'} ${formatCentsYuan(Math.abs(adj))}（线下）`}
          {p.note ? ` · 备注：${String(p.note)}` : ''}
        </span>
      );
    }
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
  /** 平台面交点候选（下拉建议，可自由输入覆盖）。 */
  const placeOptions = () =>
    (placesQ.data ?? []).filter((p) => p.active).map((p) => ({ id: p.id, name: p.name, area: p.area }));

  const order = orderQ.data;
  const iAmOwner = order && myId != null && order.owner.id === myId;

  const refresh = () => {
    void orderQ.refetch();
    void handoversQ.refetch();
    qc.invalidateQueries({ queryKey: ['orders', 'reviews', id] });
    qc.invalidateQueries({ queryKey: ['orders', 'list'] });
  };

  const reasonModal = useReasonModal();

  // —— 订单动作（accept=对当前修订号的确认） ——
  const orderAct = useMutation({
    mutationFn: (a: { action: 'accept' | 'reject' | 'withdraw'; reason?: string }) => {
      if (a.action === 'accept') return acceptOrder(id!, order?.agreement?.revision ?? 0);
      if (a.action === 'reject') return rejectOrder(id!, a.reason ?? '');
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
  // —— 变更（已锁定约定仅支持取消申请） ——
  const [changeType, setChangeType] = useState<'CANCEL' | 'RETURN_SCHEDULE' | null>(null);
  const [cReason, setCReason] = useState('');
  const [returnAt, setReturnAt] = useState<dayjs.Dayjs | null>(null);
  const [returnPlace, setReturnPlace] = useState('');
  const [rentAdjustmentYuan, setRentAdjustmentYuan] = useState<number | null>(0);
  const [returnNote, setReturnNote] = useState('');

  const changeMut = useMutation({
    mutationFn: (a: {
      action: 'propose' | 'accept' | 'reject' | 'withdraw';
      change?: OrderChangeInline;
      reason?: string;
      changeType?: 'CANCEL' | 'RETURN_SCHEDULE';
      proposal?: Record<string, unknown>;
    }) => {
      if (a.action === 'accept' && a.change) return acceptChange(a.change.id);
      if (a.action === 'reject' && a.change) return rejectChange(a.change.id, a.reason ?? '');
      if (a.action === 'withdraw' && a.change) return withdrawChange(a.change.id);
      return proposeChange({
        orderId: id!,
        changeType: a.changeType ?? 'CANCEL',
        proposal: a.proposal ?? { reason: cReason },
      });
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
  // 一笔交易一个会话：优先进入来源会话（商品/求租沟通）；仅历史订单无来源会话时才建 ORDER 会话
  const goContact = () => {
    const target = order?.sourceConversationId ?? order?.orderConversationId;
    if (target) {
      navigate(`/conversations/${target}`);
      return;
    }
    contactMut.mutate();
  };
  const contactMut = useMutation({
    mutationFn: () => createConversation({ kind: 'ORDER', orderId: id! }),
    onSuccess: (conv) => navigate(`/conversations/${conv.id}`),
    onError: (err) => message.error(err instanceof Error ? err.message : '创建会话失败'),
  });

  // —— 发起纠纷（08 NewCaseModal 公共弹窗） ——
  const [casePreset, setCasePreset] = useState<NewCasePreset | null>(null);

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
  /** 待双方确认约定（未锁定商品、未产生交接）。 */
  const isPendingAgreement = order.stage === 'PENDING_RESPONSE';
  const placeName = (pid: string) => placesQ.data?.find((p) => p.id === pid)?.name ?? '—';
  const handoverKind =
    order.stage === 'AWAITING_HANDOVER'
      ? order.orderType === 'RENTAL'
        ? 'RENT_OUT'
        : 'SALE'
      : order.stage === 'RENTING' || order.stage === 'AWAITING_RETURN'
        ? 'RETURN'
        : null;

  const myReview = reviewsQ.data?.items.find((r) => r.reviewerNickname === myNick);
  const nextStep = nextStepOf(order, handoversQ.data ?? [], myId);
  const openChange = (t: 'CANCEL' | 'RETURN_SCHEDULE') => {
    setChangeType(t);
    if (t === 'RETURN_SCHEDULE' && order) {
      const base = order.schedule.returnMeetingTime ? dayjs(order.schedule.returnMeetingTime) : dayjs();
      setReturnAt(base.isAfter(dayjs()) ? base.add(1, 'day') : dayjs().add(1, 'day').hour(10).minute(0));
      setReturnPlace(order.schedule.returnMeetingPlace ?? '');
      setRentAdjustmentYuan(0);
      setReturnNote('');
    }
    setCReason('');
  };

  const submitChange = () => {
    if (changeType === 'RETURN_SCHEDULE') {
      if (!returnAt || !returnPlace.trim()) {
        message.warning('请选择新的归还时间和归还地点');
        return;
      }
      const place = placeInputPayload(returnPlace, placeOptions());
      changeMut.mutate({
        action: 'propose',
        changeType: 'RETURN_SCHEDULE',
        proposal: {
          returnDate: returnAt.format('YYYY-MM-DD'),
          returnMeetingTime: returnAt.toISOString(),
          ...(place.meetingPlaceId ? { returnMeetingPlaceId: place.meetingPlaceId } : {}),
          ...(place.meetingPlaceText ? { returnMeetingPlaceText: place.meetingPlaceText } : {}),
          rentAdjustmentCents: Math.round((rentAdjustmentYuan ?? 0) * 100),
          ...(returnNote.trim() ? { note: returnNote.trim() } : {}),
        },
      });
      return;
    }
    changeMut.mutate({ action: 'propose', changeType: 'CANCEL', proposal: { reason: cReason } });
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
            <StatusTag
              value={order.stage}
              meta={{
                ...ORDER_STAGE_META,
                [order.stage]: { label: orderStageLabel(order.stage, order.orderType), color: orderStageColor(order.stage) },
              }}
            />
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

        {/* ①.5 下一步行动条：首屏可见最重要的一件事 */}
        {nextStep && !terminal && (
          <Card
            size="small"
            style={{ borderRadius: 12, borderColor: '#91caff', background: '#f0f8ff' }}
            styles={{ body: { padding: 14 } }}
          >
            <div style={{ display: 'flex', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
              <div style={{ flex: 1, minWidth: 200 }}>
                <Typography.Text strong style={{ fontSize: 14 }}>
                  {nextStep.text}
                </Typography.Text>
                {nextStep.hint && (
                  <div style={{ fontSize: 12, color: '#6b7280', marginTop: 2 }}>{nextStep.hint}</div>
                )}
              </div>
              {nextStep.action === 'confirmAgreement' && (
                <Popconfirm
                  title="确认当前修订的约定？"
                  description="双方确认同一修订后商品锁定，请按约定时间完成面交。"
                  onConfirm={() => orderAct.mutate({ action: 'accept' })}
                >
                  <Button type="primary" size="large" icon={<CheckCircleOutlined />} loading={orderAct.isPending}>
                    确认约定
                  </Button>
                </Popconfirm>
              )}
              {nextStep.action === 'submitHandover' && nextStep.handoverKind && (
                <Button
                  type="primary"
                  size="large"
                  icon={<CheckCircleOutlined />}
                  onClick={() => navigate(`/orders/${order.id}/handover/${nextStep.handoverKind}`)}
                >
                  {nextStep.button}
                </Button>
              )}
              {nextStep.action === 'confirmHandover' && nextStep.handoverKind && (
                <Button
                  type="primary"
                  size="large"
                  icon={<CheckCircleOutlined />}
                  onClick={() => navigate(`/orders/${order.id}/handover/${nextStep.handoverKind}?focus=confirm`)}
                >
                  确认交接单
                </Button>
              )}
            </div>
          </Card>
        )}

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
              {order.sourceDemand && (
                <div>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    来源求租：
                  </Typography.Text>
                  <Typography.Link
                    style={{ fontSize: 12 }}
                    onClick={() => navigate(`/demands/${order.sourceDemand!.id}`)}
                  >
                    {order.sourceDemand.title}
                  </Typography.Link>
                </div>
              )}
            </div>
          </div>
          <Divider style={{ margin: '10px 0' }} />
          <div style={{ display: 'flex', flexDirection: 'column', gap: 4, fontSize: 13 }}>
            {order.orderType === 'RENTAL' ? (
              <>
                <RowLine k={`约定总租金（${order.amounts.rentDays ?? '—'} 天）`} v={formatCentsYuan(order.amounts.baseRentCents ?? 0)} />
                <RowLine k="押金" v={(order.amounts.depositCents ?? 0) > 0 ? formatCentsYuan(order.amounts.depositCents) : '无押金'} />
              </>
            ) : (
              <RowLine k="最终价" v={formatCentsYuan(order.amounts.unitPriceCents ?? 0)} />
            )}
            <RowLine
              k={order.orderType === 'RENTAL' ? '面交时支付（租金+押金）' : '面交时支付'}
              v={formatCentsYuan(order.amounts.totalCents ?? 0)}
              strong
            />
            {order.agreement && (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                约定第 {order.agreement.revision} 版 · {order.agreement.locked ? '双方已确认' : '待双方确认'} · 线下处理
              </Typography.Text>
            )}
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
            <RowLine
              k="约定发起"
              v={`${order.initiatorId === myId ? '我' : '对方'}（${order.initiatedBy === 'OWNER' ? '物主' : '买方'}）发起`}
            />
          </div>
        </Card>

        {/* ③ 动作区 */}
        {!terminal && (
          <Card size="small" style={{ borderRadius: 12 }}>
            {isPendingAgreement && (
              <Alert
                type="info"
                showIcon
                style={{ marginBottom: 10 }}
                message="等待双方确认同一修订，商品尚未锁定"
                description={
                  order.responseDeadlineAt
                    ? `超时时间 ${formatDateTime(order.responseDeadlineAt)}，届时自动取消；修改约定会清空双方确认。`
                    : '修改约定会清空双方确认。'
                }
              />
            )}
            <div style={{ display: 'flex', gap: 10, alignItems: 'center', flexWrap: 'wrap' }}>
              {/* 主操作：实心 primary + large + 图标 */}
              <Space wrap size={10}>
                {actions.includes('confirm') && (
                  <Popconfirm
                    title="确认当前修订的约定？"
                    description="双方确认同一修订后商品锁定，请按约定时间完成面交。"
                    onConfirm={() => orderAct.mutate({ action: 'accept' })}
                  >
                    <Button type="primary" size="large" icon={<CheckCircleOutlined />} loading={orderAct.isPending}>
                      确认约定
                    </Button>
                  </Popconfirm>
                )}
                {actions.includes('submitHandover') && handoverKind && (
                  <Button
                    type="primary"
                    size="large"
                    icon={<FormOutlined />}
                    onClick={() => navigate(`/orders/${order.id}/handover/${handoverKind}`)}
                  >
                    填写{HANDOVER_KIND_META[handoverKind]?.label ?? '交接单'}
                  </Button>
                )}
                {actions.includes('withdraw') && (
                  <Popconfirm
                    title="撤回该约定？"
                    description="撤回后商品不锁定，可修改条件重新发起。"
                    onConfirm={() => orderAct.mutate({ action: 'withdraw' })}
                  >
                    <Button loading={orderAct.isPending}>撤回约定</Button>
                  </Popconfirm>
                )}
                <Button icon={<MessageOutlined />} onClick={goContact}>
                  联系对方
                </Button>
                {order.sourceConversationId && (
                  <Button
                    type="text"
                    onClick={() => navigate(`/conversations/${order.sourceConversationId}`)}
                  >
                    查看协商记录
                  </Button>
                )}
              </Space>
              <div style={{ flex: 1 }} />
              {/* 破坏性操作：text + 靠右 */}
              <Space wrap size={6}>
                {actions.includes('reject') && (
                  <Button
                    type="text"
                    danger
                    loading={orderAct.isPending}
                    onClick={async () => {
                      const r = await reasonModal.open({
                        title: '拒绝该约定',
                        danger: true,
                        content: '拒绝后约定不成立，对方可修改条件重新发起。',
                      });
                      if (r) orderAct.mutate({ action: 'reject', reason: r });
                    }}
                  >
                    拒绝约定
                  </Button>
                )}
                {actions.includes('requestReturnChange') && (
                  <Button type="text" onClick={() => openChange('RETURN_SCHEDULE')}>
                    调整归还时间
                  </Button>
                )}
                {actions.includes('proposeCancel') && (
                  <Button type="text" danger onClick={() => openChange('CANCEL')}>
                    申请取消
                  </Button>
                )}
                <Button
                  icon={<WarningOutlined />}
                  danger
                  type="text"
                  onClick={() =>
                    setCasePreset({ kind: 'DISPUTE', targetType: 'ORDER', targetId: order.id, summary: order.orderNo })
                  }
                >
                  发起纠纷
                </Button>
              </Space>
            </div>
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

        {/* ⑥ 线下结算摘要：款项在面交/归还时线下处理，随交接单记录 */}
        <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>线下结算</Typography.Text>}>
          {isPendingAgreement ? (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              双方确认并锁定后，款项在面交时线下处理，随交接单记录。
            </Typography.Text>
          ) : (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              金额与押金在面交/归还时线下处理，平台不经手；处理结果记录于交接单。
            </Typography.Text>
          )}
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

      {/* 变更表单：取消 / 提前或延期归还 */}
      <Modal
        title={changeType ? CHANGE_TYPE_META[changeType]?.label : ''}
        open={changeType != null}
        onCancel={() => setChangeType(null)}
        onOk={submitChange}
        confirmLoading={changeMut.isPending}
        okText="提交申请"
        okButtonProps={{
          disabled:
            changeType === 'RETURN_SCHEDULE' && (!returnAt || !returnPlace.trim()),
        }}
      >
        <Space direction="vertical" size={10} style={{ width: '100%' }}>
          {changeType === 'CANCEL' && (
            <>
              <Input.TextArea value={cReason} onChange={(e) => setCReason(e.target.value)} placeholder="取消原因（必填）" rows={3} maxLength={255} />
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                取消需对方同意；已确认的交接/归还不受影响，商品占用将在取消后释放。
              </Typography.Text>
            </>
          )}
          {changeType === 'RETURN_SCHEDULE' && (
            <>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                当前归还时间：{formatDateTime(order?.schedule.returnMeetingTime, true)}
                {order?.schedule.returnMeetingPlace ? ` · ${order.schedule.returnMeetingPlace}` : ''}
              </Typography.Text>
              <div>
                <Typography.Text strong>新的归还时间</Typography.Text>
                <DatePicker
                  showTime
                  style={{ width: '100%', marginTop: 4 }}
                  value={returnAt}
                  onChange={setReturnAt}
                  disabledDate={(d) => d.isBefore(dayjs().startOf('day'))}
                  placeholder="选择新的归还日期和时间"
                />
              </div>
              <PlaceInput
                value={returnPlace}
                onChange={setReturnPlace}
                options={placeOptions()}
                loading={placesQ.isLoading}
                placeholder="归还地点（输入或选择）"
              />
              <div>
                <Typography.Text strong>租金调整（元）</Typography.Text>
                <InputNumber
                  style={{ width: '100%', marginTop: 4 }}
                  step={1}
                  precision={2}
                  value={rentAdjustmentYuan}
                  onChange={setRentAdjustmentYuan}
                  placeholder="正数=补收，负数=退还，0=不调整"
                />
              </div>
              <Input.TextArea
                value={returnNote}
                onChange={(e) => setReturnNote(e.target.value)}
                placeholder="说明（选填，≤200 字）"
                rows={2}
                maxLength={200}
              />
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                提前归还可填负数或 0；延期归还可填正数或 0。租金调整由双方线下处理，平台不代收。
              </Typography.Text>
            </>
          )}
        </Space>
      </Modal>

      {/* 发起纠纷（08 公共弹窗） */}
      <NewCaseModal
        open={!!casePreset}
        preset={casePreset}
        onClose={() => setCasePreset(null)}
        onCreated={() => {
          refresh();
        }}
      />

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

