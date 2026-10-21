import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Button, Card, Image, Popconfirm, Space, Table, Tabs, Tooltip, Typography } from 'antd';
import { EyeOutlined } from '@ant-design/icons';
import type { ColumnsType } from 'antd/es/table';
import { useLocation, useNavigate } from 'react-router-dom';
import type { MyItem, MyItemStatus } from '@educycle/api';
import { errorCode, listMyItems, publishItem, setItemShelf } from '@educycle/api';
import {
  CONDITION_GRADE_META,
  EmptyState,
  ErrorState,
  ITEM_AVAILABILITY_META,
  ITEM_REVIEW_STATUS_META,
  LoadingBlock,
  PageHeader,
  StatusTag,
  formatCentsYuan,
  useFileUrl,
} from '@educycle/shared';

const TABS: Array<{ key: MyItemStatus; label: string }> = [
  { key: 'all', label: '全部' },
  { key: 'draft', label: '草稿' },
  { key: 'pending', label: '待审核' },
  { key: 'approved', label: '已通过' },
  { key: 'rejected', label: '已驳回' },
  { key: 'off_shelf', label: '已下架' },
  { key: 'occupied', label: '已预约' },
  { key: 'renting_out', label: '租出中' },
  { key: 'sold', label: '已售出' },
];

/**
 * 我的商品（04 §3.4）：状态 Tab（对应后端 status 参数）+ 表格 + 行内操作
 * （查看/编辑/提交审核/上下架）。
 */
