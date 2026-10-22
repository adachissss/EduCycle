import { ReactNode, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Button, Card, Modal, Pagination, Popconfirm, Radio, Space, Table, Tabs, Tooltip, Typography } from 'antd';
import { useLocation, useNavigate } from 'react-router-dom';
import type { ColumnsType } from 'antd/es/table';
import type { Demand, DemandStatus } from '@educycle/api';
import { closeDemand, errorCode, listMyDemands, submitDemand } from '@educycle/api';
import { DEMAND_STATUS_META, EmptyState, ErrorState, LoadingBlock, PageHeader, StatusTag, formatCentsYuan, formatDateTime } from '@educycle/shared';
import { useIsMobile } from '../../layout/AppShell';

const TABS: Array<{ key: DemandStatus | 'all'; label: string }> = [
  { key: 'all', label: '全部' },
  { key: 'DRAFT', label: '草稿' },
  { key: 'PENDING', label: '待审核' },
  { key: 'ACTIVE', label: '生效中' },
  { key: 'RESOLVED', label: '已解决' },
  { key: 'CLOSED', label: '已关闭' },
  { key: 'EXPIRED', label: '已过期' },
];

/**
 * 我的求租（09 §3.3）：状态 Tab + 桌面表格 / 移动卡片 + 行内操作
 * （编辑/提交审核/查看匹配/关闭）。关闭二选一：已满足→RESOLVED，未满足→CLOSED。
 */
