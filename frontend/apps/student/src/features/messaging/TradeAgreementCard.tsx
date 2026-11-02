import { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Alert, App, Button, Card, Descriptions, Modal, Space, Tag, Typography } from 'antd';
import { DownOutlined, RightOutlined } from '@ant-design/icons';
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
import type { TradeAgreementSummary } from '@educycle/api';
import { useSession } from '../../store/session';

/**
 * 交易约定卡片（05 §3.2）：商品会话内展示当前待确认/最新约定，
 * 按 allowedActions 渲染 确认/修改/拒绝/撤回 动作与订单入口。
 * 双方确认同一修订后锁定并占用商品；确认后仅可提交交接或申请取消。
 */
export function TradeAgreementCard({
  agreement,
  onEdit,
  onChanged,
}: {
  agreement: TradeAgreementSummary;
  /** 修改约定（打开约定抽屉，预填当前修订）。 */
  onEdit?: () => void;
  /** 动作成功后回调（由页面统一刷新约定/订单/商品/通知）。 */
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

  /** 状态冲突/超时 → 轻提示；其他错误 → 原文。 */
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
    mutationFn: () => acceptOrder(agreement.id, agreement.agreementRevision),
    onSuccess: () => {
      message.success('已确认当前修订');
      invalidateTrade();
    },
    onError: (e) => onActionError(e, '确认失败，请重试'),
  });

  const rejectMut = useMutation({
    mutationFn: (reason: string) => rejectOrder(agreement.id, reason),
    onSuccess: () => {
      message.success('已拒绝该约定');
      invalidateTrade();
    },
    onError: (e) => onActionError(e, '拒绝失败，请重试'),
  });

  const withdrawMut = useMutation({
    mutationFn: () => withdrawOrder(agreement.id),
    onSuccess: () => {
      message.success('已撤回约定，可修改后重新发起');
      invalidateTrade();
    },
    onError: (e) => onActionError(e, '撤回失败，请重试'),
  });

  const pending = agreement.stage === 'PENDING_RESPONSE';
  const actions = agreement.allowedActions ?? [];
  const sale = agreement.orderType === 'SALE';
  const t = agreement.terms;
  const typeLabel = sale ? '出售约定' : '租赁约定';

  const onReject = () => {
    void reasonModal
      .open({
        title: `拒绝${typeLabel}`,
        content: `拒绝后约定不成立，对方可修改条件重新发起。`,
        okText: '确认拒绝',
        danger: true,
      })
      .then((reason) => {
        if (reason != null) rejectMut.mutate(reason);
      });
  };

  const onWithdraw = () => {
    Modal.confirm({
      title: `撤回${typeLabel}？`,
      content: '撤回后商品不锁定，可修改条件重新发起。',
      okText: '撤回',
      okButtonProps: { danger: true },
      onOk: () => withdrawMut.mutateAsync(),
    });
  };

  const termsItems = [
    ...(sale
      ? [{
          key: 'price',
          label: '最终价',
          children: (
            <Space size={4}>
              {t.listPriceCents && t.listPriceCents !== t.finalPriceCents && (
                <Typography.Text type="secondary" style={{ fontSize: 12, textDecoration: 'line-through' }}>
                  {formatCentsYuan(Number(t.listPriceCents))}
                </Typography.Text>
              )}
              <span>{formatCentsYuan(Number(t.finalPriceCents ?? 0))}</span>
            </Space>
          ),
        }]
      : [
          { key: 'days', label: '租期', children: `${t.rentDays ?? '—'} 天` },
          { key: 'range', label: '起止', children: `${t.startDate ?? '—'} ~ ${t.returnDueDate ?? '—'}` },
          { key: 'rent', label: '总租金', children: formatCentsYuan(Number(t.baseRentCents ?? 0)) },
          {
            key: 'deposit',
            label: '押金',
            children: Number(t.depositCents ?? 0) > 0 ? formatCentsYuan(Number(t.depositCents)) : '无押金',
          },
        ]),
    {
      key: 'place',
      label: '面交',
      children: `${t.meetingPlace ?? '—'}${t.meetingTime ? ` · ${formatDateTime(t.meetingTime)}` : ''}`,
      span: 2,
    },
    ...(sale
      ? []
      : [{
          key: 'return',
          label: '归还',
          children: `${t.returnMeetingPlace ?? '—'}${t.returnMeetingTime ? ` · ${formatDateTime(t.returnMeetingTime)}` : ''}`,
          span: 2,
        }]),
    {
      key: 'due',
      label: sale ? '面交时支付' : '面交时支付（租金+押金）',
      children: (
        <Typography.Text strong style={{ color: '#d4380d' }}>
          {formatCentsYuan(Number(t.dueAtHandoverCents ?? 0))}
        </Typography.Text>
      ),
      span: 2,
    },
  ];

  /** 默认折叠：完整条件见会话内卡片；头部行点击展开。 */
  const [collapsed, setCollapsed] = useState(true);
  const canConfirm = pending && actions.includes('confirm');

  const progressTags = pending && (
    <Space size={4} wrap>
      <Tag color={agreement.ownerConfirmed ? 'green' : 'default'} style={{ marginInlineEnd: 0 }}>
        卖家{agreement.ownerConfirmed ? '已确认' : '待确认'}
      </Tag>
      <Tag color={agreement.buyerConfirmed ? 'green' : 'default'} style={{ marginInlineEnd: 0 }}>
        买家{agreement.buyerConfirmed ? '已确认' : '待确认'}
      </Tag>
    </Space>
  );

  return (
    <Card
      size="small"
      style={{ borderRadius: 12, marginBottom: 8, borderColor: pending ? '#91caff' : undefined }}
      styles={{ body: { padding: 12 } }}
    >
      <Space direction="vertical" size={10} style={{ width: '100%' }}>
        <div
          onClick={() => setCollapsed((c) => !c)}
          style={{ display: 'flex', justifyContent: 'space-between', gap: 8, alignItems: 'center', flexWrap: 'wrap', cursor: 'pointer', userSelect: 'none' }}
        >
          <Space size={8} wrap style={{ minWidth: 0, flex: '1 1 auto' }}>
            <Typography.Text strong>{typeLabel}</Typography.Text>
            <StatusTag
              value={agreement.stage}
              meta={{
                ...ORDER_STAGE_META,
                [agreement.stage]: {
                  label: orderStageLabel(agreement.stage, agreement.orderType),
                  color: orderStageColor(agreement.stage),
                },
              }}
            />
            <Tag color={agreement.locked ? 'green' : 'default'} style={{ marginInlineEnd: 0 }}>
              第 {agreement.agreementRevision} 版{agreement.locked ? ' · 已锁定' : ''}
            </Tag>
            <Tag color={agreement.initiatorId === meId ? 'blue' : 'purple'} style={{ marginInlineEnd: 0 }}>
              {agreement.initiatorId === meId ? '你发起' : '对方发起'}
            </Tag>
          </Space>
          <Space size={4} style={{ flexShrink: 0 }}>
            <Typography.Text type="secondary" style={{ fontSize: 12, whiteSpace: 'nowrap' }}>
              发起于 {formatDateTime(agreement.createdAt)}
            </Typography.Text>
            {collapsed ? (
              <RightOutlined style={{ fontSize: 10, color: '#bfbfbf' }} />
            ) : (
              <DownOutlined style={{ fontSize: 10, color: '#bfbfbf' }} />
            )}
          </Space>
        </div>

        {agreement.itemTitle && (
          <Typography.Text type="secondary" ellipsis style={{ fontSize: 12, display: 'block' }}>
            商品：{agreement.itemTitle}
          </Typography.Text>
        )}

        {collapsed ? (
          <Space size={6} wrap>
            {progressTags}
            {canConfirm && (
              <Button
                type="primary"
                size="small"
                loading={acceptMut.isPending}
                onClick={(e) => {
                  e.stopPropagation();
                  acceptMut.mutate();
                }}
              >
                确认约定
              </Button>
            )}
            <Button size="small" type="link" style={{ padding: 0 }} onClick={() => navigate(`/orders/${agreement.id}`)}>
              查看订单 →
            </Button>
          </Space>
        ) : (
          <>
            <Descriptions size="small" column={2} items={termsItems} />

            {t.agreementNote && (
              <div>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  约定说明：
                </Typography.Text>
                <div style={{ whiteSpace: 'pre-wrap', fontSize: 13 }}>{t.agreementNote}</div>
              </div>
            )}

            {progressTags}
            {pending && (
              <Alert
                type="info"
                showIcon
                message="等待双方确认同一修订，商品尚未锁定"
                description={
                  t.responseDeadlineAt ? `超时时间 ${formatDateTime(t.responseDeadlineAt)}，届时自动取消` : undefined
                }
              />
            )}
            {!pending && !agreement.locked && (
              <Alert type="info" showIcon message="约定已结束" />
            )}

            <Space wrap>
              {pending && actions.includes('confirm') && (
                <Button type="primary" size="small" loading={acceptMut.isPending} onClick={() => acceptMut.mutate()}>
                  确认约定
                </Button>
              )}
              {pending && actions.includes('edit') && (
                <Button size="small" onClick={onEdit}>
                  修改约定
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
              <Button size="small" type="link" style={{ padding: 0 }} onClick={() => navigate(`/orders/${agreement.id}`)}>
                查看订单 →
              </Button>
            </Space>
          </>
        )}
      </Space>
      {reasonModal.node}
    </Card>
  );
}
