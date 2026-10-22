import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import dayjs, { Dayjs } from 'dayjs';
import { Card, DatePicker, Input, Space, Table, Typography } from 'antd';
import { listAdminAuditLogs } from '@educycle/api';
import { EmptyState, ErrorState, LoadingBlock, PageHeader, formatDateTime } from '@educycle/shared';
import { UserSearchSelect } from '../common/UserSearchSelect';

const { RangePicker } = DatePicker;
const PAGE_SIZE = 20;

/**
 * 审计日志（11 §3.5）：操作人（用户搜索）/动作/时间区间筛选；
 * 只读服务端分页；details JSON 不在列表展示。
 */
export function AuditLogsPage() {
  const [actorId, setActorId] = useState<string | undefined>(undefined);
  const [action, setAction] = useState('');
  const [range, setRange] = useState<[Dayjs | null, Dayjs | null]>([null, null]);
  const [page, setPage] = useState(0);

  const q = useQuery({
    queryKey: ['admin', 'audit-logs', { actorId, action, from: range[0]?.toISOString(), to: range[1]?.toISOString(), page }],
    queryFn: () =>
      listAdminAuditLogs({
        actorId,
        action: action.trim() || undefined,
        from: range[0]?.toISOString(),
        to: range[1]?.toISOString(),
        page,
        size: PAGE_SIZE,
      }),
  });

  const columns = [
    {
      title: '时间',
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 160,
      render: (v: string) => <span style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(v)}</span>,
    },
    {
      title: '操作人',
      key: 'actor',
      width: 130,
      render: (_: unknown, r: { actor: { id: string; nickname: string } }) => r.actor.nickname,
    },
    {
      title: '动作',
      dataIndex: 'action',
      key: 'action',
      width: 220,
      render: (v: string) => <Typography.Text code style={{ fontSize: 12 }}>{v}</Typography.Text>,
    },
    { title: '对象类型', dataIndex: 'targetType', key: 'targetType', width: 110, render: (v: string) => v || '—' },
    { title: '对象 ID', dataIndex: 'targetId', key: 'targetId', width: 110, render: (v: string | null) => v ?? '—' },
    {
      title: '原因',
      dataIndex: 'reason',
      key: 'reason',
      render: (v: string | null) =>
        v ? (
          <Typography.Text ellipsis style={{ maxWidth: 240, display: 'block' }} title={v}>
            {v}
          </Typography.Text>
        ) : (
          '—'
        ),
    },
  ];

  const items = q.data?.items ?? [];

  return (
    <div>
      <PageHeader title="审计日志" />

      <Card size="small" style={{ marginBottom: 12 }}>
        <Space wrap align="center">
          <UserSearchSelect
            value={actorId}
            onChange={(v) => {
              setActorId(v);
              setPage(0);
            }}
            placeholder="操作人"
            style={{ width: 180 }}
          />
          <Input
            placeholder="动作（如 FILE_SENSITIVE_VIEW）"
            value={action}
            onChange={(e) => {
              setAction(e.target.value);
              setPage(0);
            }}
            allowClear
            style={{ width: 240 }}
          />
          <RangePicker
            showTime
            value={range}
            allowClear
            onChange={(v) => {
              setRange(v ? [v[0] ?? null, v[1] ?? null] : [null, null]);
              setPage(0);
            }}
          />
        </Space>
      </Card>

      {q.isLoading ? (
        <LoadingBlock tip="审计日志加载中" />
      ) : q.isError ? (
        <ErrorState message="加载失败" onRetry={() => void q.refetch()} />
      ) : items.length === 0 ? (
        <EmptyState description="暂无审计记录" />
      ) : (
        <Table
          rowKey="id"
          size="small"
          columns={columns}
          dataSource={items}
          pagination={{
            current: page + 1,
            pageSize: PAGE_SIZE,
            total: q.data?.total ?? 0,
            showSizeChanger: false,
            onChange: (p) => setPage(p - 1),
          }}
          scroll={{ x: 950 }}
        />
      )}
    </div>
  );
}
