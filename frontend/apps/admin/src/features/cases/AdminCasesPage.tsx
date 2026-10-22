import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Select, Space, Table } from 'antd';
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom';
import { listAdminCases } from '@educycle/api';
import type { AdminCaseListItem } from '@educycle/api';
import {
  CASE_KIND_META,
  CASE_STATUS_META,
  ErrorState,
  LoadingBlock,
  PageHeader,
  REASON_TYPE_META,
  StatusTag,
  formatDateTime,
} from '@educycle/shared';

const PAGE_SIZE = 20;

/**
 * 管理端案件列表（08 §3.5）：类型/状态/理由筛选 + 服务端分页；
 * 支持 ?status= 预筛选（工作台「待处理案件」跳转）。
 */
export function AdminCasesPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const [searchParams] = useSearchParams();

  const [kind, setKind] = useState<string | undefined>(undefined);
  const [status, setStatus] = useState<string | undefined>(() => {
    const fromQuery = searchParams.get('status');
    if (fromQuery) return fromQuery;
    const df = (location.state as { defaultFilter?: string } | null)?.defaultFilter;
    if (df) {
      const [k, v] = df.split('=');
      if (k === 'status' && v) return v;
    }
    return undefined;
  });
  const [reasonType, setReasonType] = useState<string | undefined>(undefined);
  const [page, setPage] = useState(0);

  const q = useQuery({
    queryKey: ['admin', 'cases', { kind, status, reasonType, page }],
    queryFn: () => listAdminCases({ kind, status, reasonType, page, size: PAGE_SIZE }),
  });

  const columns = [
    { title: 'ID', dataIndex: 'id', key: 'id', width: 60 },
    {
      title: '类型',
      dataIndex: 'kind',
      key: 'kind',
      width: 100,
      render: (v: string) => <StatusTag value={v} meta={CASE_KIND_META} />,
    },
    {
      title: '理由',
      dataIndex: 'reasonType',
      key: 'reasonType',
      width: 110,
      render: (v: string) => REASON_TYPE_META[v]?.label ?? v,
    },
    { title: '举报人', dataIndex: 'reporterName', key: 'reporterName', width: 100, render: (v: string | null) => v ?? '—' },
    { title: '被举报人', dataIndex: 'targetUserName', key: 'targetUserName', width: 100, render: (v: string | null) => v ?? '—' },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 100,
      render: (v: string) => <StatusTag value={v} meta={CASE_STATUS_META} />,
    },
    {
      title: '证据',
      dataIndex: 'evidenceCount',
      key: 'evidenceCount',
      width: 60,
      align: 'center' as const,
      render: (v: number) => (v > 0 ? v : '—'),
    },
    {
      title: '发起时间',
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 150,
      render: (v: string) => formatDateTime(v),
    },
    {
      title: '操作',
      key: 'actions',
      width: 70,
      render: (_: unknown, r: AdminCaseListItem) => (
        <Button type="link" size="small" style={{ padding: 0 }} onClick={() => navigate(`/admin/cases/${r.id}`)}>
          详情
        </Button>
      ),
    },
  ];

  return (
    <div>
      <PageHeader title="案件处理" />

      <Space wrap style={{ marginBottom: 12 }}>
        <Select
          placeholder="类型"
          allowClear
          value={kind}
          onChange={(v) => {
            setKind(v);
            setPage(0);
          }}
          options={Object.entries(CASE_KIND_META).map(([k, v]) => ({ value: k, label: v.label }))}
          style={{ width: 130 }}
        />
        <Select
          placeholder="状态"
          allowClear
          value={status}
          onChange={(v) => {
            setStatus(v);
            setPage(0);
          }}
          options={Object.entries(CASE_STATUS_META).map(([k, v]) => ({ value: k, label: v.label }))}
          style={{ width: 130 }}
        />
        <Select
          placeholder="理由"
          allowClear
          value={reasonType}
          onChange={(v) => {
            setReasonType(v);
            setPage(0);
          }}
          options={Object.entries(REASON_TYPE_META).map(([k, v]) => ({ value: k, label: v.label }))}
          style={{ width: 130 }}
        />
      </Space>

      {q.isLoading ? (
        <LoadingBlock tip="案件加载中" />
      ) : q.isError ? (
        <ErrorState message="案件加载失败" onRetry={() => void q.refetch()} />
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
          scroll={{ x: 1000 }}
        />
      )}
    </div>
  );
}
