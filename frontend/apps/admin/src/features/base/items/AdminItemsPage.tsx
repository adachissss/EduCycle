import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Button, Card, Image, Input, Select, Space, Table, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import type { AdminItemListItem, ItemAvailability, ItemReviewStatus } from '@educycle/api';
import {
  approveAdminItem,
  listAdminCategories,
  listAdminItems,
  rejectAdminItem,
  takedownAdminItem,
} from '@educycle/api';
import {
  CONDITION_GRADE_META,
  ITEM_AVAILABILITY_META,
  ITEM_REVIEW_STATUS_META,
  LoadingBlock,
  PageHeader,
  StatusTag,
  formatCentsYuan,
  formatDateTime,
  useErrorHandler,
  useFileUrl,
  useReasonModal,
} from '@educycle/shared';

/**
 * 商品审核（04 §3.5，REVIEWER / ADMIN）：
 * 筛选（审核状态/可用状态/品类/关键字）+ 列表 + 通过/驳回(原因)/下架(原因)/详情。
 * 成功后刷新本列表；学生端经窗口聚焦重取获得最新状态。
 */
export function AdminItemsPage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { message, modal } = App.useApp();
  const handleApiError = useErrorHandler({});
  const reasonModal = useReasonModal();

  const [reviewStatus, setReviewStatus] = useState<ItemReviewStatus | 'ALL'>('PENDING');
  const [availability, setAvailability] = useState<ItemAvailability | undefined>(undefined);
  const [categoryId, setCategoryId] = useState<string | undefined>(undefined);
  const [keyword, setKeyword] = useState('');
  const [keywordInput, setKeywordInput] = useState('');
  const [page, setPage] = useState(0);
  const size = 20;

  const categoriesQ = useQuery({ queryKey: ['admin', 'categories'], queryFn: listAdminCategories });

  const itemsQ = useQuery({
    queryKey: ['admin', 'items', { reviewStatus, availability, categoryId, keyword, page, size }],
    queryFn: () =>
      listAdminItems({
        reviewStatus: reviewStatus === 'ALL' ? undefined : reviewStatus,
        availability,
        categoryId,
        keyword: keyword || undefined,
        page,
        size,
      }),
  });

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'items'] });
  };

  const doApprove = (item: AdminItemListItem) => {
    modal.confirm({
      title: '审核通过',
      content: `通过「${item.title}」？通过后对学生可见并通知物主。`,
      okText: '通过',
      onOk: async () => {
        try {
          await approveAdminItem(item.id);
          message.success('已通过，已通知物主');
          invalidate();
        } catch (err) {
          handleApiError(err);
          invalidate();
        }
      },
    });
  };

  const doReject = async (item: AdminItemListItem) => {
    const reason = await reasonModal.open({ title: `驳回：${item.title}`, danger: true, okText: '驳回' });
    if (!reason) return;
    try {
      await rejectAdminItem(item.id, reason);
      message.success('已驳回并下架，已通知物主');
      invalidate();
    } catch (err) {
      handleApiError(err);
      invalidate();
    }
  };

  const doTakedown = async (item: AdminItemListItem) => {
    const reason = await reasonModal.open({
      title: `违规下架：${item.title}`,
      danger: true,
      okText: '下架',
    });
    if (!reason) return;
    try {
      await takedownAdminItem(item.id, reason);
      message.success('已下架，已通知物主');
      invalidate();
    } catch (err) {
      handleApiError(err);
      invalidate();
    }
  };

  const columns = [
    {
      title: '商品',
      key: 'item',
      render: (_: unknown, item: AdminItemListItem) => (
        <Space align="center">
          <ItemThumb fileId={item.images[0] ?? null} />
          <div style={{ maxWidth: 240 }}>
            <Typography.Text strong ellipsis style={{ maxWidth: 240, display: 'block' }}>
              {item.title}
            </Typography.Text>
            <div style={{ fontSize: 12, color: '#8c8c8c' }}>
              {item.categoryName} · <StatusTag value={item.conditionGrade} meta={CONDITION_GRADE_META} />
            </div>
          </div>
        </Space>
      ),
    },
    {
      title: '价格',
      key: 'price',
      width: 140,
      render: (_: unknown, item: AdminItemListItem) => (
        <Space direction="vertical" size={0}>
          {item.forSale && <span>出售 {formatCentsYuan(item.salePriceCents)}</span>}
          {item.forRent && <span>日租 {formatCentsYuan(item.dailyRentCents)}/天</span>}
          {!item.forSale && !item.forRent && '—'}
        </Space>
      ),
    },
    {
      title: '审核状态',
      key: 'review',
      width: 170,
      render: (_: unknown, item: AdminItemListItem) => (
        <Space direction="vertical" size={2}>
          <StatusTag value={item.reviewStatus} meta={ITEM_REVIEW_STATUS_META} />
          {item.reviewStatus === 'REJECTED' && item.reviewReason && (
            <Typography.Text type="danger" style={{ fontSize: 12 }}>
              {item.reviewReason}
            </Typography.Text>
          )}
        </Space>
      ),
    },
    {
      title: '可用状态',
      dataIndex: 'availability',
      width: 100,
      render: (v: string) => <StatusTag value={v} meta={ITEM_AVAILABILITY_META} />,
    },
    {
      title: '物主',
      key: 'owner',
      width: 130,
      render: (_: unknown, item: AdminItemListItem) => (
        <div>
          <div>{item.owner.nickname}</div>
          <div style={{ fontSize: 12, color: '#8c8c8c' }}>{item.owner.username}</div>
        </div>
      ),
    },
    {
      title: '创建时间',
      dataIndex: 'createdAt',
      width: 150,
      render: (v: string) => formatDateTime(v),
    },
    {
      title: '操作',
      key: 'ops',
      width: 210,
      fixed: 'right' as const,
      render: (_: unknown, item: AdminItemListItem) => (
        <Space size={4} wrap>
          {item.reviewStatus === 'PENDING' && (
            <>
              <Button size="small" type="primary" ghost onClick={() => doApprove(item)}>
                通过
              </Button>
              <Button size="small" danger ghost onClick={() => void doReject(item)}>
                驳回
              </Button>
            </>
          )}
          {item.reviewStatus === 'APPROVED' &&
            (item.availability === 'AVAILABLE' || item.availability === 'OFF_SHELF') && (
              <Button size="small" danger onClick={() => void doTakedown(item)}>
                下架
              </Button>
            )}
          <Button size="small" onClick={() => navigate(`/admin/items/${item.id}`)}>
            详情
          </Button>
        </Space>
      ),
    },
  ];

  return (
    <div>
      <PageHeader title="商品审核" />
      <Card size="small">
        <Space wrap style={{ marginBottom: 12 }}>
          <Select
            value={reviewStatus}
            style={{ width: 130 }}
            onChange={(v) => {
              setReviewStatus(v);
              setPage(0);
            }}
            options={[
              { label: '待审核', value: 'PENDING' },
              { label: '已通过', value: 'APPROVED' },
              { label: '已驳回', value: 'REJECTED' },
              { label: '草稿', value: 'DRAFT' },
              { label: '全部状态', value: 'ALL' },
            ]}
          />
          <Select
            allowClear
            placeholder="可用状态"
            style={{ width: 120 }}
            value={availability}
            onChange={(v) => {
              setAvailability(v);
              setPage(0);
            }}
            options={[
              { label: '可交易', value: 'AVAILABLE' },
              { label: '已预约', value: 'OCCUPIED' },
              { label: '租出中', value: 'RENTING_OUT' },
              { label: '已下架', value: 'OFF_SHELF' },
              { label: '已售出', value: 'SOLD' },
            ]}
          />
          <Select
            allowClear
            placeholder="品类"
            style={{ width: 140 }}
            value={categoryId}
            onChange={(v) => {
              setCategoryId(v);
              setPage(0);
            }}
            options={categoriesQ.data?.map((c) => ({ label: c.name, value: c.id }))}
          />
          <Input
            allowClear
            placeholder="搜索标题/物主"
            style={{ width: 200 }}
            value={keywordInput}
            onChange={(e) => setKeywordInput(e.target.value)}
            onPressEnter={() => {
              setKeyword(keywordInput.trim());
              setPage(0);
            }}
          />
          <Button
            type="primary"
            onClick={() => {
              setKeyword(keywordInput.trim());
              setPage(0);
            }}
          >
            查询
          </Button>
        </Space>
        {itemsQ.isLoading ? (
          <LoadingBlock />
        ) : (
          <Table
            rowKey="id"
            size="small"
            columns={columns}
            dataSource={itemsQ.data?.items ?? []}
            scroll={{ x: 1100 }}
            pagination={{
              current: page + 1,
              pageSize: size,
              total: itemsQ.data?.total ?? 0,
              showTotal: (t) => `共 ${t} 条`,
              onChange: (p) => setPage(p - 1),
            }}
          />
        )}
      </Card>
      {reasonModal.node}
    </div>
  );
}

function ItemThumb({ fileId }: { fileId: string | null }) {
  const { url } = useFileUrl(fileId);
  if (!fileId || !url)
    return (
      <div style={{ width: 48, height: 48, background: '#fafafa', borderRadius: 6, display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#d9d9d9', fontSize: 12 }}>
        图
      </div>
    );
  return <Image src={url} width={48} height={48} style={{ objectFit: 'cover', borderRadius: 6 }} preview={false} />;
}
