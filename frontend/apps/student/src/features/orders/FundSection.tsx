import { useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Button, Input, InputNumber, Modal, Select, Space, Typography, message } from 'antd';
import {
  addOrderFund,
  confirmFund,
  declareFund,
  disputeFund,
  errorCode,
  listOrderFunds,
  resolveFund,
  withdrawFund,
} from '@educycle/api';
import type { FundAddRequest, FundItem, OrderDetail } from '@educycle/api';
import { DUE_CONTEXT_META, FUND_TYPE_META, SETTLEMENT_META, formatCentsYuan } from '@educycle/shared';
import { useSession } from '../../store/session';

const SETTLE_OPTIONS = Object.entries(SETTLEMENT_META).map(([k, v]) => ({ value: k, label: v.label }));

type NoteAction = 'declare' | 'confirm' | 'dispute' | 'resolve' | 'withdraw';

const ACTION_TEXT: Record<NoteAction, { title: string; placeholder: string; required: boolean }> = {
  declare: { title: '声明已线下支付', placeholder: '补充说明（可选）', required: false },
  confirm: { title: '确认已线下收到', placeholder: '补充说明（可选）', required: false },
  dispute: { title: '提出异议', placeholder: '异议说明（必填）', required: true },
  resolve: { title: '协商解决', placeholder: '协商结果说明（必填）', required: true },
  withdraw: { title: '撤回声明', placeholder: '撤回原因（可选）', required: false },
};

/**
 * 订单款项区（07 §3.2，嵌入订单详情）：
 * 押金结算汇总条 + 逐笔款项（声明/确认/异议/解决/撤回 + 协商新增）。
 * 文案纪律：只出现“我已线下支付 / 我已线下收到 / 双方已确认”，不出现“平台到账”；
 * 押金与货款分开展示，不合并为收入合计。动作后重取款项与订单详情。
 */
