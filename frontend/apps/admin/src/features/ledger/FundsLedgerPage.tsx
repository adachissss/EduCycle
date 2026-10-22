import { useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import dayjs, { Dayjs } from 'dayjs';
import { Alert, App, Button, Card, Checkbox, DatePicker, Input, Select, Space, Table, Tag, Typography } from 'antd';
import { downloadBlob, exportLedgerCsv, listFundLedger } from '@educycle/api';
import type { FundLedgerItem, FundType, SettlementMethod } from '@educycle/api';
import { DUE_CONTEXT_META, ErrorState, FUND_TYPE_META, LoadingBlock, PageHeader, SETTLEMENT_META, formatCentsYuan, formatDateTime } from '@educycle/shared';

const { RangePicker } = DatePicker;
const PAGE_SIZE = 20;

const FUND_TYPE_OPTIONS: Array<{ value: FundType | 'all'; label: string }> = [
  { value: 'all', label: '全部' },
  { value: 'SALE_PAYMENT', label: '货款' },
  { value: 'RENT', label: '租金' },
  { value: 'DEPOSIT', label: '押金' },
  { value: 'DEPOSIT_RETURN', label: '退押金' },
  { value: 'SERVICE_FEE', label: '服务费' },
  { value: 'ADJUSTMENT', label: '调整' },
];

const SETTLEMENT_OPTIONS: Array<{ value: SettlementMethod | 'all'; label: string }> = [
  { value: 'all', label: '全部' },
  { value: 'CASH', label: '现金' },
  { value: 'QR_DIRECT', label: '扫码直付' },
  { value: 'OFFLINE', label: '其他线下' },
  { value: 'DEPOSIT_OFFSET', label: '押金抵扣' },
];

/**
 * 款项台账（11 §3.1）：区间必填（默认近 7 天）+ 类型/订单号/结算/已确认筛选；
 * 逐行展示不做合计行；导出 type=FUNDS 携带当前筛选。
 */
export function FundsLedgerPage() {
  const { message } = App.useApp();
  const [range, setRange] = useState<[Dayjs, Dayjs]>([dayjs().subtract(6, 'day'), dayjs()]);
  const [fundType, setFundType] = useState<FundType | 'all'>('all');
  const [orderNo, setOrderNo] = useState('');
  const [settlement, setSettlement] = useState<SettlementMethod | 'all'>('all');
  const [confirmed, setConfirmed] = useState(false);
  const [page, setPage] = useState(0);

  const from = range[0].format('YYYY-MM-DD');
  const to = range[1].format('YYYY-MM-DD');

  const q = useQuery({
    queryKey: ['admin', 'ledger', 'funds', { from, to, fundType, orderNo, settlement, confirmed, page }],
    queryFn: () =>
      listFundLedger({
        from,
        to,
        fundType: fundType === 'all' ? undefined : fundType,
        orderNo: orderNo.trim() || undefined,
        settlement: settlement === 'all' ? undefined : settlement,
        confirmed: confirmed || undefined,
        page,
        size: PAGE_SIZE,
      }),
  });

  const exportMut = useMutation({
    mutationFn: () =>
      exportLedgerCsv('FUNDS', from, to, {
        fundType: fundType === 'all' ? undefined : fundType,
        orderNo: orderNo.trim() || undefined,
        settlement: settlement === 'all' ? undefined : settlement,
        confirmed: confirmed || undefined,
      }),
    onSuccess: ({ blob, filename }) => {
      downloadBlob(blob, filename);
      message.success('款项台账 CSV 已导出');
    },
    onError: (err) => {
      const msg = err instanceof Error ? err.message : '导出失败';
      const trace = (err as { traceId?: string | null })?.traceId;
      message.error(trace ? `${msg}（${trace}）` : msg);
    },
  });

  const columns = [
    {
      title: '订单号',
      dataIndex: 'orderNo',
      key: 'orderNo',
      width: 150,
      render: (v: string) => (
        <Typography.Text copyable={{ text: v }} style={{ fontSize: 12 }}>
          {v}
        </Typography.Text>
      ),
    },
    {
      title: '款项类型',
      dataIndex: 'type',
      key: 'type',
      width: 100,
      render: (v: FundType) => {
        const meta = FUND_TYPE_META[v];
        return <Tag color={meta?.color ?? 'default'}>{meta?.label ?? v}</Tag>;
      },
    },
    {
      title: '金额',
      dataIndex: 'amountCents',
      key: 'amount',
      width: 100,
      render: (v: number) => <b>{formatCentsYuan(v)}</b>,
    },
    { title: '付款人', dataIndex: 'payerNickname', key: 'payer', width: 100 },
    { title: '收款人', dataIndex: 'payeeNickname', key: 'payee', width: 100 },
    {
      title: '结算方式',
      dataIndex: 'settlement',
      key: 'settlement',
      width: 100,
      render: (v: SettlementMethod) => {
        const meta = SETTLEMENT_META[v];
        return <Tag color={meta?.color ?? 'default'}>{meta?.label ?? v}</Tag>;
      },
    },
    {
      title: '收取时点',
      dataIndex: 'dueContext',
      key: 'dueContext',
      width: 110,
      render: (v: string) => DUE_CONTEXT_META[v] ?? v,
    },
    {
      title: '声明时间',
      dataIndex: 'payerDeclaredAt',
      key: 'declared',
      width: 140,
      render: (v: string | null) => (v ? <span style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(v)}</span> : '—'),
    },
    {
      title: '确认时间',
      dataIndex: 'payeeConfirmedAt',
      key: 'confirmedAt',
      width: 140,
      render: (v: string | null) => (v ? <span style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(v)}</span> : '—'),
    },
    {
      title: '备注',
      dataIndex: 'note',
      key: 'note',
      render: (v: string | null) =>
        v ? (
          <Typography.Text ellipsis style={{ maxWidth: 160, display: 'block' }} title={v}>
            {v}
          </Typography.Text>
        ) : (
          '—'
        ),
    },
  ];

  return (
    <div>
      <PageHeader title="款项台账" />

      <Alert
        type="info"
        showIcon
        style={{ marginBottom: 12 }}
        message="线下款项为交易双方当面结清的核对记录；押金与货款、租金分开列示，不计入平台收入。"
      />

      <Card size="small" style={{ marginBottom: 12 }}>
        <Space wrap align="center">
          <RangePicker
            value={range}
            allowClear={false}
            onChange={(v) => {
              if (v && v[0] && v[1]) {
                setRange([v[0], v[1]]);
                setPage(0);
              }
            }}
          />
          <Select
            value={fundType}
            onChange={(v) => {
              setFundType(v);
              setPage(0);
            }}
            options={FUND_TYPE_OPTIONS}
            style={{ width: 110 }}
          />
          <Input
            placeholder="订单号"
            value={orderNo}
            onChange={(e) => {
              setOrderNo(e.target.value);
              setPage(0);
            }}
            allowClear
            style={{ width: 150 }}
          />
          <Select
            value={settlement}
            onChange={(v) => {
              setSettlement(v);
              setPage(0);
            }}
            options={SETTLEMENT_OPTIONS}
            style={{ width: 120 }}
          />
          <Checkbox
            checked={confirmed}
            onChange={(e) => {
              setConfirmed(e.target.checked);
              setPage(0);
            }}
          >
            仅双方已确认
          </Checkbox>
          <Button type="primary" loading={exportMut.isPending} onClick={() => exportMut.mutate()}>
            导出 CSV
          </Button>
        </Space>
      </Card>

      {q.isLoading ? (
        <LoadingBlock tip="款项台账加载中" />
      ) : q.isError ? (
        <ErrorState message="加载失败" onRetry={() => void q.refetch()} />
      ) : (
        <Table
          rowKey={(r: FundLedgerItem) => r.fundId}
          size="small"
          columns={columns}
          dataSource={q.data?.items ?? []}
          pagination={{
            current: page + 1,
            pageSize: PAGE_SIZE,
            total: q.data?.total ?? 0,
            showSizeChanger: false,
            onChange: (p) => setPage(p - 1),
          }}
          scroll={{ x: 1250 }}
        />
      )}
    </div>
  );
}