export function MyDemandsPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const { message } = App.useApp();
  const queryClient = useQueryClient();
  const isMobile = useIsMobile();
  const stateTab = (location.state as { tab?: DemandStatus | 'all' } | null)?.tab;
  const [tab, setTab] = useState<DemandStatus | 'all'>(
    stateTab && TABS.some((t) => t.key === stateTab) ? stateTab : 'all',
  );
  const [page, setPage] = useState(1);

  const q = useQuery({
    queryKey: ['demands', 'mine', tab],
    queryFn: () => listMyDemands({ status: tab, page: 0, size: 50 }),
  });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['demands'] });
    void q.refetch();
  };

  const submitMut = useMutation({
    mutationFn: (id: string) => submitDemand(id),
    onSuccess: () => {
      message.success('已提交审核');
      refresh();
    },
    onError: (err) => {
      if (errorCode(err) === 'DEMAND_NOT_ACTIVE') {
        message.warning('当前状态不可提交审核');
        refresh();
      } else {
        message.error(err instanceof Error ? err.message : '提交失败，请重试');
      }
    },
  });

  const closeMut = useMutation({
    mutationFn: ({ id, resolved }: { id: string; resolved: boolean }) => closeDemand(id, resolved),
    onSuccess: (_, vars) => {
      message.success(vars.resolved ? '已标记为已解决' : '已关闭');
      setCloseTarget(null);
      refresh();
    },
    onError: (err) => {
      if (errorCode(err) === 'DEMAND_NOT_ACTIVE') {
        message.warning('当前状态不可关闭');
        refresh();
      } else {
        message.error(err instanceof Error ? err.message : '操作失败，请重试');
      }
    },
  });

  // 关闭二选一（09 §3.3）
  const [closeTarget, setCloseTarget] = useState<Demand | null>(null);
  const [resolvedChoice, setResolvedChoice] = useState(true);

  const openClose = (d: Demand) => {
    setResolvedChoice(true);
    setCloseTarget(d);
  };

  const renderActions = (d: Demand) => {
    const canEdit = d.status === 'DRAFT' || d.status === 'ACTIVE';
    const canClose = d.status === 'PENDING' || d.status === 'ACTIVE';
    return (
      <Space size={8} wrap>
        <Button size="small" onClick={() => navigate(`/demands/${d.id}`)}>
          查看
        </Button>
        <Tooltip title={d.status === 'ACTIVE' ? '修改后需重新审核，生效中状态暂时挂起' : undefined}>
          <Button size="small" disabled={!canEdit} onClick={() => navigate(`/demands/${d.id}`)}>
            编辑
          </Button>
        </Tooltip>
        {d.status === 'DRAFT' && (
          <Popconfirm
            title="提交审核？"
            description="提交后进入待审核，通过后开始匹配商品。"
            onConfirm={() => submitMut.mutate(d.id)}
            okText="提交"
            cancelText="取消"
          >
            <Button size="small" type="primary" loading={submitMut.isPending}>
              提交审核
            </Button>
          </Popconfirm>
        )}
        {d.status === 'ACTIVE' && (
          <Button size="small" onClick={() => navigate(`/demands/${d.id}/matches`)}>
            查看匹配
          </Button>
        )}
        {canClose && (
          <Button size="small" danger onClick={() => openClose(d)}>
            关闭
          </Button>
        )}
      </Space>
    );
  };

  const columns: ColumnsType<Demand> = [
    {
      title: '标题',
      key: 'title',
      render: (_, d) => (
        <Typography.Link strong ellipsis style={{ maxWidth: 240, display: 'block' }} onClick={() => navigate(`/demands/${d.id}`)}>
          {d.title}
        </Typography.Link>
      ),
    },
    {
      title: '状态',
      key: 'status',
      width: 180,
      render: (_, d) => (
        <Space direction="vertical" size={2}>
          <StatusTag value={d.status} meta={DEMAND_STATUS_META} />
          {d.status === 'DRAFT' && d.reviewReason && (
            <Typography.Text type="danger" style={{ fontSize: 12 }}>
              驳回原因：{d.reviewReason}
            </Typography.Text>
          )}
        </Space>
      ),
    },
    {
      title: '租期',
      key: 'dates',
      width: 190,
      render: (_, d) => (
        <span style={{ fontSize: 13 }}>
          {d.startDate} ~ {d.returnDate}
        </span>
      ),
    },
    {
      title: '最高日租',
      key: 'budget',
      width: 110,
      render: (_, d) => <span>≤ {formatCentsYuan(d.maxDailyRentCents)}/天</span>,
    },
    {
      title: '有效期',
      key: 'expires',
      width: 130,
      render: (_, d) => (
        <span style={{ fontSize: 12, color: '#8c8c8c' }}>
          {d.status === 'ACTIVE' ? `${formatDateTime(d.expiresAt, false)} 过期` : '—'}
        </span>
      ),
    },
    {
      title: '操作',
      key: 'actions',
      width: 300,
      render: (_, d) => renderActions(d),
    },
  ];

  const items = q.data?.items ?? [];
  const total = q.data?.total ?? 0;

  return (
    <div style={{ maxWidth: 1080, margin: '0 auto' }}>
      <PageHeader
        title="我的求租"
        extra={
          <Button type="primary" onClick={() => navigate('/demands/new')}>
            发布求租
          </Button>
        }
      />
      <Card size="small">
        <div style={{ overflowX: isMobile ? 'auto' : undefined }}>
          <Tabs
            activeKey={tab}
            onChange={(k) => {
              setTab(k as DemandStatus | 'all');
              setPage(1);
            }}
            items={TABS.map((t) => ({ key: t.key, label: t.label }))}
          />
        </div>
        {q.isLoading ? (
          <LoadingBlock tip="求租需求加载中" />
        ) : q.isError ? (
          <ErrorState message={q.error.message} onRetry={() => void q.refetch()} />
        ) : items.length === 0 ? (
          <EmptyState description={tab === 'all' ? '还没有求租需求，去发布第一个吧' : '该状态下暂无求租需求'} />
        ) : isMobile ? (
          <>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              {items.map((d) => (
                <MobileDemandCard key={d.id} d={d} actions={renderActions(d)} />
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
            scroll={{ x: 1000 }}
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

      <Modal
        title={closeTarget ? `关闭「${closeTarget.title}」？` : '关闭求租需求'}
        open={!!closeTarget}
        onOk={() => closeTarget && closeMut.mutate({ id: closeTarget.id, resolved: resolvedChoice })}
        onCancel={() => setCloseTarget(null)}
        okText="确认"
        cancelText="取消"
        confirmLoading={closeMut.isPending}
        destroyOnClose
      >
        <Radio.Group
          value={resolvedChoice}
          onChange={(e) => setResolvedChoice(e.target.value)}
          style={{ display: 'flex', flexDirection: 'column', gap: 8 }}
        >
          <Radio value={true}>已满足：标记为已解决</Radio>
          <Radio value={false}>未满足：直接关闭</Radio>
        </Radio.Group>
      </Modal>
    </div>
  );
}

/** 移动端求租卡片（替代桌面表格列布局）。 */
function MobileDemandCard({ d, actions }: { d: Demand; actions: ReactNode }) {
  return (
    <div style={{ background: '#fff', border: '1px solid #f0f0f0', borderRadius: 12, padding: 12 }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8, alignItems: 'flex-start' }}>
        <Typography.Text strong ellipsis style={{ fontSize: 15, flex: 1 }}>
          {d.title}
        </Typography.Text>
        <StatusTag value={d.status} meta={DEMAND_STATUS_META} />
      </div>
      <div style={{ fontSize: 12, color: '#8c8c8c', marginTop: 4 }}>
        {d.startDate} ~ {d.returnDate} · 最高日租 ≤ {formatCentsYuan(d.maxDailyRentCents)}/天
      </div>
      {d.status === 'ACTIVE' && (
        <div style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(d.expiresAt, false)} 过期</div>
      )}
      {d.status === 'DRAFT' && d.reviewReason && (
        <div style={{ marginTop: 6, fontSize: 12, color: '#ff4d4f' }}>驳回原因：{d.reviewReason}</div>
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
