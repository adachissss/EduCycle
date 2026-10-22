import { useQuery } from '@tanstack/react-query';
import { Alert, Card, Empty, Space, Tag, Typography } from 'antd';
import { ArrowLeftOutlined } from '@ant-design/icons';
import { Button } from 'antd';
import { useNavigate, useParams } from 'react-router-dom';
import { getCase, isApiError } from '@educycle/api';
import {
  CASE_KIND_META,
  CASE_STATUS_META,
  EvidenceList,
  LoadingBlock,
  ORDER_STAGE_META,
  PageHeader,
  REASON_TYPE_META,
  StatusTag,
  formatDateTime,
} from '@educycle/shared';

/**
 * 案件详情（08 §3.3）：学生端视角。
 * 权限外 → 空状态（后端 404）；不展示后台操作人/内部备注/AI 建议。
 */
export function CaseDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();

  const q = useQuery({
    queryKey: ['cases', 'detail', id],
    queryFn: () => getCase(id!),
    retry: false,
    enabled: !!id,
  });

  if (q.isLoading) return <LoadingBlock tip="案件加载中" />;
  if (q.isError || !q.data) {
    const notFound = isApiError(q.error) && q.error.code === 'NOT_FOUND';
    return (
      <div style={{ maxWidth: 880, margin: '0 auto', paddingTop: 60 }}>
        <Empty description={notFound ? '案件不存在或无权查看' : '案件加载失败，请重试'}>
          <Button type="primary" onClick={() => navigate('/cases')}>
            返回我的案件
          </Button>
        </Empty>
      </div>
    );
  }

  const c = q.data;
  const order = c.order;
  const terminal = c.status === 'RESOLVED' || c.status === 'DISMISSED';
  const disputeActive = c.kind === 'DISPUTE' && !terminal;

  return (
    <div style={{ maxWidth: 880, margin: '0 auto' }}>
      <PageHeader
        title={
          <Space size={8}>
            <Button type="text" icon={<ArrowLeftOutlined />} onClick={() => navigate('/cases')} style={{ padding: '0 4px' }} />
            案件详情
          </Space>
        }
        extra={
          <Space size={6} wrap>
            <StatusTag value={c.kind} meta={CASE_KIND_META} />
            <StatusTag value={c.status} meta={CASE_STATUS_META} />
          </Space>
        }
      >
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          案件 #{c.id} · 发起于 {formatDateTime(c.createdAt)}
        </Typography.Text>
      </PageHeader>

      <Space direction="vertical" size={12} style={{ width: '100%' }}>
        {disputeActive && (
          <Alert type="warning" showIcon message="订单存在争议标记，自动完成已暂停，待平台处理。" />
        )}

        <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>举报 / 纠纷信息</Typography.Text>}>
          <Space direction="vertical" size={8} style={{ width: '100%' }}>
            <div>
              <Typography.Text strong style={{ fontSize: 13 }}>
                {REASON_TYPE_META[c.reasonType]?.label ?? c.reasonType}
              </Typography.Text>
              {c.description && (
                <div style={{ marginTop: 4 }}>
                  <Typography.Text style={{ fontSize: 13 }}>{c.description}</Typography.Text>
                </div>
              )}
            </div>
            <div style={{ display: 'flex', gap: 24, flexWrap: 'wrap', fontSize: 13 }}>
              <span>
                <Typography.Text type="secondary" style={{ fontSize: 12, marginRight: 6 }}>
                  发起人
                </Typography.Text>
                {c.reporter?.nickname ?? '—'}
              </span>
              {c.targetUser && (
                <span>
                  <Typography.Text type="secondary" style={{ fontSize: 12, marginRight: 6 }}>
                    被举报人
                  </Typography.Text>
                  {c.targetUser.nickname}
                </span>
              )}
            </div>
          </Space>
        </Card>

        {order && (
          <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>关联订单</Typography.Text>}>
            <Space size={8} wrap>
              <Typography.Link onClick={() => navigate(`/orders/${order.id}`)} strong style={{ fontSize: 13 }}>
                {order.orderNo}
              </Typography.Link>
              <StatusTag value={order.stage} meta={ORDER_STAGE_META} />
            </Space>
          </Card>
        )}

        <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>证据</Typography.Text>}>
          {c.evidence.length === 0 ? (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              未提交证据
            </Typography.Text>
          ) : (
            <EvidenceList fileIds={c.evidence} namePrefix={`case-${c.id}`} />
          )}
        </Card>

        <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>处理结论</Typography.Text>}>
          {c.status === 'RESOLVED' && (
            <Space direction="vertical" size={4}>
              <Tag color="success">已处理</Tag>
              {c.result && <Typography.Text style={{ fontSize: 13 }}>{c.result}</Typography.Text>}
              {c.resolvedAt && (
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  处理时间 {formatDateTime(c.resolvedAt)}
                </Typography.Text>
              )}
            </Space>
          )}
          {c.status === 'DISMISSED' && (
            <Space direction="vertical" size={4}>
              <Tag>已驳回</Tag>
              {c.result && <Typography.Text style={{ fontSize: 13 }}>{c.result}</Typography.Text>}
              {c.resolvedAt && (
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  处理时间 {formatDateTime(c.resolvedAt)}
                </Typography.Text>
              )}
            </Space>
          )}
          {(c.status === 'OPEN' || c.status === 'PROCESSING') && (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              等待平台处理
            </Typography.Text>
          )}
          {terminal && (
            <div style={{ marginTop: 10, paddingTop: 10, borderTop: '1px solid #f0f0f0' }}>
              <Typography.Link onClick={() => navigate('/sanctions')} style={{ fontSize: 13 }}>
                对本次处理有异议？查看处罚与申诉 →
              </Typography.Link>
            </div>
          )}
        </Card>
      </Space>
    </div>
  );
}
