import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  App,
  Button,
  Card,
  Dropdown,
  Form,
  Input,
  Modal,
  Select,
  Space,
  Table,
  Typography,
} from 'antd';
import type { MenuProps } from 'antd';
import { DownOutlined, PlusOutlined, SearchOutlined } from '@ant-design/icons';
import { useForm, useController } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { useNavigate } from 'react-router-dom';
import {
  changeAdminUserRole,
  changeAdminUserStatus,
  createAdminUser,
  issueUserRecovery,
  listAdminUsers,
  type AdminUserListUser,
  type ApiError,
  type AuthStatus,
  type Page,
  type Role,
} from '@educycle/api';
import {
  ACCOUNT_STATUS_META,
  AUTH_STATUS_META,
  ErrorState,
  LoadingBlock,
  PageHeader,
  ROLE_META,
  StatusTag,
  useErrorHandler,
  useReasonModal,
  formatDateTime,
  copyText,
  useRhfInput,
} from '@educycle/shared';
import { useSession } from '../../../store/session';

const createSchema = z.object({
  username: z
    .string()
    .min(3, '用户名至少 3 位')
    .max(32, '用户名至多 32 位')
    .regex(/^[a-zA-Z0-9_]+$/, '用户名只能包含字母、数字、下划线'),
  password: z.string().min(8, '密码至少 8 位').max(64, '密码至多 64 位'),
  nickname: z.string().min(1, '请输入昵称').max(32, '昵称至多 32 位'),
  role: z.enum(['REVIEWER', 'ADMIN']),
});

type CreateValues = z.infer<typeof createSchema>;

/**
 * 用户管理列表（02 §3.2，仅 ADMIN）：
 * 搜索/角色/认证状态筛选 + 创建账号 + 行操作（详情/改角色/停用启用/恢复凭证）。
 * “不能修改自己、最后一个 ADMIN 不可降级”由后端保护，错误以 toast 展示并刷新。
 */
