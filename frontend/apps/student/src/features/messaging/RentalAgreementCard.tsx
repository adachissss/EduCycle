import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Alert, App, Button, Card, Descriptions, Modal, Space, Typography } from 'antd';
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
import type { RentalAgreementSummary } from '@educycle/api';

/**
 * 租赁约定卡片（05 §3.2）：商品会话内展示待确认/历史约定，
 * 按 allowedActions 渲染 确认(物主)/拒绝(物主)/撤回(租客) 动作与订单入口。
 * 确认前商品未锁定；确认后商品锁定并生成约定款项。
 */
export function RentalAgreementCard({
  agreement,
  onChanged,
}: {
  agreement: RentalAgreementSummary;
  /** 动作成功后回调（由页面统一刷新约定/订单/商品/通知）。 */
  onChanged: () => void;
}) {
  const navigate = useNavigate();
  const { message } = App.useApp();
  const qc = useQueryClient();
  const reasonModal = useReasonModal();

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
    if (code === 'ORDER_STATE_CONFLICT' || code === 'ORDER_RESPONSE_EXPIRED') {
      message.warning(e instanceof Error ? e.message : '约定状态已变化');
    } else {
      message.error(e instanceof Error ? e.message : fallback);
    }
    invalidateTrade();
  };

  const acceptMut = useMutation({
    mutationFn: () => acceptOrder(agreement.id),
    onSuccess: () => {
      message.success('已确认，商品已锁定');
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

  const onReject = () => {
    void reasonModal
      .open({
        title: '拒绝租赁约定',
        content: '拒绝后租约不成立，租客可修改条件重新提交。',
        okText: '确认拒绝',
        danger: true,
      })
      .then((reason) => {
        if (reason != null) rejectMut.mutate(reason);
      });
  };

  const onWithdraw = () => {
    Modal.confirm({
      title: '撤回租赁约定？',
      content: '撤回后商品不锁定，可修改条件重新发起。',
      okText: '撤回',
      okButtonProps: { danger: true },
      onOk: () => withdrawMut.mutateAsync(),
    });
  };

  return (
    <Card
      size="small"
      style={{ borderRadius: 12, marginBottom: 8, borderColor: pending ? '#91caff' : undefined }}
      styles={{ body: { padding: 12 } }}
    >
      <Space direction="vertical" size={10} style={{ width: '100%' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8, alignItems: 'center' }}>
          <Space size={8} wrap>
            <Typography.Text strong>租赁约定</Typography.Text>
            <StatusTag
              value={agreement.stage}
              meta={{
                ...ORDER_STAGE_META,
                [agreement.stage]: { label: orderStageLabel(agreement.stage, 'RENTAL'), color: orderStageColor(agreement.stage) },
              }}
            />
          </Space>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            提交于 {formatDateTime(agreement.createdAt)}
          </Typography.Text>
        </div>

        <Descriptions
          size="small"
          column={2}
          items={[
            { key: 'days', label: '租期', children: `${agreement.rentDays} 天` },
            { key: 'range', label: '起止', children: `${agreement.startDate} ~ ${agreement.returnDueDate}` },
            { key: 'rent', label: '约定租金', children: formatCentsYuan(agreement.baseRentCents) },
            { key: 'deposit', label: '押金', children: agreement.depositCents > 0 ? formatCentsYuan(agreement.depositCents) : '无押金' },
            {
              key: 'due',
              label: '面交时应付',
              children: (
                <Typography.Text strong style={{ color: '#d4380d' }}>
                  {formatCentsYuan(agreement.dueAtHandoverCents)}
                </Typography.Text>
              ),
              span: 2,
            },
            {
              key: 'place',
              label: '面交',
              children: `${agreement.meetingPlace ?? '—'}${agreement.meetingTime ? ` · ${formatDateTime(agreement.meetingTime)}` : ''}`,
              span: 2,
            },
          ]}
        />

        {agreement.agreementNote && (
          <div>
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              约定说明：
            </Typography.Text>
            <div style={{ whiteSpace: 'pre-wrap', fontSize: 13 }}>{agreement.agreementNote}</div>
          </div>
        )}

        {pending && (
          <Alert
            type="info"
            showIcon
            message="等待物主确认，商品尚未锁定"
            description={
              agreement.responseDeadlineAt
                ? `物主须在 ${formatDateTime(agreement.responseDeadlineAt)} 前处理，超时自动取消`
                : undefined
            }
          />
        )}

        <Space wrap>
          {pending && actions.includes('accept') && (
            <Button type="primary" size="small" loading={acceptMut.isPending} onClick={() => acceptMut.mutate()}>
              确认约定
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
      </Space>
      {reasonModal.node}
    </Card>
  );
}
