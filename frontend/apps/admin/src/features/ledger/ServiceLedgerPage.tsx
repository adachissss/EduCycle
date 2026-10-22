import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import dayjs, { Dayjs } from 'dayjs';
import { Alert, App, Button, Card, DatePicker, Form, Input, InputNumber, Modal, Select, Space, Table, Tag, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import { createServiceExpense, downloadBlob, exportLedgerCsv, listServiceLedger } from '@educycle/api';
import type { LedgerDirection, ServiceLedgerItem } from '@educycle/api';
import { FileImage, FileUpload, LEDGER_DIRECTION_META, LoadingBlock, ErrorState, PageHeader, formatCentsYuan, formatDateTime, yuanToCents } from '@educycle/shared';
import { UserSearchSelect } from '../common/UserSearchSelect';

const { RangePicker } = DatePicker;
const PAGE_SIZE = 20;

const DIRECTION_OPTIONS: Array<{ value: LedgerDirection | 'all'; label: string }> = [
  { value: 'all', label: '全部' },
  { value: 'INCOME', label: '收入' },
  { value: 'EXPENSE', label: '支出' },
];

/**
 * 服务收支台账（11 §3.2）：区间必填（默认近 7 天）+ 方向筛选；
 * 收入行由服务费确认自动生成（只读）；录入成本 Modal（EXPENSE，凭证或说明至少其一）；
 * 导出 type=SERVICE 携带筛选。
 */
export function ServiceLedgerPage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { message } = App.useApp();

  const [range, setRange] = useState<[Dayjs, Dayjs]>([dayjs().subtract(6, 'day'), dayjs()]);
  const [direction, setDirection] = useState<LedgerDirection | 'all'>('all');
  const [page, setPage] = useState(0);
  const [expenseOpen, setExpenseOpen] = useState(false);
  const [form] = Form.useForm();
  const [evidenceFileId, setEvidenceFileId] = useState<string | undefined>(undefined);

  const from = range[0].format('YYYY-MM-DD');
  const to = range[1].format('YYYY-MM-DD');

  const q = useQuery({
    queryKey: ['admin', 'ledger', 'service', { from, to, direction, page }],
    queryFn: () =>
      listServiceLedger({
        from,
        to,
        direction: direction === 'all' ? undefined : direction,
        page,
        size: PAGE_SIZE,
      }),
  });

  const exportMut = useMutation({
    mutationFn: () => exportLedgerCsv('SERVICE', from, to, { direction: direction === 'all' ? undefined : direction }),
    onSuccess: ({ blob, filename }) => {
      downloadBlob(blob, filename);
      message.success('服务台账 CSV 已导出');
    },
    onError: (err) => {
      const msg = err instanceof Error ? err.message : '导出失败';
      const trace = (err as { traceId?: string | null })?.traceId;
      message.error(trace ? `${msg}（${trace}）` : msg);
    },
  });

  const submitMut = useMutation({
    mutationFn: async () => {
      const v = await form.validateFields();
      const amountYuan = v.amountYuan as number;
      return createServiceExpense({
        itemName: v.itemName.trim(),
        amountCents: yuanToCents(amountYuan),
        orderId: v.orderId?.trim() || undefined,
        providerId: v.providerId,
        payeeId: v.payeeId,
        evidenceFileId,
        note: v.note?.trim() || undefined,
      });
    },
    onSuccess: () => {
      message.success('成本已录入，已记审计');
      setExpenseOpen(false);
      form.resetFields();
      setEvidenceFileId(undefined);
      void queryClient.invalidateQueries({ queryKey: ['admin', 'ledger', 'service'] });
      void q.refetch();
    },
    onError: (err) => message.error(err instanceof Error ? err.message : '录入失败，请重试'),
  });

  const openExpense = () => {
    setEvidenceFileId(undefined);
    setExpenseOpen(true);
  };

  const columns = [
    {
      title: '日期',
      dataIndex: 'createdAt',
      key: 'date',
      width: 130,
      render: (v: string) => <span style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(v).slice(0, 10)}</span>,
    },
    { title: '服务项目', dataIndex: 'itemName', key: 'itemName', width: 140 },
    {
      title: '方向',
      dataIndex: 'direction',
      key: 'direction',
      width: 70,
      render: (v: LedgerDirection) => {
        const meta = LEDGER_DIRECTION_META[v];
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
    {
      title: '关联订单号',
      dataIndex: 'orderNo',
      key: 'orderNo',
      width: 150,
      render: (v: string | null) =>
        v ? (
          <Typography.Link style={{ fontSize: 12 }} onClick={() => navigate('/admin/orders')}>
            {v}
          </Typography.Link>
        ) : (
          '—'
        ),
    },
    { title: '提供者', dataIndex: 'providerNickname', key: 'provider', width: 100 },
    { title: '收款人', dataIndex: 'payeeNickname', key: 'payee', width: 100 },
    {
      title: '确认人',
      dataIndex: 'confirmedByNickname',
      key: 'confirmedBy',
      width: 100,
      render: (v: string | null) => v ?? '—',
    },
    {
      title: '凭证',
      dataIndex: 'evidenceFileId',
      key: 'evidence',
      width: 80,
      render: (v: string | null) => (v ? <FileImage fileId={v} width={36} height={36} /> : '—'),
    },
    {
      title: '备注',
      dataIndex: 'note',
      key: 'note',
      render: (r: ServiceLedgerItem) =>
        r.note ? (
          <Typography.Text ellipsis style={{ maxWidth: 160, display: 'block' }} title={r.note}>
            {r.note}
          </Typography.Text>
        ) : (
          r.direction === 'INCOME' ? (
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              服务费确认自动生成
            </Typography.Text>
          ) : (
            '—'
          )
        ),
    },
  ];

  return (
    <div>
      <PageHeader
        title="服务台账"
        extra={
          <Button type="primary" onClick={openExpense}>
            录入成本
          </Button>
        }
      />

      <Alert
        type="info"
        showIcon
        style={{ marginBottom: 12 }}
        message="平台收入仅来自服务费确认入账；成本手工录入后才可计算服务收支净额（运营统计页展示）。"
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
            value={direction}
            onChange={(v) => {
              setDirection(v);
              setPage(0);
            }}
            options={DIRECTION_OPTIONS}
            style={{ width: 100 }}
          />
          <Button type="primary" loading={exportMut.isPending} onClick={() => exportMut.mutate()}>
            导出 CSV
          </Button>
        </Space>
      </Card>

      {q.isLoading ? (
        <LoadingBlock tip="服务台账加载中" />
      ) : q.isError ? (
        <ErrorState message="加载失败" onRetry={() => void q.refetch()} />
      ) : (
        <Table
          rowKey="id"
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
          scroll={{ x: 1150 }}
        />
      )}

      {/* 录入成本 Modal（仅 EXPENSE） */}
      <Modal
        title="录入成本"
        open={expenseOpen}
        onCancel={() => setExpenseOpen(false)}
        onOk={() => submitMut.mutate()}
        confirmLoading={submitMut.isPending}
        okText="提交"
        cancelText="取消"
        destroyOnClose
        width={560}
      >
        <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
          <Form.Item
            name="itemName"
            label="服务项目"
            rules={[{ required: true, min: 1, max: 64, message: '1–64 字符（如"清洁耗材"）' }]}
          >
            <Input placeholder="如：清洁耗材 / 物料打印" maxLength={64} />
          </Form.Item>
          <Form.Item
            name="amountYuan"
            label="金额（元）"
            rules={[
              { required: true, message: '请输入金额' },
              () => ({
                validator(_, v) {
                  if (v == null) return Promise.resolve();
                  const cents = yuanToCents(v);
                  if (!(cents > 0)) return Promise.reject(new Error('金额须大于 0'));
                  return Promise.resolve();
                },
              }),
            ]}
          >
            <InputNumber min={0.01} step={0.01} precision={2} style={{ width: '100%' }} prefix="¥" />
          </Form.Item>
          <Form.Item name="orderId" label="关联订单号（可选）">
            <Input placeholder="如：ORD20260701-001" maxLength={32} />
          </Form.Item>
          <Form.Item name="providerId" label="提供方" rules={[{ required: true, message: '请选择提供方' }]}>
            <UserSearchSelect placeholder="搜索提供方" onChange={(v) => form.setFieldValue('providerId', v)} value={form.getFieldValue('providerId')} />
          </Form.Item>
          <Form.Item name="payeeId" label="收款方" rules={[{ required: true, message: '请选择收款方' }]}>
            <UserSearchSelect placeholder="搜索收款方" onChange={(v) => form.setFieldValue('payeeId', v)} value={form.getFieldValue('payeeId')} />
          </Form.Item>
          <Form.Item label="凭证（可选但推荐）">
            <FileUpload
              purpose="service_voucher"
              value={evidenceFileId ? [evidenceFileId] : []}
              onChange={(ids) => setEvidenceFileId(ids[0])}
              maxCount={1}
              maxMB={5}
              tip="上传凭证图片"
            />
          </Form.Item>
          <Form.Item
            name="note"
            label="说明"
            rules={[
              () => ({
                validator(_, v) {
                  if (evidenceFileId || (v ?? '').trim()) return Promise.resolve();
                  return Promise.reject(new Error('凭证与说明至少提供其一'));
                },
              }),
            ]}
          >
            <Input.TextArea rows={2} maxLength={255} placeholder="用途说明（与凭证至少其一）" />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