export function UsersPage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { message, modal } = App.useApp();
  const me = useSession((s) => s.user);
  const handleApiError = useErrorHandler({});
  const reasonModal = useReasonModal();

  const [keyword, setKeyword] = useState('');
  const [search, setSearch] = useState('');
  const [role, setRole] = useState<Role | undefined>(undefined);
  const [authStatus, setAuthStatus] = useState<AuthStatus | undefined>(undefined);
  const [page, setPage] = useState(0);
  const size = 20;

  const [createOpen, setCreateOpen] = useState(false);
  const [recovery, setRecovery] = useState<{ userId: string; credential: string; expiresAt: string } | null>(null);

  const { data, isLoading, isError, error, refetch } = useQuery<Page<AdminUserListUser>, ApiError>({
    queryKey: ['admin', 'users', { keyword: search, role, authStatus, page, size }],
    queryFn: () =>
      listAdminUsers({ keyword: search || undefined, role, authStatus, page, size }),
  });

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'users'] });
  };

  // —— 创建账号 ——
  const {
    control,
    handleSubmit,
    reset,
    formState: { errors, isSubmitting },
  } = useForm<CreateValues>({
    resolver: zodResolver(createSchema),
    defaultValues: { username: '', password: '', nickname: '', role: 'REVIEWER' },
  });
  const username = useRhfInput(control, 'username');
  const password = useRhfInput(control, 'password');
  const nickname = useRhfInput(control, 'nickname');
  const roleField = useController({ control, name: 'role' });

  const onCreate = async (values: CreateValues) => {
    try {
      await createAdminUser(values);
      message.success(`账号 ${values.username} 创建成功`);
      setCreateOpen(false);
      reset();
      invalidate();
    } catch (err) {
      handleApiError(err);
    }
  };

  // —— 行操作 ——
  const changeRole = async (user: AdminUserListUser) => {
    const options: Array<{ label: string; value: 'REVIEWER' | 'ADMIN' }> = [
      { label: '审核员（REVIEWER）', value: 'REVIEWER' },
      { label: '管理员（ADMIN）', value: 'ADMIN' },
    ];
    const res = await new Promise<string | null>((resolve) => {
      let picked: string | null = user.role === 'ADMIN' ? 'ADMIN' : 'REVIEWER';
      modal.confirm({
        title: `修改角色：${user.username}`,
        content: (
          <Select
            defaultValue={picked}
            style={{ width: '100%', marginTop: 8 }}
            options={options}
            onChange={(v) => (picked = v)}
          />
        ),
        okText: '确定',
        onOk: () => resolve(picked),
        onCancel: () => resolve(null),
      });
    });
    if (!res) return;
    try {
      await changeAdminUserRole(user.id, res as 'REVIEWER' | 'ADMIN');
      message.success('角色已更新');
      invalidate();
    } catch (err) {
      handleApiError(err);
      invalidate();
    }
  };

  const changeStatus = async (user: AdminUserListUser) => {
    const toDisabled = user.accountStatus === 'ACTIVE';
    setStatusPick(null);
    const reason = await reasonModal.open({
      title: toDisabled ? `停用账号：${user.username}` : `调整账号状态：${user.username}`,
      content: (
        <Space direction="vertical" style={{ width: '100%', marginBottom: 12 }}>
          <Typography.Text type="secondary">
            停用后立即生效；选择“已停用”时将吊销其全部刷新令牌。
          </Typography.Text>
          <StatusSelect
            value={user.accountStatus}
            onChange={(v) => setStatusPick(v)}
          />
        </Space>
      ),
      danger: toDisabled,
      okText: '确定',
    });
    if (!reason) return;
    try {
      await changeAdminUserStatus(user.id, statusPick ?? user.accountStatus, reason);
      message.success('账号状态已更新');
      invalidate();
    } catch (err) {
      handleApiError(err);
      invalidate();
    }
  };

  const [statusPick, setStatusPick] = useState<'ACTIVE' | 'SUSPENDED' | 'DISABLED' | null>(null);

  const issueRecovery = async (user: AdminUserListUser) => {
    try {
      const res = await issueUserRecovery(user.id);
      setRecovery({ userId: user.id, credential: res.credential, expiresAt: res.expiresAt });
    } catch (err) {
      handleApiError(err);
    }
  };

  const rowMenu = (user: AdminUserListUser): MenuProps['items'] => {
    const isSelf = me?.id === user.id;
    const isBackend = user.role !== 'STUDENT';
    return [
      { key: 'detail', label: '详情', disabled: false },
      { type: 'divider' },
      { key: 'role', label: '修改角色', disabled: !isBackend || isSelf },
      { key: 'status', label: user.accountStatus === 'ACTIVE' ? '停用' : '调整状态', disabled: isSelf },
      { key: 'recovery', label: '恢复凭证', disabled: isSelf },
    ];
  };

  const onMenuClick = (user: AdminUserListUser) => (info: { key: string }) => {
    if (info.key === 'detail') navigate(`/admin/users/${user.id}`);
    if (info.key === 'role') void changeRole(user);
    if (info.key === 'status') void changeStatus(user);
    if (info.key === 'recovery') void issueRecovery(user);
  };

  const columns = [
    { title: 'ID', dataIndex: 'id', width: 72, render: (v: string) => <Typography.Text type="secondary">{v}</Typography.Text> },
    { title: '用户名', dataIndex: 'username', width: 140 },
    { title: '昵称', dataIndex: 'nickname', width: 140 },
    {
      title: '角色',
      dataIndex: 'role',
      width: 96,
      render: (r: Role) => <StatusTag value={r} meta={ROLE_META} />,
    },
    {
      title: '认证状态',
      dataIndex: 'authStatus',
      width: 100,
      render: (s: AuthStatus) => <StatusTag value={s} meta={AUTH_STATUS_META} />,
    },
    {
      title: '账号状态',
      dataIndex: 'accountStatus',
      width: 100,
      render: (s: string) => <StatusTag value={s} meta={ACCOUNT_STATUS_META} />,
    },
    { title: '最近登录', dataIndex: 'lastLoginAt', width: 150, render: (v: string | null) => formatDateTime(v) },
    { title: '创建时间', dataIndex: 'createdAt', width: 150, render: (v: string) => formatDateTime(v) },
    {
      title: '操作',
      key: 'ops',
      width: 110,
      fixed: 'right' as const,
      render: (_: unknown, user: AdminUserListUser) => (
        <Dropdown menu={{ items: rowMenu(user), onClick: onMenuClick(user) }} trigger={['click']}>
          <Button size="small">
            操作 <DownOutlined />
          </Button>
        </Dropdown>
      ),
    },
  ];

  return (
    <div>
      <PageHeader
        title="用户管理"
        extra={
          <Button type="primary" icon={<PlusOutlined />} onClick={() => setCreateOpen(true)}>
            创建账号
          </Button>
        }
      />
      <Card size="small">
        <Space style={{ marginBottom: 12 }} wrap>
          <Input
            allowClear
            placeholder="用户名 / 昵称"
            prefix={<SearchOutlined />}
            style={{ width: 220 }}
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            onPressEnter={() => {
              setSearch(keyword.trim());
              setPage(0);
            }}
          />
          <Button type="primary" onClick={() => { setSearch(keyword.trim()); setPage(0); }}>
            查询
          </Button>
          <Select
            allowClear
            placeholder="角色"
            style={{ width: 140 }}
            value={role}
            onChange={(v) => { setRole(v); setPage(0); }}
            options={[
              { label: '学生', value: 'STUDENT' },
              { label: '审核员', value: 'REVIEWER' },
              { label: '管理员', value: 'ADMIN' },
            ]}
          />
          <Select
            allowClear
            placeholder="认证状态"
            style={{ width: 140 }}
            value={authStatus}
            onChange={(v) => { setAuthStatus(v); setPage(0); }}
            options={Object.entries(AUTH_STATUS_META).map(([k, m]) => ({ label: m.label, value: k }))}
          />
        </Space>
        {isLoading ? (
          <LoadingBlock />
        ) : isError ? (
          <ErrorState
            message={error?.message ?? '加载失败'}
            traceId={error?.traceId}
            onRetry={() => void refetch()}
          />
        ) : (
          <Table
            rowKey="id"
            size="small"
            columns={columns}
            dataSource={data?.items ?? []}
            scroll={{ x: 1080 }}
            pagination={{
              current: page + 1,
              pageSize: size,
              total: data?.total ?? 0,
              showTotal: (t) => `共 ${t} 条`,
              onChange: (p) => setPage(p - 1),
            }}
          />
        )}
      </Card>

      {/* 创建账号 */}
      <Modal
        title="创建后台账号"
        open={createOpen}
        onCancel={() => setCreateOpen(false)}
        onOk={() => void handleSubmit(onCreate)()}
        confirmLoading={isSubmitting}
        okText="创建"
        destroyOnClose
      >
        <Form layout="vertical" requiredMark={false} style={{ marginTop: 8 }}>
          <Form.Item label="用户名" validateStatus={errors.username ? 'error' : undefined} help={errors.username?.message}>
            <Input placeholder="3–32 位字母、数字、下划线" {...username} />
          </Form.Item>
          <Form.Item
            label="密码"
            validateStatus={errors.password ? 'error' : undefined}
            help={errors.password?.message ?? '仅此一次可见，提交后不可再查'}
          >
            <Input.Password placeholder="8–64 位" {...password} autoComplete="new-password" />
          </Form.Item>
          <Form.Item label="昵称" validateStatus={errors.nickname ? 'error' : undefined} help={errors.nickname?.message}>
            <Input placeholder="1–32 位" {...nickname} />
          </Form.Item>
          <Form.Item label="角色" validateStatus={errors.role ? 'error' : undefined} help={errors.role?.message}>
            <Select value={roleField.field.value} onChange={(v) => roleField.field.onChange(v)} options={[{ label: '审核员（REVIEWER）', value: 'REVIEWER' }, { label: '管理员（ADMIN）', value: 'ADMIN' }]} />
          </Form.Item>
        </Form>
      </Modal>

      {/* 恢复凭证：一次性展示（关闭后不再从页面读取） */}
      <Modal
        title="密码恢复凭证"
        open={recovery !== null}
        onCancel={() => setRecovery(null)}
        footer={[
          <Button key="close" type="primary" onClick={() => setRecovery(null)}>
            我已复制
          </Button>,
        ]}
        destroyOnClose
      >
        {recovery && (
          <Space direction="vertical" style={{ width: '100%' }}>
            <Typography.Text type="warning">凭证仅本次可见，请立即复制并线下发给用户。</Typography.Text>
            <Input.TextArea readOnly autoSize={{ minRows: 2, maxRows: 3 }} value={recovery.credential} onFocus={(e) => e.target.select()} />
            <Button
              size="small"
              icon={<SearchOutlined />}
              onClick={async () => {
                try {
                  await copyText(recovery.credential);
                  message.success('已复制');
                } catch {
                  message.warning('复制失败，请选中上方凭证手动复制');
                }
              }}
            >
              复制凭证
            </Button>
            <Typography.Text type="secondary">过期时间：{formatDateTime(recovery.expiresAt)}</Typography.Text>
          </Space>
        )}
      </Modal>

      {reasonModal.node}
    </div>
  );
}

/** 状态选择（ReasonModal 内使用）。 */
function StatusSelect({
  value,
  onChange,
}: {
  value: 'ACTIVE' | 'SUSPENDED' | 'DISABLED';
  onChange: (v: 'ACTIVE' | 'SUSPENDED' | 'DISABLED') => void;
}) {
  return (
    <Select
      defaultValue={value}
      style={{ width: '100%' }}
      onChange={onChange}
      options={Object.entries(ACCOUNT_STATUS_META).map(([k, m]) => ({ label: m.label, value: k }))}
    />
  );
}
