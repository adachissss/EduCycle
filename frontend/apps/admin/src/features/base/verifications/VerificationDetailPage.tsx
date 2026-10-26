import { useQueries, useQueryClient } from '@tanstack/react-query';
import {
  App,
  Button,
  Card,
  Descriptions,
  Space,
  Typography,
} from 'antd';
import { useNavigate, useParams } from 'react-router-dom';
import {
  approveVerification,
  listAdminVerifications,
  rejectVerification,
  type AdminVerificationItem,
  type VerificationStatus,
} from '@educycle/api';
import {
  VERIFICATION_STATUS_META,
  ErrorState,
  FileImage,
  LoadingBlock,
  PageHeader,
  StatusTag,
  formatDateTime,
  useErrorHandler,
  useReasonModal,
} from '@educycle/shared';

/**
 * 认证审核详情（02 §3.5）：
 * 数据取自列表接口（按 status 过滤后按 id 查找，不单独调详情接口）+ 证明图预览；
 * 通过/驳回规则同列表行操作；status ≠ PENDING 时操作按钮禁用。
 */
export function VerificationDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { message, modal } = App.useApp();
  const handleApiError = useErrorHandler({});
  const reasonModal = useReasonModal();

  // 列表无状态时并行查三种状态（每页 100 条内按 id 查找）
  const statuses: VerificationStatus[] = ['PENDING', 'APPROVED', 'REJECTED'];
  const results = useQueries({
    queries: statuses.map((s) => ({
      queryKey: ['admin', 'verifications', { status: s, page: 0, size: 100 }],
      queryFn: () => listAdminVerifications({ status: s, page: 0, size: 100 }),
    })),
  });

  const loading = results.some((r) => r.isLoading);
  const failed = results.every((r) => r.isError);
  const item: AdminVerificationItem | undefined = results
    .map((r) => r.data?.items.find((x) => x.id === id))
    .find((x) => x !== undefined);
  const status: VerificationStatus | null = item
    ? statuses[results.findIndex((r) => r.data?.items.some((x) => x.id === id))]
    : null;

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'verifications'] });
  };

  if (loading) return <LoadingBlock />;
  if (failed || !item || !status) {
    return (
      <div>
        <PageHeader title="认证审核详情" extra={<Button onClick={() => navigate('/admin/verifications')}>返回</Button>} />
        <ErrorState message="未找到该认证记录（可能已被审核且不在当前页）" />
      </div>
    );
  }

  const doApprove = async () => {
    const ok = await new Promise<boolean>((resolve) => {
      modal.confirm({
        title: '通过认证',
        content: `通过 ${item.username} 的校园认证？通过后将通知用户并记审计。`,
        okText: '通过',
        onOk: () => resolve(true),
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

  const doReject = async () => {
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

  const pending = status === 'PENDING';

  return (
    <div style={{ maxWidth: 860 }}>
      <PageHeader
        title="认证审核详情"
        extra={
          <Space>
            <Button onClick={() => navigate('/admin/verifications')}>返回</Button>
            <Button type="primary" ghost disabled={!pending} onClick={() => void doApprove()}>
              通过
            </Button>
            <Button danger ghost disabled={!pending} onClick={() => void doReject()}>
              驳回
            </Button>
          </Space>
        }
      />
      <Space direction="vertical" size={12} style={{ width: '100%' }}>
        <Card title="用户信息" size="small">
          <Descriptions column={2} size="small">
            <Descriptions.Item label="用户名">{item.username}</Descriptions.Item>
            <Descriptions.Item label="昵称">{item.nickname}</Descriptions.Item>
            <Descriptions.Item label="姓名">{item.fullName}</Descriptions.Item>
            <Descriptions.Item label="学号">{item.studentNo}</Descriptions.Item>
            <Descriptions.Item label="提交时间">{formatDateTime(item.submittedAt)}</Descriptions.Item>
            <Descriptions.Item label="状态">
              <StatusTag value={status} meta={VERIFICATION_STATUS_META} />
            </Descriptions.Item>
          </Descriptions>
        </Card>

        <Card title="证明材料" size="small">
          <FileImage fileId={item.proofFileId} width={220} height={220} alt="认证证明" />
          <div style={{ marginTop: 8 }}>
            <Typography.Text type="secondary">
              材料范围：学生证 / 校园卡 / 学信网学籍证明截图。点击放大预览；查看由后端记审计。
            </Typography.Text>
          </div>
        </Card>
      </Space>
      {reasonModal.node}
    </div>
  );
}
