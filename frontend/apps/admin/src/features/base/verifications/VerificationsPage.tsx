import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  App,
  Button,
  Card,
  Select,
  Space,
  Table,
  Typography,
} from 'antd';
import { useNavigate } from 'react-router-dom';
import {
  approveVerification,
  listAdminVerifications,
  rejectVerification,
  type AdminVerificationItem,
  type VerificationStatus,
} from '@educycle/api';
import {
  LoadingBlock,
  PageHeader,
  StatusTag,
  VERIFICATION_STATUS_META,
  formatDateTime,
  useErrorHandler,
  useReasonModal,
} from '@educycle/shared';

/**
 * 认证审核列表（02 §3.4，REVIEWER / ADMIN）：
 * 默认 PENDING；通过（确认）/ 驳回（必填原因）/ 详情；
 * 成功后刷新缓存并 toast（含通知已发送语义）；学号冲突 → toast + 刷新。
 */
export function VerificationsPage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { message, modal } = App.useApp();
  const handleApiError = useErrorHandler({});
  const reasonModal = useReasonModal();

  const [status, setStatus] = useState<VerificationStatus>('PENDING');
  const [page, setPage] = useState(0);
  const size = 20;

  const { data, isLoading } = useQuery({
    queryKey: ['admin', 'verifications', { status, page, size }],
    queryFn: () => listAdminVerifications({ status, page, size }),
  });

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'verifications'] });
  };

  const doApprove = async (item: AdminVerificationItem) => {
    const ok = await new Promise<boolean>((resolve) => {
      modal.confirm({
        title: '通过认证',
        content: `通过 ${item.username} 的校园认证？通过后将通知用户并记审计。`,
        okText: '通过',
        onOk: () => {
          resolve(true);
        },
        onCancel: () => resolve(false),
      });
    });
    if (!ok) return;
    try {
      await approveVerification(item.id);
      message.success('已通过，已通知用户');
      invalidate();
    } catch (err) {
      handleApiError(err);
      invalidate();
    }
  };

  const doReject = async (item: AdminVerificationItem) => {
    const reason = await reasonModal.open({
      title: `驳回认证：${item.username}`,
      danger: true,
      okText: '驳回',
    });
    if (!reason) return;
    try {
      await rejectVerification(item.id, reason);
      message.success('已驳回，已通知用户');
      invalidate();
    } catch (err) {
      handleApiError(err);
      invalidate();
    }
  };

  const columns = [
    { title: 'ID', dataIndex: 'id', width: 72, render: (v: string) => <Typography.Text type="secondary">{v}</Typography.Text> },
    { title: '用户名', dataIndex: 'username', width: 140 },
    { title: '昵称', dataIndex: 'nickname', width: 140 },
    { title: '姓名', dataIndex: 'fullName', width: 120 },
    { title: '学号', dataIndex: 'studentNo', width: 160 },
    { title: '提交时间', dataIndex: 'submittedAt', width: 160, render: (v: string) => formatDateTime(v) },
    {
      title: '状态',
      key: 'status',
      width: 100,
      render: () => <StatusTag value={status} meta={VERIFICATION_STATUS_META} />,
    },
    {
      title: '操作',
      key: 'ops',
      width: 200,
      fixed: 'right' as const,
      render: (_: unknown, item: AdminVerificationItem) => (
        <Space size={4}>
          {status === 'PENDING' && (
            <>
              <Button size="small" type="primary" ghost onClick={() => void doApprove(item)}>
                通过
              </Button>
              <Button size="small" danger ghost onClick={() => void doReject(item)}>
                驳回
              </Button>
            </>
          )}
          <Button size="small" onClick={() => navigate(`/admin/verifications/${item.id}`)}>
            详情
          </Button>
        </Space>
      ),
    },
  ];

  return (
    <div>
      <PageHeader title="认证审核" />
      <Card size="small">
        <Space style={{ marginBottom: 12 }}>
          <Select
            value={status}
            style={{ width: 160 }}
            onChange={(v) => {
              setStatus(v);
              setPage(0);
            }}
            options={[
              { label: '待审核', value: 'PENDING' },
              { label: '已通过', value: 'APPROVED' },
              { label: '已驳回', value: 'REJECTED' },
            ]}
          />
        </Space>
        {isLoading ? (
          <LoadingBlock />
        ) : (
          <Table
            rowKey="id"
            size="small"
            columns={columns}
            dataSource={data?.items ?? []}
            scroll={{ x: 1000 }}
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
      {reasonModal.node}
    </div>
  );
}
