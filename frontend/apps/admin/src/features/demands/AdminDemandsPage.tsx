import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  App,
  Button,
  Descriptions,
  Divider,
  Drawer,
  Popconfirm,
  Select,
  Space,
  Spin,
  Table,
  Tag,
  Typography,
} from 'antd';
import { useLocation, useNavigate } from 'react-router-dom';
import {
  approveAdminDemand,
  closeAdminDemand,
  errorCode,
  getAdminDemand,
  getDemandMatches,
  listAdminDemands,
  listCategories,
  listDemandContacts,
  rejectAdminDemand,
} from '@educycle/api';
import type { AdminDemandDetail, AdminDemandListItem, DemandContactItem, DemandStatus } from '@educycle/api';
import {
  AiContentReviewBlock,
  DEMAND_STATUS_META,
  ErrorState,
  LoadingBlock,
  PageHeader,
  StatusTag,
  useReasonModal,
  formatCentsYuan,
  formatDateTime,
} from '@educycle/shared';

const PAGE_SIZE = 20;

const STATUS_OPTIONS: Array<{ value: DemandStatus; label: string }> = [
  { value: 'DRAFT', label: '草稿' },
  { value: 'PENDING', label: '待审核' },
  { value: 'ACTIVE', label: '生效中' },
  { value: 'RESOLVED', label: '已解决' },
  { value: 'CLOSED', label: '已关闭' },
  { value: 'EXPIRED', label: '已过期' },
];

/**
 * 管理端求租审核（09 §3.6）：状态筛选（默认 PENDING）+ 列表 + Drawer 详情
 * （全量字段 / 发布者入口 / 候选预览 / 审核信息）；通过/驳回/关闭行内操作。
 */
export function AdminDemandsPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const queryClient = useQueryClient();
  const { message } = App.useApp();
  const reasonModal = useReasonModal();

  const [status, setStatus] = useState<DemandStatus | undefined>(() => {
    const df = (location.state as { defaultFilter?: string } | null)?.defaultFilter;
    if (df) {
      const [k, v] = df.split('=');
      if (k === 'status' && v && STATUS_OPTIONS.some((o) => o.value === v)) return v as DemandStatus;
    }
    return 'PENDING';
  });
  const [page, setPage] = useState(0);
  const [drawerId, setDrawerId] = useState<string | null>(null);

  const q = useQuery({
    queryKey: ['admin', 'demands', { status, page }],
    queryFn: () => listAdminDemands({ status, page, size: PAGE_SIZE }),
  });
  const categoriesQ = useQuery({ queryKey: ['categories'], queryFn: listCategories });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'demands'] });
    void q.refetch();
  };

  /** 状态冲突提示（其余显示接口消息）。 */
  const alertErr = (err: unknown, conflictText: string) => {
    if (errorCode(err) === 'DEMAND_NOT_ACTIVE') message.warning(conflictText);
    else message.error(err instanceof Error ? err.message : '操作失败，请重试');
    refresh();
  };

  // —— 通过（PENDING → ACTIVE，通知发布者） ——
  const approveMut = useMutation({
    mutationFn: (id: string) => approveAdminDemand(id),
    onSuccess: () => {
      message.success('已通过，需求已生效');
      refresh();
    },
    onError: (err) => alertErr(err, '当前状态不可通过'),
  });

  // —— 驳回（PENDING → 退回草稿，原因必填） ——
  const rejectMut = useMutation({
    mutationFn: ({ id, reason }: { id: string; reason: string }) => rejectAdminDemand(id, reason),
    onSuccess: () => {
      message.success('已驳回，退回学生草稿');
      refresh();
    },
    onError: (err) => alertErr(err, '当前状态不可驳回'),
  });

  // —— 后台关闭（PENDING/ACTIVE，原因必填） ——
  const closeMut = useMutation({
    mutationFn: ({ id, reason }: { id: string; reason: string }) => closeAdminDemand(id, reason),
    onSuccess: () => {
      message.success('已关闭');
      refresh();
    },
    onError: (err) => alertErr(err, '当前状态不可关闭'),
  });

  const doReject = async (id: string) => {
    const reason = await reasonModal.open({
      title: '驳回该求租需求？',
      content: '驳回后退回学生草稿，驳回原因对学生可见。',
      okText: '驳回',
      danger: true,
    });
    if (reason) rejectMut.mutate({ id, reason });
  };

  const doClose = async (id: string) => {
    const reason = await reasonModal.open({
      title: '后台关闭该求租需求？',
      content: '适用于违规、重复等场景；关闭后学生端不再展示。',
      okText: '关闭',
      danger: true,
    });
    if (reason) closeMut.mutate({ id, reason });
  };

  const columns = [
    {
      title: '标题',
      dataIndex: 'title',
      key: 'title',
      render: (v: string, r: AdminDemandListItem) => (
        <Typography.Link onClick={() => setDrawerId(r.id)}>{v}</Typography.Link>
      ),
    },
    { title: '品类', dataIndex: 'categoryName', key: 'category', width: 110 },
    { title: '发布者', dataIndex: 'publisherNickname', key: 'publisher', width: 110 },
    {
      title: '日期区间',
      key: 'dates',
      width: 180,
      render: (_: unknown, r: AdminDemandListItem) => (
        <span style={{ fontSize: 13 }}>
          {r.startDate} ~ {r.returnDate}
        </span>
      ),
    },
    {
      title: '最高日租',
      dataIndex: 'maxDailyRentCents',
      key: 'budget',
      width: 110,
      render: (v: number) => `≤ ${formatCentsYuan(v)}/天`,
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 90,
      render: (v: DemandStatus) => <StatusTag value={v} meta={DEMAND_STATUS_META} />,
    },
    {
      title: '驳回/关闭原因',
      dataIndex: 'reviewReason',
      key: 'reason',
      width: 180,
      render: (v: string | null) =>
        v ? (
          <Typography.Text ellipsis style={{ maxWidth: 170 }} title={v}>
            {v}
          </Typography.Text>
        ) : (
          '—'
        ),
    },
    {
      title: '提交时间',
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 140,
      render: (v: string) => <span style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(v)}</span>,
    },
    {
      title: '操作',
      key: 'actions',
      width: 230,
      render: (_: unknown, r: AdminDemandListItem) => (
        <Space size={4} wrap>
          <Button type="link" size="small" style={{ padding: 0 }} onClick={() => setDrawerId(r.id)}>
            详情
          </Button>
          {r.status === 'PENDING' && (
            <>
              <Popconfirm
                title="通过审核？"
                description="通过后需求生效，并开始匹配商品。"
                onConfirm={() => approveMut.mutate(r.id)}
                okText="通过"
                cancelText="取消"
              >
                <Button type="link" size="small" style={{ padding: 0 }} loading={approveMut.isPending}>
                  通过
                </Button>
              </Popconfirm>
              <Button type="link" size="small" danger style={{ padding: 0 }} onClick={() => void doReject(r.id)}>
                驳回
              </Button>
            </>
          )}
          {(r.status === 'PENDING' || r.status === 'ACTIVE') && (
            <Button type="link" size="small" danger style={{ padding: 0 }} onClick={() => void doClose(r.id)}>
              关闭
            </Button>
          )}
        </Space>
      ),
    },
  ];

  return (
    <div>
      <PageHeader title="求租审核" />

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
        <LoadingBlock tip="求租需求加载中" />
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

      <DemandDetailDrawer
        id={drawerId}
        onClose={() => setDrawerId(null)}
        categories={categoriesQ.data}
      />
      {reasonModal.node}
    </div>
  );
}

