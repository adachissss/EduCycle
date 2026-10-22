import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Button, Popconfirm, Select, Space, Table, Typography } from 'antd';
import { hideAdminReview, listAdminReviews, showAdminReview } from '@educycle/api';
import type { AdminReviewListItem, ReviewStatus } from '@educycle/api';
import { ErrorState, LoadingBlock, PageHeader, REVIEW_STATUS_META, StatusTag, formatDateTime, useReasonModal } from '@educycle/shared';

const PAGE_SIZE = 20;

const STATUS_OPTIONS: Array<{ value: ReviewStatus | undefined; label: string }> = [
  { value: undefined, label: '全部' },
  { value: 'VISIBLE', label: '显示中' },
  { value: 'HIDDEN', label: '已隐藏' },
];

/**
 * 评价治理（10 §3.2）：状态筛选 + 列表（评价人/被评价人/分数/内容摘要/订单号/状态/时间）；
 * 隐藏（原因必填）/ 恢复（确认），操作后刷新列表并记审计。
 */
export function AdminReviewsPage() {
  const queryClient = useQueryClient();
  const { message } = App.useApp();
  const reasonModal = useReasonModal();

  const [status, setStatus] = useState<ReviewStatus | undefined>(undefined);
  const [page, setPage] = useState(0);

  const q = useQuery({
    queryKey: ['admin', 'reviews', { status, page }],
    queryFn: () => listAdminReviews({ status, page, size: PAGE_SIZE }),
  });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'reviews'] });
  };

  // —— 隐藏（原因必填） ——
  const hideMut = useMutation({
    mutationFn: ({ id, reason }: { id: string; reason: string }) => hideAdminReview(id, reason),
    onSuccess: () => {
      message.success('已隐藏，已记审计');
      refresh();
    },
    onError: (err) => message.error(err instanceof Error ? err.message : '操作失败，请重试'),
  });

  // —— 恢复显示 ——
  const showMut = useMutation({
    mutationFn: (id: string) => showAdminReview(id),
    onSuccess: () => {
      message.success('已恢复显示，已记审计');
      refresh();
    },
    onError: (err) => message.error(err instanceof Error ? err.message : '操作失败，请重试'),
  });

  const doHide = async (id: string) => {
    const reason = await reasonModal.open({
      title: '隐藏该评价？',
      content: '隐藏后从物主评价聚合与用户评价页中消失，可恢复。',
      okText: '隐藏',
      danger: true,
    });
    if (reason) hideMut.mutate({ id, reason });
  };

  const columns = [
    { title: '评价人', dataIndex: 'reviewerNickname', key: 'reviewer', width: 110 },
    { title: '被评价人', dataIndex: 'targetNickname', key: 'target', width: 110 },
    {
      title: '分数',
      dataIndex: 'score',
      key: 'score',
      width: 70,
      render: (v: number) => <Typography.Text strong style={{ color: '#faad14' }}>{v}</Typography.Text>,
    },
    {
      title: '内容',
      dataIndex: 'content',
      key: 'content',
      render: (v: string | null) =>
        v ? (
          <Typography.Text ellipsis style={{ maxWidth: 260, display: 'block' }} title={v}>
            {v}
          </Typography.Text>
        ) : (
          <Typography.Text type="secondary">—</Typography.Text>
        ),
    },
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
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 90,
      render: (v: ReviewStatus) => <StatusTag value={v} meta={REVIEW_STATUS_META} />,
    },
    {
      title: '时间',
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 140,
      render: (v: string) => (
        <span style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(v)}</span>
      ),
    },
    {
      title: '操作',
      key: 'actions',
      width: 90,
      render: (_: unknown, r: AdminReviewListItem) =>
        r.status === 'VISIBLE' ? (
          <Button
            type="link"
            size="small"
            danger
            style={{ padding: 0 }}
            loading={hideMut.isPending}
            onClick={() => void doHide(r.id)}
          >
            隐藏
          </Button>
        ) : (
          <Popconfirm
            title="恢复显示该评价？"
            description="恢复后重新计入物主评价聚合。"
            onConfirm={() => showMut.mutate(r.id)}
            okText="恢复"
            cancelText="取消"
          >
            <Button type="link" size="small" style={{ padding: 0 }}>
              恢复
            </Button>
          </Popconfirm>
        ),
    },
  ];

  return (
    <div>
      <PageHeader title="评价治理" />

      <Space wrap style={{ marginBottom: 12 }}>
        <Select
          placeholder="状态"
          value={status}
          onChange={(v) => {
            setStatus(v);
            setPage(0);
          }}
          options={STATUS_OPTIONS}
          style={{ width: 130 }}
        />
      </Space>

      {q.isLoading ? (
        <LoadingBlock tip="评价加载中" />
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
          scroll={{ x: 1050 }}
        />
      )}
      {reasonModal.node}
    </div>
  );
}
