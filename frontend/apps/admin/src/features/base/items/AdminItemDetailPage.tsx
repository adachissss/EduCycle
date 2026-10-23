import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  App,
  Alert,
  Button,
  Card,
  Descriptions,
  Image,
  Space,
  Spin,
  Tabs,
  Tag,
  Typography,
} from 'antd';
import { useNavigate, useParams } from 'react-router-dom';
import type { AdminItemDetail } from '@educycle/api';
import {
  approveAdminItem,
  getAdminItem,
  listAdminCategories,
  rejectAdminItem,
  takedownAdminItem,
} from '@educycle/api';
import {
  AiContentReviewBlock,
  CONDITION_GRADE_META,
  EmptyState,
  ITEM_AVAILABILITY_META,
  ITEM_REVIEW_STATUS_META,
  LoadingBlock,
  PageHeader,
  StatusTag,
  UserCard,
  formatCentsYuan,
  formatDateTime,
  useErrorHandler,
  useFileUrl,
  useReasonModal,
} from '@educycle/shared';

/**
 * 后台商品详情（04 §3.5.2）：Tabs 商品信息/物主/审核信息/AI 建议（12 §3.6 CONTENT_REVIEW）。
 * PENDING 可通过/驳回，APPROVED 可违规下架（均必填原因弹窗，下架占用中 CONFLICT → toast）。
 */
