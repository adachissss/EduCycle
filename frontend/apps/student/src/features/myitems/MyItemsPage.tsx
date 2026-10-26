import { ReactNode, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Button, Card, Image, Pagination, Popconfirm, Space, Table, Tabs, Tooltip, Typography } from 'antd';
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
import { useIsMobile } from '../../layout/AppShell';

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
  const isMobile = useIsMobile();
  const stateTab = (location.state as { tab?: MyItemStatus } | null)?.tab;
  const [tab, setTab] = useState<MyItemStatus>(
    stateTab && TABS.some((t) => t.key === stateTab) ? stateTab : 'all',
  );
  const [page, setPage] = useState(1);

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

  // 行内操作（桌面表格与移动卡片共用）
  const renderActions = (it: MyItem) => {
    const locked =
      it.availability === 'OCCUPIED' || it.availability === 'RENTING_OUT' || it.availability === 'SOLD';
    return (
      <Space size={8} wrap>
        <Button size="small" icon={<EyeOutlined />} onClick={() => navigate(`/items/${it.id}`)}>
          查看
        </Button>
        {it.occupyingOrderId && (
          <Button size="small" onClick={() => navigate(`/orders/${it.occupyingOrderId}`)}>
            占用订单
          </Button>
        )}
        {it.occupyingOrderId && (
          <Button size="small" onClick={() => navigate(`/orders/${it.occupyingOrderId}`)}>
            占用订单
          </Button>
        )}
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
  };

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
      render: (_, it) => renderActions(it),
    },
  ];

  const items = itemsQ.data?.items ?? [];
  const total = itemsQ.data?.total ?? 0;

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
        {/* 移动端 Tab 横向可滚动，避免被裁剪 */}
        <div style={{ overflowX: isMobile ? 'auto' : undefined }}>
          <Tabs
            activeKey={tab}
            onChange={(k) => {
              setTab(k as MyItemStatus);
              setPage(1);
            }}
            items={TABS.map((t) => ({ key: t.key, label: t.label }))}
          />
        </div>
        {itemsQ.isLoading ? (
          <LoadingBlock tip="商品加载中" />
        ) : itemsQ.isError ? (
          <ErrorState message={itemsQ.error.message} onRetry={() => void itemsQ.refetch()} />
        ) : items.length === 0 ? (
          <EmptyState description={tab === 'all' ? '还没有商品，去发布第一个吧' : '该状态下暂无商品'} />
        ) : isMobile ? (
          <>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              {items.map((it) => (
                <MobileItemCard key={it.id} it={it} actions={renderActions(it)} />
              ))}
            </div>
            {total > 20 && (
              <div style={{ textAlign: 'center', marginTop: 16 }}>
                <Pagination
                  size="small"
                  current={page}
                  total={total}
                  pageSize={20}
                  onChange={(p) => setPage(p)}
                />
              </div>
            )}
          </>
        ) : (
          <Table
            rowKey="id"
            size="small"
            columns={columns}
            dataSource={items}
            scroll={{ x: 980 }}
            pagination={{
              pageSize: 20,
              current: page,
              total,
              showTotal: (t) => `共 ${t} 条`,
              onChange: (p) => setPage(p),
            }}
          />
        )}
      </Card>
    </div>
  );
}

/** 移动端商品卡片（替代桌面表格列布局）。 */
function MobileItemCard({ it, actions }: { it: MyItem; actions: ReactNode }) {
  return (
    <div style={{ background: '#fff', border: '1px solid #f0f0f0', borderRadius: 12, padding: 12 }}>
      <div style={{ display: 'flex', gap: 12 }}>
        <ItemThumb fileId={it.images[0] ?? null} />
        <div style={{ flex: 1, minWidth: 0 }}>
          <Typography.Text strong ellipsis style={{ display: 'block', fontSize: 15 }}>
            {it.title}
          </Typography.Text>
          <div style={{ fontSize: 12, color: '#8c8c8c', marginTop: 2 }}>{it.categoryName}</div>
        </div>
        <div style={{ textAlign: 'right', fontSize: 14, color: '#1f2937', flexShrink: 0 }}>
          {it.forSale && <div>出售 ¥{formatCentsYuan(it.salePriceCents)}</div>}
          {it.forRent && <div style={{ fontSize: 12, color: '#6b7280' }}>日租 ¥{formatCentsYuan(it.dailyRentCents)}</div>}
          {!it.forSale && !it.forRent && <div>—</div>}
        </div>
      </div>
      <div style={{ marginTop: 8, display: 'flex', gap: 6, flexWrap: 'wrap', alignItems: 'center' }}>
        <StatusTag value={it.conditionGrade} meta={CONDITION_GRADE_META} />
        <StatusTag value={it.reviewStatus} meta={ITEM_REVIEW_STATUS_META} />
        <StatusTag value={it.availability} meta={ITEM_AVAILABILITY_META} />
      </div>
      {it.reviewStatus === 'REJECTED' && (
        <div style={{ marginTop: 6, fontSize: 12, color: '#ff4d4f' }}>
          驳回原因：{it.reviewReason || '—'}
        </div>
      )}
      <div
        style={{
          marginTop: 10,
          paddingTop: 10,
          borderTop: '1px solid #f5f5f5',
          display: 'flex',
          justifyContent: 'flex-end',
        }}
      >
        {actions}
      </div>
    </div>
  );
}

function ItemThumb({ fileId }: { fileId: string | null }) {
  const { url } = useFileUrl(fileId);
  if (!fileId) return <div style={{ width: 48, height: 48, background: '#fafafa', borderRadius: 6 }} />;
  if (!url) return <div style={{ width: 48, height: 48, background: '#fafafa', borderRadius: 6 }} />;
  return <Image src={url} width={48} height={48} style={{ objectFit: 'cover', borderRadius: 6 }} preview={false} />;
}