/** 审核详情 Drawer（09 §3.6）：全量字段 + 发布者入口 + 候选预览 + 审核信息。 */
function DemandDetailDrawer({
  id,
  onClose,
  categories,
}: {
  id: string | null;
  onClose: () => void;
  categories: Awaited<ReturnType<typeof listCategories>> | undefined;
}) {
  const navigate = useNavigate();
  const detailQ = useQuery({
    queryKey: ['admin', 'demands', 'detail', id],
    queryFn: () => getAdminDemand(id!),
    enabled: !!id,
  });
  const matchesQ = useQuery({
    queryKey: ['demands', 'matches', id],
    queryFn: () => getDemandMatches(id!),
    enabled: !!id && detailQ.data?.status === 'ACTIVE',
  });
  const contactsQ = useQuery({
    queryKey: ['demands', 'contacts', id],
    queryFn: () => listDemandContacts(id!),
    enabled: !!id,
  });

  const d: AdminDemandDetail | undefined = detailQ.data;
  const labels = new Map<string, string>();
  const cat = categories?.find((c) => c.id === d?.categoryId);
  for (const a of cat?.attributeSchema ?? []) labels.set(a.key, a.label);
  const attrs = Object.entries(d?.requiredAttrs ?? {});

  return (
    <Drawer
      title={d ? `求租审核 · ${d.title}` : '求租审核详情'}
      open={!!id}
      onClose={onClose}
      width={560}
      destroyOnClose
    >
      {detailQ.isLoading ? (
        <Spin style={{ display: 'block', margin: '40px auto' }} />
      ) : detailQ.isError || !d ? (
        <ErrorState message="详情加载失败" onRetry={() => void detailQ.refetch()} />
      ) : (
        <>
          <Space size={8} wrap style={{ marginBottom: 12 }}>
            <StatusTag value={d.status} meta={DEMAND_STATUS_META} />
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              提交于 {formatDateTime(d.createdAt)}
            </Typography.Text>
          </Space>

          <Descriptions
            column={1}
            size="small"
            items={[
              { key: 'purpose', label: '用途说明', children: d.purpose || '—' },
              { key: 'category', label: '品类', children: <Tag color="geekblue">{d.categoryName}</Tag> },
              {
                key: 'dates',
                label: '起止日期',
                children: `${d.startDate} ~ ${d.returnDate}`,
              },
              {
                key: 'budget',
                label: '最高日租',
                children: `≤ ${formatCentsYuan(d.maxDailyRentCents)}/天`,
              },
              {
                key: 'deposit',
                label: '押金预算',
                children:
                  d.depositBudgetCents != null
                    ? `≤ ${formatCentsYuan(d.depositBudgetCents)}（软条件）`
                    : '未设置',
              },
              {
                key: 'attrs',
                label: '必要规格',
                children:
                  attrs.length > 0 ? (
                    <Space size={[8, 6]} wrap>
                      {attrs.map(([k, v]) => (
                        <Tag key={k}>
                          {labels.get(k) ?? k}: {v}
                        </Tag>
                      ))}
                    </Space>
                  ) : (
                    '未设置'
                  ),
              },
              { key: 'place', label: '面交点偏好', children: d.meetingPlaceName || '未设置' },
              {
                key: 'expires',
                label: '有效期',
                children: `${formatDateTime(d.expiresAt)} 过期`,
              },
            ]}
          />

          <Divider style={{ margin: '12px 0' }} />

          <div style={{ marginBottom: 12 }}>
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              发布者
            </Typography.Text>
            <div style={{ marginTop: 4 }}>
              <Typography.Link onClick={() => navigate(`/admin/users/${d.publisher.id}`)}>
                {d.publisher.nickname}（查看用户）
              </Typography.Link>
            </div>
          </div>

          <Divider style={{ margin: '12px 0' }} />

          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            匹配候选预览（仅生效中需求可预览，只读）
          </Typography.Text>
          <div style={{ marginTop: 8 }}>
            {matchesQ.isLoading ? (
              <Spin size="small" />
            ) : matchesQ.isError ? (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                候选预览加载失败（仅生效中需求可预览）
              </Typography.Text>
            ) : (matchesQ.data?.candidates ?? []).length === 0 ? (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                暂无满足硬性条件的候选商品
              </Typography.Text>
            ) : (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                {(matchesQ.data?.candidates ?? []).slice(0, 10).map((c) => (
                  <div
                    key={c.itemId}
                    style={{ border: '1px solid #f0f0f0', borderRadius: 8, padding: '8px 10px' }}
                  >
                    <div style={{ fontSize: 13, fontWeight: 600 }}>{c.title}</div>
                    <div style={{ fontSize: 12, color: '#8c8c8c', marginTop: 2 }}>
                      日租 {formatCentsYuan(c.dailyRentCents)}/天 ·{' '}
                      {(c.matchReasons ?? []).slice(0, 2).join('；')}
                    </div>
                  </div>
                ))}
                {(matchesQ.data?.count ?? 0) > 10 && (
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    共 {matchesQ.data?.count} 个候选，仅展示前 10 个
                  </Typography.Text>
                )}
              </div>
            )}
          </div>

          <Divider style={{ margin: '12px 0' }} />

          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            AI 内容检查
          </Typography.Text>
          <div style={{ marginTop: 8 }}>
            <AiContentReviewBlock targetType="DEMAND" targetId={d.id} />
          </div>

          <Divider style={{ margin: '12px 0' }} />

          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            联系人回应（{contactsQ.data?.length ?? 0}）
          </Typography.Text>
          <div style={{ marginTop: 8 }}>
            {(contactsQ.data ?? []).length === 0 ? (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                暂无物主联系该需求
              </Typography.Text>
            ) : (
              <Space direction="vertical" size={8} style={{ width: '100%' }}>
                {(contactsQ.data ?? []).map((c) => (
                  <div
                    key={c.id}
                    style={{ background: '#fafafa', borderRadius: 8, padding: 8, display: 'flex', gap: 8, flexWrap: 'wrap', alignItems: 'center' }}
                  >
                    <Typography.Text style={{ fontSize: 12 }}>
                      {c.owner?.nickname ?? '—'} · {c.item?.title ?? '未选商品（先沟通）'}
                    </Typography.Text>
                    <Tag style={{ marginInlineEnd: 0 }}>{contactStatusLabel(c.status)}</Tag>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {formatDateTime(c.createdAt)}
                    </Typography.Text>
                    <Typography.Link
                      style={{ fontSize: 12, marginLeft: 'auto' }}
                      onClick={() => navigate(`/admin/conversations/${c.conversationId}`)}
                    >
                      会话 →
                    </Typography.Link>
                  </div>
                ))}
              </Space>
            )}
          </div>

          <Divider style={{ margin: '12px 0' }} />

          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            审核信息
          </Typography.Text>
          <Descriptions
            column={1}
            size="small"
            style={{ marginTop: 4 }}
            items={[
              {
                key: 'reason',
                label: '原因',
                children: d.reviewReason || '—',
              },
              {
                key: 'reviewer',
                label: '审核人',
                children: d.reviewerName ? `${d.reviewerName}（${formatDateTime(d.reviewedAt)}）` : '—',
              },
            ]}
          />
        </>
      )}
    </Drawer>
  );
}

/** 联系人回应状态文案（08 §4）。 */
function contactStatusLabel(s: DemandContactItem['status']): string {
  return s === 'ORDERED' ? '已成交' : s === 'CLOSED' ? '已结束' : '已联系';
}