export function AdminItemDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { message } = App.useApp();
  const handleApiError = useErrorHandler({});
  const reasonModal = useReasonModal();

  const itemQ = useQuery({
    queryKey: ['admin', 'items', 'detail', id],
    queryFn: () => getAdminItem(id!),
    enabled: !!id,
  });
  const categoriesQ = useQuery({ queryKey: ['admin', 'categories'], queryFn: listAdminCategories });

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'items'] });
  };

  const doApprove = async () => {
    try {
      await approveAdminItem(id!);
      message.success('已通过，已通知物主');
      invalidate();
    } catch (err) {
      handleApiError(err);
      invalidate();
    }
  };

  const doReject = async () => {
    const reason = await reasonModal.open({
      title: '驳回商品',
      danger: true,
      okText: '驳回',
    });
    if (!reason) return;
    try {
      await rejectAdminItem(id!, reason);
      message.success('已驳回并下架，已通知物主');
      invalidate();
    } catch (err) {
      handleApiError(err);
      invalidate();
    }
  };

  const doTakedown = async () => {
    const reason = await reasonModal.open({
      title: '违规下架',
      danger: true,
      okText: '下架',
    });
    if (!reason) return;
    try {
      await takedownAdminItem(id!, reason);
      message.success('已下架，已通知物主');
      invalidate();
    } catch (err) {
      handleApiError(err);
      invalidate();
    }
  };

  if (itemQ.isLoading) return <LoadingBlock />;
  if (itemQ.isError || !itemQ.data) {
    return (
      <div>
        <PageHeader title="商品详情" />
        <Card size="small">
          <EmptyState description="商品不存在或已删除" />
        </Card>
      </div>
    );
  }
  const item = itemQ.data;
  const category = categoriesQ.data?.find((c) => c.id === item.categoryId);
  const attrLabels = new Map((category?.attributeSchema ?? []).map((a) => [a.key, a.label]));

  const infoTab = (
    <Descriptions
      column={2}
      size="small"
      items={[
        { key: 'cat', label: '品类', children: item.categoryName },
        {
          key: 'cond',
          label: '成色',
          children: <StatusTag value={item.conditionGrade} meta={CONDITION_GRADE_META} />,
        },
        {
          key: 'avail',
          label: '可用状态',
          children: <StatusTag value={item.availability} meta={ITEM_AVAILABILITY_META} />,
        },
        {
          key: 'published',
          label: '发布时间',
          children: item.publishedAt ? formatDateTime(item.publishedAt) : '—（未通过）',
        },
        { key: 'sale', label: '出售', children: item.forSale ? formatCentsYuan(item.salePriceCents) : '—' },
        {
          key: 'rent',
          label: '日租',
          children: item.forRent ? `${formatCentsYuan(item.dailyRentCents)}/天` : '—',
        },
        { key: 'deposit', label: '押金', children: item.forRent ? formatCentsYuan(item.depositCents) : '—' },
        {
          key: 'days',
          label: '租期',
          children: item.forRent ? `${item.minRentDays ?? '—'} ~ ${item.maxRentDays ?? '—'} 天` : '—',
        },
      ]}
    />
  );

  const ownerTab = (
    <Space direction="vertical" style={{ width: '100%' }} size={16}>
      <UserCard owner={item.owner} />
      <Descriptions
        column={1}
        size="small"
        items={[
          { key: 'username', label: '用户名', children: item.ownerUsername },
        ]}
      />
    </Space>
  );

  const reviewTab = (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Descriptions
        column={1}
        size="small"
        items={[
          {
            key: 'status',
            label: '审核状态',
            children: <StatusTag value={item.reviewStatus} meta={ITEM_REVIEW_STATUS_META} />,
          },
          {
            key: 'reason',
            label: '驳回原因',
            children: item.reviewStatus === 'REJECTED' ? item.reviewReason || '—' : '—',
          },
          { key: 'by', label: '审核人 ID', children: item.reviewedBy ?? '—' },
          {
            key: 'at',
            label: '审核时间',
            children: item.reviewedAt ? formatDateTime(item.reviewedAt) : '—',
          },
        ]}
      />
      {item.reviewStatus === 'PENDING' && (
        <Space>
          <Button type="primary" onClick={() => void doApprove()}>
            通过
          </Button>
          <Button danger onClick={() => void doReject()}>
            驳回
          </Button>
        </Space>
      )}
      {item.reviewStatus === 'APPROVED' && item.availability !== 'SOLD' && (
        <Button danger onClick={() => void doTakedown()}>
          违规下架
        </Button>
      )}
    </Space>
  );

  const aiTab = <AiContentReviewBlock targetType="ITEM" targetId={id!} />;

  return (
    <div>
      <PageHeader
        title="商品详情"
        extra={
          <Button onClick={() => navigate('/admin/items')}>返回审核列表</Button>
        }
      />

      {item.reviewStatus === 'REJECTED' && (
        <Alert
          type="error"
          showIcon
          style={{ marginBottom: 16 }}
          message="该商品已驳回"
          description={item.reviewReason || undefined}
        />
      )}

      <Card size="small" style={{ marginBottom: 16 }}>
        <Space direction="vertical" size={12} style={{ width: '100%' }}>
          <Space size={12} align="center" wrap>
            <Typography.Title level={4} style={{ margin: 0 }}>
              {item.title}
            </Typography.Title>
            <StatusTag value={item.reviewStatus} meta={ITEM_REVIEW_STATUS_META} />
            <StatusTag value={item.availability} meta={ITEM_AVAILABILITY_META} />
          </Space>
          {item.images.length > 0 && (
            <Image.PreviewGroup>
              <Space wrap>
                {item.images.map((fid, i) => (
                  <DetailImage key={fid} fileId={fid} big={i === 0} />
                ))}
              </Space>
            </Image.PreviewGroup>
          )}
          {item.description && (
            <div style={{ whiteSpace: 'pre-wrap', lineHeight: 1.7 }}>{item.description}</div>
          )}
          {item.flaws && (
            <div>
              <Typography.Text strong>瑕疵：</Typography.Text>
              <div style={{ whiteSpace: 'pre-wrap' }}>{item.flaws}</div>
            </div>
          )}
          {item.accessories.length > 0 && (
            <div>
              <Typography.Text strong>配件：</Typography.Text>{' '}
              {item.accessories.map((a) => (
                <Tag key={a}>{a}</Tag>
              ))}
            </div>
          )}
          {Object.keys(item.attrs).length > 0 && (
            <Descriptions
              column={1}
              size="small"
              items={Object.entries(item.attrs).map(([k, v]) => ({
                key: k,
                label: attrLabels.get(k) ?? k,
                children: String(v),
              }))}
            />
          )}
        </Space>
      </Card>

      <Card size="small">
        <Tabs
          defaultActiveKey="info"
          items={[
            { key: 'info', label: '商品信息', children: infoTab },
            { key: 'owner', label: '物主', children: ownerTab },
            { key: 'review', label: '审核信息', children: reviewTab },
            { key: 'ai', label: 'AI 建议', children: aiTab },
          ]}
        />
      </Card>
      {reasonModal.node}
    </div>
  );
}

function DetailImage({ fileId, big }: { fileId: string; big?: boolean }) {
  const { url, error } = useFileUrl(fileId);
  if (error) return <Spin size="small" />;
  if (!url) return <Spin size="small" />;
  return (
    <Image
      src={url}
      width={big ? 200 : 64}
      height={big ? 150 : 64}
      style={{ objectFit: 'cover', borderRadius: 6, border: '1px solid #f0f0f0' }}
    />
  );
}
