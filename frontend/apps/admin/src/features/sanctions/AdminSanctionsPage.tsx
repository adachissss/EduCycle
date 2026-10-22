import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Button, Select, Space, Table, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import { listAdminSanctions, liftSanction, listAdminUsers } from '@educycle/api';
import type { AdminSanctionListItem, AdminUserListUser } from '@educycle/api';
import {
  ErrorState,
  LoadingBlock,
  PageHeader,
  SANCTION_LEVEL_META,
  SANCTION_STATUS_META,
  SANCTION_TYPE_LABELS,
  StatusTag,
  formatDateTime,
  useReasonModal,
} from '@educycle/shared';

const PAGE_SIZE = 20;

/** 用户远程搜索（昵称/用户名，提交 userId 过滤）。 */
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
      style={{ width: 180 }}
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
 * 管理端处罚管理（08 §3.7）：状态/用户筛选 + 列表（L4 至人工解除）+ ACTIVE 提前解除。
 */
export function AdminSanctionsPage() {
  const navigate = useNavigate();
  const { message } = App.useApp();
  const qc = useQueryClient();
  const reasonModal = useReasonModal();

  const [status, setStatus] = useState<string | undefined>(undefined);
  const [userId, setUserId] = useState<string | undefined>(undefined);
  const [page, setPage] = useState(0);

  const q = useQuery({
    queryKey: ['admin', 'sanctions', { status, userId, page }],
    queryFn: () => listAdminSanctions({ status, userId, page, size: PAGE_SIZE }),
  });

  const liftMut = useMutation({
    mutationFn: (vars: { id: string; reason: string }) => liftSanction(vars.id, { reason: vars.reason }),
    onSuccess: () => {
      message.success('处罚已解除，账号状态将重算（如暂停恢复）');
      void qc.invalidateQueries({ queryKey: ['admin', 'sanctions'] });
    },
    onError: (err) => message.error(err instanceof Error ? err.message : '解除失败'),
  });

  const onLift = async (r: AdminSanctionListItem) => {
    const reason = await reasonModal.open({
      title: `提前解除处罚 · ${r.userName}`,
      content: (
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          解除后账号状态将重算（如暂停恢复）。
        </Typography.Text>
      ),
      okText: '确认解除',
      danger: true,
    });
    if (reason) {
      liftMut.mutate({ id: r.id, reason });
    }
  };

  const columns = [
    { title: 'ID', dataIndex: 'id', key: 'id', width: 60 },
    {
      title: '用户',
      dataIndex: 'userName',
      key: 'userName',
      width: 120,
      render: (v: string, r: AdminSanctionListItem) => (
        <Button type="link" size="small" style={{ padding: 0 }} onClick={() => navigate(`/admin/users/${r.userId}`)}>
          {v}
        </Button>
      ),
    },
    {
      title: '等级',
      dataIndex: 'level',
      key: 'level',
      width: 100,
      render: (v: string) => <StatusTag value={v} meta={SANCTION_LEVEL_META} />,
    },
    {
      title: '类型',
      dataIndex: 'type',
      key: 'type',
      width: 100,
      render: (v: string) => SANCTION_TYPE_LABELS[v] ?? v,
    },
    {
      title: '理由',
      dataIndex: 'reason',
      key: 'reason',
      ellipsis: true,
      render: (v: string) => (
        <Typography.Text style={{ fontSize: 12 }}>{v}</Typography.Text>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 90,
      render: (v: string) => <StatusTag value={v} meta={SANCTION_STATUS_META} />,
    },
    {
      title: '生效',
      dataIndex: 'effectiveAt',
      key: 'effectiveAt',
      width: 140,
      render: (v: string) => formatDateTime(v),
    },
    {
      title: '到期',
      dataIndex: 'expiresAt',
      key: 'expiresAt',
      width: 140,
      render: (v: string | null) => (v ? formatDateTime(v) : <Typography.Text type="secondary">至人工解除</Typography.Text>),
    },
    {
      title: '来源案件',
      dataIndex: 'caseId',
      key: 'caseId',
      width: 90,
      render: (v: string | null) =>
        v ? (
          <Button type="link" size="small" style={{ padding: 0 }} onClick={() => navigate(`/admin/cases/${v}`)}>
            #{v}
          </Button>
        ) : (
          '—'
        ),
    },
    {
      title: '操作',
      key: 'actions',
      width: 100,
      render: (_: unknown, r: AdminSanctionListItem) =>
        r.status === 'ACTIVE' ? (
          <Button size="small" danger loading={liftMut.isPending} onClick={() => void onLift(r)}>
            提前解除
          </Button>
        ) : (
          '—'
        ),
    },
  ];

  return (
    <div>
      <PageHeader title="处罚管理" />

      <Space wrap style={{ marginBottom: 12 }}>
        <Select
          placeholder="状态"
          allowClear
          value={status}
          onChange={(v) => {
            setStatus(v);
            setPage(0);
          }}
          options={Object.entries(SANCTION_STATUS_META).map(([k, v]) => ({ value: k, label: v.label }))}
          style={{ width: 130 }}
        />
        <UserSearchSelect value={userId} onChange={(v) => { setUserId(v); setPage(0); }} placeholder="用户" />
      </Space>

      {q.isLoading ? (
        <LoadingBlock tip="处罚加载中" />
      ) : q.isError ? (
        <ErrorState message="处罚加载失败" onRetry={() => void q.refetch()} />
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
      {reasonModal.node}
    </div>
  );
}
