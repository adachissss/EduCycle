import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Checkbox, DatePicker, Select, Space, Table, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import dayjs from 'dayjs';
import { listAdminOrders, listAdminUsers } from '@educycle/api';
import type { AdminOrderListItem, AdminUserListUser, OrderStage } from '@educycle/api';
import {
  ErrorState,
  LoadingBlock,
  ORDER_STAGE_META,
  ORDER_TYPE_META,
  PageHeader,
  StatusTag,
  formatCentsYuan,
  formatDateTime,
} from '@educycle/shared';

const PAGE_SIZE = 20;

/** 用户远程搜索选择（买方/物主过滤，id 提交给订单接口）。 */
function UserSearchSelect({
  value,
  onChange,
  placeholder,
}: {
  value: string | undefined;
  onChange: (v: string | undefined) => void;
  placeholder: string;
}) {
  const [options, setOptions] = useState<AdminUserListUser[]>([]);
  const [searching, setSearching] = useState(false);
  return (
    <Select
      showSearch
      allowClear
      placeholder={placeholder}
      style={{ width: 160 }}
      value={value}
      onChange={(v) => onChange(v)}
      options={options.map((u) => ({ value: u.id, label: `${u.nickname}（${u.username}）` }))}
      onSearch={async (kw) => {
        if (!kw.trim()) {
          setOptions([]);
          return;
        }
        setSearching(true);
        try {
          const res = await listAdminUsers({ keyword: kw, page: 0, size: 10 });
          setOptions(res.items);
        } catch {
          setOptions([]);
        } finally {
          setSearching(false);
        }
      }}
      filterOption={false}
      notFoundContent={searching ? '搜索中…' : '输入昵称/用户名搜索'}
    />
  );
}

/**
 * 管理端订单监控（06 §3.4）：
 * 筛选（阶段/类型/争议/买方/物主/创建时间区间）+ 服务端分页表格 + 详情入口。
 */
export function AdminOrdersPage() {
  const navigate = useNavigate();
  const [stage, setStage] = useState<OrderStage | undefined>(undefined);
  const [orderType, setOrderType] = useState<string | undefined>(undefined);
  const [dispute, setDispute] = useState(false);
  const [buyerId, setBuyerId] = useState<string | undefined>(undefined);
  const [ownerId, setOwnerId] = useState<string | undefined>(undefined);
  const [createdFrom, setCreatedFrom] = useState<dayjs.Dayjs | null>(null);
  const [createdTo, setCreatedTo] = useState<dayjs.Dayjs | null>(null);
  const [page, setPage] = useState(0);

  const q = useQuery({
    queryKey: ['admin', 'orders', { stage, orderType, dispute, buyerId, ownerId, createdFrom: createdFrom?.toISOString(), createdTo: createdTo?.toISOString(), page }],
    queryFn: () =>
      listAdminOrders({
        stage,
        orderType,
        dispute: dispute || undefined,
        buyerId,
        ownerId,
        createdFrom: createdFrom?.toISOString(),
        createdTo: createdTo?.toISOString(),
        page,
        size: PAGE_SIZE,
      }),
  });

  const columns = [
    { title: '订单号', dataIndex: 'orderNo', key: 'orderNo', width: 150 },
    {
      title: '类型',
      dataIndex: 'orderType',
      key: 'orderType',
      width: 80,
      render: (v: string) => <StatusTag value={v} meta={ORDER_TYPE_META} />,
    },
    {
      title: '阶段',
      dataIndex: 'stage',
      key: 'stage',
      width: 100,
      render: (v: OrderStage) => <StatusTag value={v} meta={ORDER_STAGE_META} />,
    },
    { title: '买方', dataIndex: 'buyerName', key: 'buyerName', width: 110 },
    { title: '物主', dataIndex: 'ownerName', key: 'ownerName', width: 110 },
    { title: '商品', dataIndex: 'itemTitle', key: 'itemTitle', ellipsis: true },
    {
      title: '金额',
      dataIndex: 'totalCents',
      key: 'totalCents',
      width: 100,
      render: (v: number) => (
        <Typography.Text strong>{formatCentsYuan(v)}</Typography.Text>
      ),
    },
    {
      title: '争议',
      dataIndex: 'disputeFlag',
      key: 'disputeFlag',
      width: 70,
      render: (v: boolean) => (v ? <StatusTag value="yes" meta={{ yes: { label: '争议中', color: 'error' } }} /> : '—'),
    },
    {
      title: '创建时间',
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 160,
      render: (v: string) => formatDateTime(v),
    },
    {
      title: '更新时间',
      dataIndex: 'updatedAt',
      key: 'updatedAt',
      width: 160,
      render: (v: string) => formatDateTime(v),
    },
    {
      title: '操作',
      key: 'actions',
      width: 80,
      render: (_: unknown, r: AdminOrderListItem) => (
        <Button type="link" size="small" style={{ padding: 0 }} onClick={() => navigate(`/admin/orders/${r.id}`)}>
          详情
        </Button>
      ),
    },
  ];

  return (
    <div>
      <PageHeader title="订单监控" />

      <Space wrap style={{ marginBottom: 12 }}>
        <Select
          placeholder="阶段"
          allowClear
          value={stage}
          onChange={(v) => setStage(v as OrderStage | undefined)}
          options={Object.entries(ORDER_STAGE_META).map(([k, v]) => ({ value: k, label: v.label }))}
          style={{ width: 140 }}
        />
        <Select
          placeholder="类型"
          allowClear
          value={orderType}
          onChange={setOrderType}
          options={[
            { value: 'SALE', label: '出售' },
            { value: 'RENTAL', label: '租赁' },
          ]}
          style={{ width: 110 }}
        />
        <Checkbox checked={dispute} onChange={(e) => setDispute(e.target.checked)}>
          仅看争议
        </Checkbox>
        <UserSearchSelect value={buyerId} onChange={setBuyerId} placeholder="买方" />
        <UserSearchSelect value={ownerId} onChange={setOwnerId} placeholder="物主" />
        <DatePicker showTime value={createdFrom} onChange={setCreatedFrom} placeholder="创建起" allowClear />
        <DatePicker showTime value={createdTo} onChange={setCreatedTo} placeholder="创建止" allowClear />
      </Space>

      {q.isLoading ? (
        <LoadingBlock tip="订单加载中" />
      ) : q.isError ? (
        <ErrorState message="订单加载失败" onRetry={() => void q.refetch()} />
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
          scroll={{ x: 1100 }}
        />
      )}
    </div>
  );
}