export function MyItemsPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const { message, modal } = App.useApp();
  const queryClient = useQueryClient();
  const stateTab = (location.state as { tab?: MyItemStatus } | null)?.tab;
  const [tab, setTab] = useState<MyItemStatus>(
    stateTab && TABS.some((t) => t.key === stateTab) ? stateTab : 'all',
  );

  const itemsQ = useQuery({
    queryKey: ['items', 'mine', tab],
    queryFn: () => listMyItems(tab, 0, 50),
  });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['items'] });
    void itemsQ.refetch();
  };

  const publishMut = useMutation({
    mutationFn: (id: string) => publishItem(id),
    onSuccess: () => {
      message.success('已提交审核');
      refresh();
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'CONFLICT') {
        message.warning('当前状态不可提交审核');
        refresh();
      } else if (code === 'SANCTION_BLOCKED') {
        message.warning('当前处于发布限制期，无法提交');
        navigate('/sanctions');
      } else {
        message.error(err instanceof Error ? err.message : '提交失败，请重试');
      }
    },
  });

  const shelfMut = useMutation({
    mutationFn: ({ id, on }: { id: string; on: boolean }) => setItemShelf(id, on),
    onSuccess: (_, vars) => {
      message.success(vars.on ? '已上架' : '已下架');
      refresh();
    },
    onError: (err) => {
      if (errorCode(err) === 'CONFLICT') {
        message.warning('当前状态不可操作');
        refresh();
      } else {
        message.error(err instanceof Error ? err.message : '操作失败，请重试');
      }
    },
  });

  const confirmShelf = (item: MyItem) => {
    modal.confirm({
      title: item.availability === 'AVAILABLE' ? '确认下架？' : '确认重新上架？',
      content: '下架后买家不可见、不可下单；上架需商品处于“已通过”状态。',
      okText: '确认',
      cancelText: '取消',
      onOk: () => shelfMut.mutate({ id: item.id, on: item.availability !== 'AVAILABLE' }),
    });
  };

  const columns: ColumnsType<MyItem> = [
    {
      title: '商品',
      key: 'item',
      render: (_, it) => (
        <Space align="center">
          <ItemThumb fileId={it.images[0] ?? null} />
          <div style={{ maxWidth: 260 }}>
            <Typography.Text ellipsis style={{ maxWidth: 260 }} strong>
              {it.title}
            </Typography.Text>
            <div style={{ fontSize: 12, color: '#8c8c8c' }}>
              {it.categoryName} · <StatusTag value={it.conditionGrade} meta={CONDITION_GRADE_META} />
            </div>
          </div>
        </Space>
      ),
    },
    {
      title: '状态',
      key: 'status',
      width: 180,
      render: (_, it) => (
        <Space direction="vertical" size={2}>
          <Space size={4}>
            <StatusTag value={it.reviewStatus} meta={ITEM_REVIEW_STATUS_META} />
            <StatusTag value={it.availability} meta={ITEM_AVAILABILITY_META} />
          </Space>
          {it.reviewStatus === 'REJECTED' && (
            <Typography.Text type="danger" style={{ fontSize: 12 }}>
              驳回原因：{it.reviewReason || '—'}
            </Typography.Text>
          )}
        </Space>
      ),
    },
    {
      title: '价格',
      key: 'price',
      width: 150,
      render: (_, it) => (
        <Space direction="vertical" size={0}>
          {it.forSale && <span>出售 {formatCentsYuan(it.salePriceCents)}</span>}
          {it.forRent && <span>日租 {formatCentsYuan(it.dailyRentCents)}/天</span>}
          {!it.forSale && !it.forRent && '—'}
        </Space>
      ),
    },
    {
      title: '操作',
      key: 'actions',
      width: 260,
      render: (_, it) => {
        const locked = it.availability === 'OCCUPIED' || it.availability === 'RENTING_OUT' || it.availability === 'SOLD';
        return (
          <Space size={8} wrap>
            <Button size="small" icon={<EyeOutlined />} onClick={() => navigate(`/items/${it.id}`)}>
              查看
            </Button>
            <Tooltip title={locked ? '当前状态不可编辑' : undefined}>
              <Button size="small" disabled={locked} onClick={() => navigate(`/items/${it.id}/edit`)}>
                编辑
              </Button>
            </Tooltip>
            {it.reviewStatus === 'DRAFT' && (
              <Popconfirm
                title="提交审核？"
                description="提交后进入待审核，审核通过后对买家可见。"
                onConfirm={() => publishMut.mutate(it.id)}
                okText="提交"
                cancelText="取消"
              >
                <Button size="small" type="primary" loading={publishMut.isPending}>
                  提交审核
                </Button>
              </Popconfirm>
            )}
            {it.reviewStatus === 'APPROVED' && it.availability === 'AVAILABLE' && (
              <Button size="small" danger loading={shelfMut.isPending} onClick={() => confirmShelf(it)}>
                下架
              </Button>
            )}
            {it.reviewStatus === 'APPROVED' && it.availability === 'OFF_SHELF' && (
              <Button size="small" loading={shelfMut.isPending} onClick={() => confirmShelf(it)}>
                重新上架
              </Button>
            )}
          </Space>
        );
      },
    },
  ];

  return (
    <div style={{ maxWidth: 1080, margin: '0 auto' }}>
      <PageHeader
        title="我的商品"
        extra={
          <Button type="primary" onClick={() => navigate('/items/new')}>
            发布商品
          </Button>
        }
      />
      <Card size="small">
        <Tabs
          activeKey={tab}
          onChange={(k) => setTab(k as MyItemStatus)}
          items={TABS.map((t) => ({ key: t.key, label: t.label }))}
        />
        {itemsQ.isLoading ? (
          <LoadingBlock tip="商品加载中" />
        ) : itemsQ.isError ? (
          <ErrorState message={itemsQ.error.message} onRetry={() => void itemsQ.refetch()} />
        ) : (itemsQ.data?.items.length ?? 0) === 0 ? (
          <EmptyState description={tab === 'all' ? '还没有商品，去发布第一个吧' : '该状态下暂无商品'} />
        ) : (
          <Table
            rowKey="id"
            size="small"
            columns={columns}
            dataSource={itemsQ.data?.items ?? []}
            pagination={{ pageSize: 20, showTotal: (t) => `共 ${t} 条` }}
          />
        )}
      </Card>
    </div>
  );
}

function ItemThumb({ fileId }: { fileId: string | null }) {
  const { url } = useFileUrl(fileId);
  if (!fileId) return <div style={{ width: 48, height: 48, background: '#fafafa', borderRadius: 6 }} />;
  if (!url) return <div style={{ width: 48, height: 48, background: '#fafafa', borderRadius: 6 }} />;
  return <Image src={url} width={48} height={48} style={{ objectFit: 'cover', borderRadius: 6 }} preview={false} />;
}