export function FundSection({ order, onChanged }: { order: OrderDetail; onChanged: () => void }) {
  const myId = useSession((s) => s.user?.id);
  const [noteAction, setNoteAction] = useState<{ fund: FundItem; action: NoteAction } | null>(null);
  const [note, setNote] = useState('');
  const [addOpen, setAddOpen] = useState(false);

  const fundsQ = useQuery({
    queryKey: ['orders', 'funds', order.id],
    queryFn: () => listOrderFunds(order.id),
    retry: 0,
  });
  const funds: FundItem[] = fundsQ.data ?? [];
  const iAmOwner = myId != null && order.owner.id === myId;

  const nick = (id: string) =>
    order.buyer.id === id ? order.buyer.nickname : order.owner.id === id ? order.owner.nickname : '—';

  const mut = useMutation({
    mutationFn: async (a: { kind: 'act'; fund: FundItem; action: NoteAction; note: string } | { kind: 'add'; req: FundAddRequest }) => {
      if (a.kind === 'add') return addOrderFund(order.id, a.req);
      const { fund, action, note: n } = a;
      switch (action) {
        case 'declare':
          return declareFund(fund.id, n || undefined);
        case 'confirm':
          return confirmFund(fund.id, n || undefined);
        case 'dispute':
          return disputeFund(fund.id, n);
        case 'resolve':
          return resolveFund(fund.id, n);
        case 'withdraw':
          return withdrawFund(fund.id);
      }
    },
    onSuccess: () => {
      message.success('操作成功');
      setNoteAction(null);
      setNote('');
      setAddOpen(false);
      void fundsQ.refetch();
      onChanged();
    },
    onError: (err) => {
      const code = errorCode(err);
      const msg = err instanceof Error ? err.message : '操作失败，请重试';
      if (code === 'FUND_SETTLEMENT_IMBALANCED') message.error('押金承诺金额超过实收押金，请调整金额');
      else if (code === 'FUND_STATE_CONFLICT') {
        message.warning(msg);
        void fundsQ.refetch();
        onChanged();
        return;
      } else message.error(msg);
    },
  });

  const start = (fund: FundItem, action: NoteAction) => {
    setNote('');
    setNoteAction({ fund, action });
  };

  // 押金结算汇总（租赁且押金 > 0）
  const depositRow = funds.find((f) => f.fundType === 'DEPOSIT');
  const depositTotal = depositRow?.amountCents ?? 0;
  const confirmedCredit = (pred: (f: FundItem) => boolean) =>
    funds.filter((f) => f.payerDeclared && f.payeeConfirmed && pred(f)).reduce((s, f) => s + f.amountCents, 0);
  const returnedConfirmed = confirmedCredit((f) => f.fundType === 'DEPOSIT_RETURN');
  const offsetConfirmed = confirmedCredit((f) => f.fundType === 'ADJUSTMENT' && f.settlement === 'DEPOSIT_OFFSET');
  const depositPending = depositTotal - returnedConfirmed - offsetConfirmed;

  if (funds.length === 0 && depositTotal === 0) return null;

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
      {/* 押金结算汇总条 */}
      {order.orderType === 'RENTAL' && order.amounts.depositCents > 0 && (
        <div style={{ background: '#fffbe6', borderRadius: 10, padding: '8px 12px' }}>
          <Typography.Text style={{ fontSize: 13 }}>
            押金 {formatCentsYuan(depositTotal)}：已确认退还 {formatCentsYuan(returnedConfirmed)} + 已确认抵扣{' '}
            {formatCentsYuan(offsetConfirmed)}，待处理 {formatCentsYuan(Math.max(0, depositPending))}
          </Typography.Text>
          {depositPending > 0 && (
            <div>
              <Typography.Text type="warning" style={{ fontSize: 12 }}>
                押金未全部结清，订单无法完成（退还 + 抵扣 = 实收押金）
              </Typography.Text>
            </div>
          )}
        </div>
      )}
      {order.orderType === 'RENTAL' && order.amounts.depositCents === 0 && (
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          本单无押金
        </Typography.Text>
      )}

      {/* 款项行 */}
      {funds.map((f) => {
        const amPayer = myId != null && f.payerId === myId;
        const amPayee = myId != null && f.payeeId === myId;
        const bothDone = f.payerDeclared && f.payeeConfirmed;
        const against = f.againstFundId ? funds.find((x) => x.id === f.againstFundId) : null;
        return (
          <div key={f.id} style={{ background: '#fff', borderRadius: 12, padding: 12 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
              <Typography.Text strong style={{ fontSize: 14 }}>
                {FUND_TYPE_META[f.fundType]?.label ?? f.fundType} {formatCentsYuan(f.amountCents)}
              </Typography.Text>
              {f.disputed ? (
                <Typography.Text type="danger" style={{ fontSize: 12 }}>
                  存在异议
                </Typography.Text>
              ) : bothDone ? (
                <Typography.Text type="success" style={{ fontSize: 12 }}>
                  双方已确认
                </Typography.Text>
              ) : (
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  {f.payerDeclared ? '已声明支付，等待对方确认' : '待线下支付'}
                </Typography.Text>
              )}
            </div>
            <div style={{ marginTop: 4 }}>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                {nick(f.payerId)} → {nick(f.payeeId)} · {SETTLEMENT_META[f.settlement]?.label ?? f.settlement} ·{' '}
                {DUE_CONTEXT_META[f.dueContext] ?? f.dueContext}
                {against ? ` · 抵扣：${FUND_TYPE_META[against.fundType]?.label ?? '押金'} ${formatCentsYuan(against.amountCents)}` : ''}
              </Typography.Text>
            </div>
            {f.note && (
              <div style={{ marginTop: 4 }}>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  备注：{f.note}
                </Typography.Text>
              </div>
            )}
            {f.disputed && f.note && (
              <div style={{ marginTop: 4 }}>
                <Typography.Text type="danger" style={{ fontSize: 12 }}>
                  异议：{f.note}
                </Typography.Text>
              </div>
            )}
            {/* 操作（按身份 + 行状态） */}
            <div style={{ marginTop: 8, display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              {f.disputed ? (
                <Button size="small" type="primary" loading={mut.isPending} onClick={() => start(f, 'resolve')}>
                  协商解决
                </Button>
              ) : (
                <>
                  {amPayer && !f.payerDeclared && (
                    <Button size="small" type="primary" loading={mut.isPending} onClick={() => start(f, 'declare')}>
                      我已线下支付
                    </Button>
                  )}
                  {amPayee && !f.payeeConfirmed && (
                    <Button size="small" type="primary" loading={mut.isPending} onClick={() => start(f, 'confirm')}>
                      我已线下收到
                    </Button>
                  )}
                  {amPayer && f.payerDeclared && !f.payeeConfirmed && (
                    <Button size="small" loading={mut.isPending} onClick={() => start(f, 'withdraw')}>
                      撤回声明
                    </Button>
                  )}
                  {(amPayer || amPayee) && (
                    <Button size="small" danger loading={mut.isPending} onClick={() => start(f, 'dispute')}>
                      提出异议
                    </Button>
                  )}
                </>
              )}
            </div>
          </div>
        );
      })}

      {/* 协商新增款项入口 */}
      {(iAmOwner || (myId != null && myId !== order.owner.id)) &&
        !['COMPLETED', 'CANCELLED', 'ABNORMAL_CLOSED'].includes(order.stage) && (
          <Button size="small" onClick={() => setAddOpen(true)}>
            协商新增款项
          </Button>
        )}

      <NoteModal
        open={noteAction != null}
        action={noteAction?.action ?? 'declare'}
        note={note}
        onNoteChange={setNote}
        pending={mut.isPending}
        onCancel={() => setNoteAction(null)}
        onOk={() => {
          if (!noteAction) return;
          const spec = ACTION_TEXT[noteAction.action];
          if (spec.required && !note.trim()) {
            message.warning('请填写说明');
            return;
          }
          mut.mutate({ kind: 'act', fund: noteAction.fund, action: noteAction.action, note: note.trim() });
        }}
      />
      <AddFundModal
        open={addOpen}
        onClose={() => setAddOpen(false)}
        iAmOwner={iAmOwner}
        myId={myId ?? ''}
        order={order}
        funds={funds}
        pending={mut.isPending}
        onSubmit={(req) => mut.mutate({ kind: 'add', req })}
      />
    </div>
  );
}

function NoteModal({
  open,
  action,
  note,
  onNoteChange,
  onOk,
  onCancel,
  pending,
}: {
  open: boolean;
  action: NoteAction;
  note: string;
  onNoteChange: (v: string) => void;
  onOk: () => void;
  onCancel: () => void;
  pending: boolean;
}) {
  const spec = ACTION_TEXT[action];
  return (
    <Modal title={spec.title} open={open} onOk={onOk} onCancel={onCancel} confirmLoading={pending} okText="提交">
      <Input.TextArea
        value={note}
        onChange={(e) => onNoteChange(e.target.value)}
        placeholder={spec.placeholder}
        rows={3}
        maxLength={255}
        style={{ marginTop: 8 }}
      />
    </Modal>
  );
}

function AddFundModal({
  open,
  onClose,
  iAmOwner,
  myId,
  order,
  funds,
  pending,
  onSubmit,
}: {
  open: boolean;
  onClose: () => void;
  iAmOwner: boolean;
  myId: string;
  order: OrderDetail;
  funds: FundItem[];
  pending: boolean;
  onSubmit: (req: FundAddRequest) => void;
}) {
  const [type, setType] = useState<string>('DEPOSIT_RETURN');
  const [amount, setAmount] = useState<number | null>(null);
  const [settlement, setSettlement] = useState('CASH');
  const [note, setNote] = useState('');
  const [against, setAgainst] = useState<string | undefined>(undefined);

  const isReturn = type === 'DEPOSIT_RETURN';
  const offset = settlement === 'DEPOSIT_OFFSET';
  const depositRow = funds.find((f) => f.fundType === 'DEPOSIT');
  // 物主：退押金（付=物主→收=承租方）/ 调整；付款方（承租方/买方）：仅调整（付=本人→收=物主）
  const payerId = isReturn ? order.owner.id : myId;
  const payeeId = isReturn ? order.buyer.id : order.owner.id;
  const options = iAmOwner
    ? [
        { value: 'DEPOSIT_RETURN', label: '退还押金' },
        { value: 'ADJUSTMENT', label: '调整' },
      ]
    : [{ value: 'ADJUSTMENT', label: '调整' }];

  return (
    <Modal
      title="协商新增款项"
      open={open}
      onOk={() => {
        if (amount == null || amount <= 0) {
          message.warning('请填写金额');
          return;
        }
        if (offset && !against) {
          message.warning('请选择抵扣的押金款项');
          return;
        }
        onSubmit({
          fundType: type as FundAddRequest['fundType'],
          amountCents: Math.round(amount * 100),
          payerId,
          payeeId,
          settlement,
          note: note || undefined,
          againstFundId: offset ? against : undefined,
        });
      }}
      confirmLoading={pending}
      okText="提交"
      onCancel={onClose}
    >
      <Space direction="vertical" size={10} style={{ width: '100%', marginTop: 8 }}>
        <Select value={type} onChange={setType} style={{ width: '100%' }} options={options} />
        <InputNumber
          value={amount}
          onChange={setAmount}
          min={0.01}
          precision={2}
          addonBefore="¥"
          placeholder="金额（元）"
          style={{ width: '100%' }}
        />
        <Select value={settlement} onChange={setSettlement} style={{ width: '100%' }} options={SETTLE_OPTIONS} />
        {offset && (
          <Select
            value={against}
            onChange={setAgainst}
            style={{ width: '100%' }}
            placeholder="选择抵扣的押金款项"
            options={depositRow ? [{ value: depositRow.id, label: `押金 ${formatCentsYuan(depositRow.amountCents)}` }] : []}
          />
        )}
        <Input.TextArea value={note} onChange={(e) => setNote(e.target.value)} placeholder="备注（可选）" rows={2} maxLength={255} />
      </Space>
    </Modal>
  );
}
