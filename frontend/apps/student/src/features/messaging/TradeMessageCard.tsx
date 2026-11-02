import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Alert, App, Button, Modal, Space, Tag, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import {
  ORDER_STAGE_META,
  StatusTag,
  formatCentsYuan,
  formatDateTime,
  orderStageLabel,
  orderStageColor,
  useReasonModal,
} from '@educycle/shared';
import { acceptOrder, errorCode, rejectOrder, withdrawOrder } from '@educycle/api';
import type { TradeCardView } from '@educycle/api';
import { useSession } from '../../store/session';

/**
 * 聊天交易卡片（05 §3.2）：渲染 TRADE 消息的 trade 富化视图。
 * 卡片内容随订单最新状态刷新（后端按 trade_event_id 富化）；
 * 协商阶段渲染 确认/拒绝/撤回 动作；已锁定指向订单页（交接/取消申请）。
 */
export function TradeMessageCard({
  card,
  fallbackText,
  onEdit,
  onChanged,
}: {
  card: TradeCardView;
  /** trade 视图缺失时的回退文本（消息原文）。 */
  fallbackText: string | null;
  /** 修改约定（仅协商中可用；打开约定抽屉预填当前修订）。 */
  onEdit?: () => void;
  /** 动作成功后回调（页面刷新消息/约定/订单/商品/通知）。 */
  onChanged: () => void;
}) {
  const navigate = useNavigate();
  const { message } = App.useApp();
  const qc = useQueryClient();
  const reasonModal = useReasonModal();
  const meId = useSession((s) => s.user?.id);

  const invalidateTrade = () => {
    qc.invalidateQueries({ queryKey: ['conversations'] });
    qc.invalidateQueries({ queryKey: ['orders'] });
    qc.invalidateQueries({ queryKey: ['my-items'] });
    qc.invalidateQueries({ queryKey: ['items'] });
    qc.invalidateQueries({ queryKey: ['notifications'] });
    onChanged();
  };

  const onActionError = (e: unknown, fallback: string) => {
    const code = errorCode(e);
    if (code === 'ORDER_STATE_CONFLICT' || code === 'ORDER_RESPONSE_EXPIRED' || code === 'QUOTE_CHANGED') {
      message.warning(e instanceof Error ? e.message : '约定状态已变化，请刷新后重试');
    } else {
      message.error(e instanceof Error ? e.message : fallback);
    }
    invalidateTrade();
  };

  const acceptMut = useMutation({
    mutationFn: () => acceptOrder(card.orderId, card.agreement?.revision ?? 0),
    onSuccess: () => {
      message.success('已确认当前修订');
      invalidateTrade();
    },
    onError: (e) => onActionError(e, '确认失败，请重试'),
  });

  const rejectMut = useMutation({
    mutationFn: (reason: string) => rejectOrder(card.orderId, reason),
    onSuccess: () => {
      message.success('已拒绝该约定');
      invalidateTrade();
    },
    onError: (e) => onActionError(e, '拒绝失败，请重试'),
  });

  const withdrawMut = useMutation({
    mutationFn: () => withdrawOrder(card.orderId),
    onSuccess: () => {
      message.success('已撤回约定，可修改后重新发起');
      invalidateTrade();
    },
    onError: (e) => onActionError(e, '撤回失败，请重试'),
  });

  const sale = card.orderType === 'SALE';
  const a = card.agreement;
  const pending = card.stage === 'PENDING_RESPONSE';
  const actions = card.allowedActions ?? [];
  /** 该订单最新事件卡（可操作）；历史卡为冻结记录，不显示实时确认状态。 */
  const live = card.live;

  const onReject = () => {
    void reasonModal
      .open({
        title: sale ? '拒绝出售约定' : '拒绝租赁约定',
        content: '拒绝后约定不成立，对方可修改条件重新发起。',
        okText: '确认拒绝',
        danger: true,
      })
      .then((reason) => {
        if (reason != null) rejectMut.mutate(reason);
      });
  };

  const onWithdraw = () => {
    Modal.confirm({
      title: '撤回交易约定？',
      content: '撤回后商品不锁定，可修改条件重新发起。',
      okText: '撤回',
      okButtonProps: { danger: true },
      onOk: () => withdrawMut.mutateAsync(),
    });
  };

  const amountText = a
    ? sale
      ? `最终价 ${formatCentsYuan(Number(a.finalPriceCents ?? 0))}`
      : `${a.rentDays ?? '—'} 天 · 总租金 ${formatCentsYuan(Number(a.baseRentCents ?? 0))} · 押金 ${
          Number(a.depositCents ?? 0) > 0 ? formatCentsYuan(Number(a.depositCents)) : '无'
        }`
    : null;

  return (
    <div
      style={{
        background: '#fff',
        border: '1px solid #e6e9ef',
        borderLeft: '3px solid #1677ff',
        borderRadius: 10,
        padding: '10px 12px',
        maxWidth: 400,
        minWidth: 280,
      }}
    >
      <Space direction="vertical" size={8} style={{ width: '100%' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8, alignItems: 'center' }}>
          <Space size={6} wrap>
            <Typography.Text strong style={{ fontSize: 13 }}>
              交易约定
            </Typography.Text>
            <StatusTag
              value={card.stage}
              meta={{
                ...ORDER_STAGE_META,
                [card.stage]: {
                  label: orderStageLabel(card.stage, sale ? 'SALE' : 'RENTAL'),
                  color: orderStageColor(card.stage),
                },
              }}
            />
            <Tag color={card.initiatorId === meId ? 'blue' : 'purple'} style={{ marginInlineEnd: 0 }}>
              {card.initiatorId === meId ? '你发起' : '对方发起'}
            </Tag>
          </Space>
          <Button
            size="small"
            type="link"
            style={{ padding: 0, fontSize: 12 }}
            onClick={() => navigate(`/orders/${card.orderId}`)}
          >
            查看订单
          </Button>
        </div>

        <Typography.Text style={{ fontSize: 13 }}>{card.summary || fallbackText}</Typography.Text>

        {a && (
          <Space direction="vertical" size={2} style={{ width: '100%' }}>
            {amountText && <Typography.Text type="secondary" style={{ fontSize: 12 }}>{amountText}</Typography.Text>}
            {a.meetingTime && (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                面交：{a.meetingPlace ?? '—'} · {formatDateTime(a.meetingTime)}
              </Typography.Text>
            )}
            {!sale && a.returnMeetingTime && (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                归还：{a.returnMeetingPlace ?? '—'} · {formatDateTime(a.returnMeetingTime)}
              </Typography.Text>
            )}
          </Space>
        )}

        {card.handover && (
          <Space size={6} wrap>
            <Tag style={{ marginInlineEnd: 0 }}>
              {card.handover.kind === 'SALE' ? '出售交接' : card.handover.kind === 'RENT_OUT' ? '出租交接' : '归还交接'}
            </Tag>
            <Tag
              color={card.handover.status === 'CONFIRMED' ? 'green' : 'gold'}
              style={{ marginInlineEnd: 0 }}
            >
              {card.handover.status === 'CONFIRMED' ? '已确认' : '待对方确认'}
            </Tag>
          </Space>
        )}

        {live && pending && a && (
          <Space size={4} wrap>
            <Tag color={a.ownerConfirmedAt ? 'green' : 'default'} style={{ marginInlineEnd: 0 }}>
              卖家{a.ownerConfirmedAt ? '已确认' : '待确认'}
            </Tag>
            <Tag color={a.buyerConfirmedAt ? 'green' : 'default'} style={{ marginInlineEnd: 0 }}>
              买家{a.buyerConfirmedAt ? '已确认' : '待确认'}
            </Tag>
          </Space>
        )}

        {live && pending && (
          <Alert
            type="info"
            showIcon
            message={
              a?.responseDeadlineAt
                ? `超时 ${formatDateTime(a.responseDeadlineAt)} 自动取消`
                : '等待双方确认，商品尚未锁定'
            }
          />
        )}

        {actions.length > 0 && (
          <Space wrap>
            {pending && actions.includes('confirm') && (
              <Button type="primary" size="small" loading={acceptMut.isPending} onClick={() => acceptMut.mutate()}>
                确认约定
              </Button>
            )}
            {pending && actions.includes('edit') && (
              <Button size="small" onClick={onEdit}>
                修改
              </Button>
            )}
            {pending && actions.includes('reject') && (
              <Button size="small" danger loading={rejectMut.isPending} onClick={onReject}>
                拒绝
              </Button>
            )}
            {pending && actions.includes('withdraw') && (
              <Button size="small" danger loading={withdrawMut.isPending} onClick={onWithdraw}>
                撤回
              </Button>
            )}
            {actions.includes('submitHandover') && (
              <Button
                size="small"
                type="primary"
                ghost
                onClick={() =>
                  navigate(
                    `/orders/${card.orderId}/handover/${
                      card.stage === 'AWAITING_HANDOVER'
                        ? card.orderType === 'RENTAL'
                          ? 'RENT_OUT'
                          : 'SALE'
                        : 'RETURN'
                    }`,
                  )
                }
              >
                提交交接
              </Button>
            )}
            {actions.includes('proposeCancel') && (
              <Button
                size="small"
                danger
                ghost
                onClick={() =>
                  Modal.confirm({
                    title: '申请取消订单？',
                    content: '取消需对方同意；商品占用将释放。',
                    okText: '申请取消',
                    okButtonProps: { danger: true },
                    onOk: () => navigate(`/orders/${card.orderId}`),
                  })
                }
              >
                申请取消
              </Button>
            )}
          </Space>
        )}
      </Space>
      {reasonModal.node}
    </div>
  );
}
