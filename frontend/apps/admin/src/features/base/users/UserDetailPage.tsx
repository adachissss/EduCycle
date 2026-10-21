import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  App,
  Button,
  Card,
  Descriptions,
  Dropdown,
  Empty,
  Input,
  Modal,
  Select,
  Space,
  Table,
  Tag,
  Tooltip,
  Typography,
} from 'antd';
import type { MenuProps } from 'antd';
import { DownOutlined } from '@ant-design/icons';
import { useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import {
  changeAdminUserRole,
  changeAdminUserStatus,
  getAdminUser,
  issueUserRecovery,
  type AdminUserDetail,
  type ApiError,
} from '@educycle/api';
import {
  ACCOUNT_STATUS_META,
  AUTH_STATUS_META,
  ErrorState,
  LoadingBlock,
  PageHeader,
  ROLE_META,
  SANCTION_LEVEL_LABELS,
  SANCTION_TYPE_LABELS,
  StatusTag,
  formatDateTime,
  useErrorHandler,
  useReasonModal,
} from '@educycle/shared';
import { useSession } from '../../../store/session';

/**
 * 用户详情（02 §3.3，仅 ADMIN）：
 * 基本信息 / 认证记录 / 生效处罚 / 统计；操作区与列表行操作一致（不能操作自己）。
 */
export function UserDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { message, modal } = App.useApp();
  const me = useSession((s) => s.user);
  const handleApiError = useErrorHandler({});
  const reasonModal = useReasonModal();
  const [statusPick, setStatusPick] = useState<'ACTIVE' | 'SUSPENDED' | 'DISABLED' | null>(null);
  const [recovery, setRecovery] = useState<{ credential: string; expiresAt: string } | null>(null);

  const { data, isLoading, isError, error, refetch } = useQuery<AdminUserDetail, ApiError>({
    queryKey: ['admin', 'users', 'detail', id],
    queryFn: () => getAdminUser(id!),
    enabled: !!id,
  });

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'users'] });
  };

  if (isLoading) return <LoadingBlock />;
  if (isError) {
    return (
      <ErrorState
        message={error?.message ?? '加载失败'}
        traceId={error?.traceId}
        onRetry={() => void refetch()}
      />
    );
  }

  const detail = data as AdminUserDetail;
  const user = detail.user;
  const isSelf = me?.id === user.id;

  const changeRole = async () => {
    const res = await new Promise<string | null>((resolve) => {
      let picked: string | null = user.role === 'ADMIN' ? 'ADMIN' : 'REVIEWER';
      modal.confirm({
        title: `修改角色：${user.username}`,
        content: (
          <Select
            defaultValue={picked}
            style={{ width: '100%', marginTop: 8 }}
            options={[
              { label: '审核员（REVIEWER）', value: 'REVIEWER' },
              { label: '管理员（ADMIN）', value: 'ADMIN' },
            ]}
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
      void refetch();
    } catch (err) {
      handleApiError(err);
      void refetch();
    }
  };

  const changeStatus = async () => {
    setStatusPick(null);
    const reason = await reasonModal.open({
      title: `调整账号状态：${user.username}`,
      content: (
        <Space direction="vertical" style={{ width: '100%', marginBottom: 12 }}>
          <Typography.Text type="secondary">
            停用后立即生效并吊销其全部刷新令牌。
          </Typography.Text>
          <Select
            defaultValue={user.accountStatus}
            style={{ width: '100%' }}
            onChange={(v) => setStatusPick(v as 'ACTIVE' | 'SUSPENDED' | 'DISABLED')}
            options={Object.entries(ACCOUNT_STATUS_META).map(([k, m]) => ({ label: m.label, value: k }))}
          />
        </Space>
      ),
      danger: user.accountStatus === 'ACTIVE',
      okText: '确定',
    });
    if (!reason) return;
    try {
      await changeAdminUserStatus(user.id, statusPick ?? user.accountStatus, reason);
      message.success('账号状态已更新');
      invalidate();
      void refetch();
    } catch (err) {
      handleApiError(err);
      void refetch();
    }
  };

  const issueRecovery = async () => {
    try {
      const res = await issueUserRecovery(user.id);
      setRecovery({ credential: res.credential, expiresAt: res.expiresAt });
    } catch (err) {
      handleApiError(err);
    }
  };

  const menuItems: MenuProps['items'] = [
    { key: 'role', label: '修改角色', disabled: isSelf },
    { key: 'status', label: user.accountStatus === 'ACTIVE' ? '停用' : '调整状态', disabled: isSelf },
    { key: 'recovery', label: '恢复凭证', disabled: isSelf },
  ];

  return (
    <div>
      <PageHeader
        title={
          <Space>
            <Button size="small" onClick={() => navigate('/admin/users')}>
              返回
            </Button>
            {user.username}
          </Space>
        }
        extra={
          <Tooltip title={isSelf ? '不能操作自己' : undefined}>
            <Button size="small" disabled={isSelf}>
              操作 <DownOutlined />
            </Button>
          </Tooltip>
        }
      />
      <div style={{ marginBottom: 16 }}>
        <Dropdown
          menu={{
            items: menuItems,
            onClick: ({ key }) => {
              if (key === 'role') void changeRole();
              if (key === 'status') void changeStatus();
              if (key === 'recovery') void issueRecovery();
            },
          }}
          trigger={['click']}
          disabled={isSelf}
        >
          <Button size="small" disabled={isSelf}>
            操作 <DownOutlined />
          </Button>
        </Dropdown>
        {isSelf && <Typography.Text type="secondary" style={{ marginLeft: 8 }}>不能操作自己</Typography.Text>}
      </div>

      <Space direction="vertical" size={12} style={{ width: '100%' }}>
        <Card title="基本信息" size="small">
          <Descriptions column={2} size="small">
            <Descriptions.Item label="ID">{user.id}</Descriptions.Item>
            <Descriptions.Item label="用户名">{user.username}</Descriptions.Item>
            <Descriptions.Item label="昵称">{user.nickname}</Descriptions.Item>
            <Descriptions.Item label="角色">
              <StatusTag value={user.role} meta={ROLE_META} />
            </Descriptions.Item>
            <Descriptions.Item label="认证状态">
              <StatusTag value={user.authStatus} meta={AUTH_STATUS_META} />
            </Descriptions.Item>
            <Descriptions.Item label="账号状态">
              <StatusTag value={user.accountStatus} meta={ACCOUNT_STATUS_META} />
            </Descriptions.Item>
            <Descriptions.Item label="创建时间">{formatDateTime(user.createdAt)}</Descriptions.Item>
            <Descriptions.Item label="最近登录">{formatDateTime(user.lastLoginAt)}</Descriptions.Item>
          </Descriptions>
        </Card>

        <Card title="认证记录" size="small">
          {detail.verification.status === 'UNVERIFIED' ? (
            <Empty description="暂无认证记录" image={Empty.PRESENTED_IMAGE_SIMPLE} />
          ) : (
            <Descriptions column={2} size="small">
              <Descriptions.Item label="状态">
                <StatusTag value={detail.verification.status} meta={AUTH_STATUS_META} />
              </Descriptions.Item>
              <Descriptions.Item label="姓名">{detail.verification.fullName ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="学号">{detail.verification.studentNoMasked ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="提交时间">{formatDateTime(detail.verification.submittedAt)}</Descriptions.Item>
              {detail.verification.reason && (
                <Descriptions.Item label="驳回原因" span={2}>
                  {detail.verification.reason}
                </Descriptions.Item>
              )}
              {detail.verification.reviewedAt && (
                <Descriptions.Item label="审核时间" span={2}>
                  {formatDateTime(detail.verification.reviewedAt)}
                </Descriptions.Item>
              )}
            </Descriptions>
          )}
        </Card>

        <Card title="生效处罚" size="small">
          {detail.activeSanctions.length === 0 ? (
            <Empty description="暂无生效处罚" image={Empty.PRESENTED_IMAGE_SIMPLE} />
          ) : (
            <Table
              rowKey={(_, i) => String(i)}
              size="small"
              pagination={false}
              dataSource={detail.activeSanctions}
              columns={[
                {
                  title: '级别',
                  dataIndex: 'level',
                  width: 110,
                  render: (v: string) => <Tag>{SANCTION_LEVEL_LABELS[v] ?? v}</Tag>,
                },
                {
                  title: '类型',
                  dataIndex: 'code',
                  width: 140,
                  render: (v: string) => SANCTION_TYPE_LABELS[v] ?? v,
                },
                { title: '说明', dataIndex: 'summary' },
                { title: '生效时间', dataIndex: 'startedAt', width: 150, render: (v: string) => formatDateTime(v) },
                { title: '到期时间', dataIndex: 'expiresAt', width: 150, render: (v: string | null) => formatDateTime(v) },
              ]}
            />
          )}
        </Card>

        <Card title="统计" size="small">
          <Descriptions column={2} size="small">
            <Descriptions.Item label="商品数">{detail.stats.items}</Descriptions.Item>
            <Descriptions.Item label="订单数">{detail.stats.orders}</Descriptions.Item>
          </Descriptions>
        </Card>
      </Space>

      {/* 恢复凭证：一次性展示 */}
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
            <Typography.Text type="secondary">过期时间：{formatDateTime(recovery.expiresAt)}</Typography.Text>
          </Space>
        )}
      </Modal>

      {reasonModal.node}
    </div>
  );
}
