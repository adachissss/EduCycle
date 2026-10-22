import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Card,
  Col,
  Descriptions,
  Image,
  Modal,
  Row,
  Space,
  Spin,
  Tag,
  Tooltip,
  Typography,
  App,
} from 'antd';
import {
  EditOutlined,
  MessageOutlined,
  ReloadOutlined,
  ShopOutlined,
  StopOutlined,
  UnorderedListOutlined,
} from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import {
  createConversation,
  errorCode,
  getItem,
  listCategories,
  publishItem,
  setItemShelf,
} from '@educycle/api';
import { OrderQuoteDrawer } from '../orders/OrderQuoteDrawer';
import { NewCaseModal } from '../governance/NewCaseModal';
import type { NewCasePreset } from '../governance/NewCaseModal';
import {
  CONDITION_GRADE_META,
  EmptyState,
  ErrorState,
  ITEM_AVAILABILITY_META,
  LoadingBlock,
  PageHeader,
  StatusTag,
  UserCard,
  formatCentsYuan,
  formatDateTime,
  useFileUrl,
} from '@educycle/shared';
import { useSession } from '../../store/session';

/**
 * 商品详情（04 §3.2）：图片查看、价格区、描述/瑕疵/配件/动态属性、物主卡、
 * 按身份+状态渲染操作区（非物主：联系/下单/举报；物主：编辑/提交审核/上下架）。
 */
export function ItemDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const { message } = App.useApp();
  const queryClient = useQueryClient();
  const user = useSession((s) => s.user);
  const [contactOpen, setContactOpen] = useState(false);
  const [quoteOpen, setQuoteOpen] = useState(false);
  const [casePreset, setCasePreset] = useState<NewCasePreset | null>(null);

  const itemQ = useQuery({
    queryKey: ['items', 'detail', id],
    queryFn: () => getItem(id!),
    enabled: !!id,
    retry: (count, err) => {
      // 404 不再重试（他人不可见/已下架统一呈现）
      if (err instanceof Error && 'status' in err && (err as { status?: number }).status === 404) return false;
      return count < 2;
    },
  });
  const categoriesQ = useQuery({ queryKey: ['categories'], queryFn: listCategories });

  const item = itemQ.data;
  const isOwner = !!user && !!item && item.owner.id === user.id;
  const attrLabels = new Map(
    (categoriesQ.data?.find((c) => c.id === item?.categoryId)?.attributeSchema ?? []).map((a) => [a.key, a.label]),
  );

  const invalidate = () => void queryClient.invalidateQueries({ queryKey: ['items'] });

  const contactMut = useMutation({
    mutationFn: () => createConversation({ kind: 'ITEM', itemId: id! }),
    onSuccess: (conv) => {
      setContactOpen(false);
      navigate(`/conversations/${conv.id}`);
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'VERIFICATION_REQUIRED') {
        message.warning({ content: '完成校园认证后即可联系物主', key: 'verif' });
        navigate('/verification');
      } else if (code === 'NOT_FOUND') {
        message.error('商品不存在或已下架');
        invalidate();
        void itemQ.refetch();
      } else {
        message.error(err instanceof Error ? err.message : '联系失败，请重试');
      }
    },
  });

  const publishMut = useMutation({
    mutationFn: () => publishItem(id!),
    onSuccess: () => {
      message.success('已提交审核');
      invalidate();
      void itemQ.refetch();
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'CONFLICT') {
        message.warning('当前状态不可提交审核');
        void itemQ.refetch();
      } else if (code === 'SANCTION_BLOCKED') {
        message.warning({ content: '当前处于发布限制期，无法提交', key: 'ban' });
        navigate('/sanctions');
      } else {
        message.error(err instanceof Error ? err.message : '提交失败，请重试');
      }
    },
  });

  const shelfMut = useMutation({
    mutationFn: (on: boolean) => setItemShelf(id!, on),
    onSuccess: (_, on) => {
      message.success(on ? '已上架' : '已下架');
      invalidate();
      void itemQ.refetch();
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'CONFLICT') {
        message.warning('当前状态不可操作');
        void itemQ.refetch();
      } else {
        message.error(err instanceof Error ? err.message : '操作失败，请重试');
      }
    },
  });

  if (itemQ.isLoading) return <LoadingBlock tip="商品加载中" />;
  if (itemQ.isError || !item) {
    const notFound =
      itemQ.error instanceof Error && 'status' in itemQ.error && (itemQ.error as { status?: number }).status === 404;
    return (
      <div style={{ maxWidth: 960, margin: '0 auto' }}>
        <PageHeader title="商品详情" />
        <Card size="small">
          {notFound ? (
            <EmptyState description="商品不存在或已下架" />
          ) : (
            <ErrorState message={itemQ.error?.message} onRetry={() => void itemQ.refetch()} />
          )}
          <div style={{ textAlign: 'center', marginTop: 8 }}>
            <Button onClick={() => navigate('/items')}>返回商品列表</Button>
          </div>
        </Card>
      </div>
    );
  }

  const busy = item.availability !== 'AVAILABLE';
  const busyTip = item.availability === 'OCCUPIED' ? '已预约，暂时无法下单' : item.availability === 'RENTING_OUT' ? '租出中，等归还后可租' : '当前状态不可交易';

  return (
    <div style={{ maxWidth: 960, margin: '0 auto' }}>
      <PageHeader
        title="商品详情"
        extra={
          <Button icon={<UnorderedListOutlined />} onClick={() => navigate('/items')}>
            返回列表
          </Button>
        }
      />

      {/* 驳回原因横幅（物主视角） */}
      {isOwner && item.reviewStatus === 'REJECTED' && (
        <Alert
          type="error"
          showIcon
          style={{ marginBottom: 16 }}
          message="审核被驳回"
          description={`驳回原因：${item.reviewReason || '—'}`}
        />
      )}

      <Card size="small" style={{ marginBottom: 16 }}>
        <Row gutter={[24, 16]}>
          {/* 图片查看器：全量横向 + 点击放大 */}
          <Col xs={24} md={10}>
            <Image.PreviewGroup>
              <Space size={8} wrap style={{ maxHeight: 320, overflowY: 'auto' }}>
                {item.images.length === 0 ? (
                  <div style={{ width: 240, height: 180, background: '#fafafa', borderRadius: 6, display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#bfbfbf', fontSize: 12 }}>
                    暂无图片
                  </div>
                ) : (
                  item.images.map((fid, i) => <DetailImage key={fid} fileId={fid} big={i === 0} />)
                )}
              </Space>
            </Image.PreviewGroup>
          </Col>
          <Col xs={24} md={14}>
            <Space direction="vertical" size={12} style={{ width: '100%' }}>
              <Space size={8} wrap>
                <Typography.Title level={4} style={{ margin: 0 }}>
                  {item.title}
                </Typography.Title>
                <StatusTag value={item.conditionGrade} meta={CONDITION_GRADE_META} />
                <StatusTag value={item.availability} meta={ITEM_AVAILABILITY_META} />
              </Space>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                {item.categoryName} · 发布于 {item.publishedAt ? formatDateTime(item.publishedAt) : '—'}
              </Typography.Text>
              <PriceArea item={item} />
              {item.description && (
                <div style={{ whiteSpace: 'pre-wrap', lineHeight: 1.7 }}>{item.description}</div>
              )}
              {item.flaws && (
                <div>
                  <Typography.Text strong>瑕疵说明：</Typography.Text>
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
          </Col>
        </Row>
      </Card>

      {/* 物主卡片 */}
      <Card size="small" title="物主" style={{ marginBottom: 16 }}>
        <UserCard
          owner={item.owner}
          onViewReviews={(ownerId) => navigate(`/users/${ownerId}/reviews`)}
          onReport={
            isOwner
              ? undefined
              : (ownerId) => setCasePreset({ kind: 'CONTENT_REPORT', targetType: 'USER', targetId: ownerId, summary: item.owner.nickname })
          }
        />
      </Card>

      {/* 操作区 */}
      <Card size="small">
        {isOwner ? (
          <OwnerActions
            item={item}
            onEdit={() => navigate(`/items/${item.id}/edit`)}
            onPublish={() => publishMut.mutate()}
            onShelf={(on) => shelfMut.mutate(on)}
            busy={publishMut.isPending || shelfMut.isPending}
          />
        ) : (
          <Space wrap>
            <Button
              type="primary"
              icon={<MessageOutlined />}
              disabled={item.availability === 'SOLD'}
              onClick={() => setContactOpen(true)}
            >
              联系物主
            </Button>
            {item.forSale && (
              <Tooltip title={busy ? busyTip : undefined}>
                <Button disabled={busy} icon={<ShopOutlined />} onClick={() => setQuoteOpen(true)}>
                  立即下单
                </Button>
              </Tooltip>
            )}
            {item.forRent && (
              <Tooltip title={busy ? busyTip : undefined}>
                <Button disabled={busy} icon={<ReloadOutlined />} onClick={() => setQuoteOpen(true)}>
                  立即租
                </Button>
              </Tooltip>
            )}
            <Typography.Link
              onClick={() =>
                setCasePreset({ kind: 'CONTENT_REPORT', targetType: 'ITEM', targetId: item.id, summary: item.title })
              }
              style={{ fontSize: 13 }}
            >
              举报
            </Typography.Link>
          </Space>
        )}
      </Card>

      {/* 08 举报弹窗（商品/物主） */}
      <NewCaseModal
        open={!!casePreset}
        preset={casePreset}
        onClose={() => setCasePreset(null)}
      />

      {/* 联系物主确认 */}
      <Modal
        title="联系物主"
        open={contactOpen}
        onCancel={() => setContactOpen(false)}
        onOk={() => contactMut.mutate()}
        confirmLoading={contactMut.isPending}
        okText="发送"
      >
        <Typography.Text type="secondary">
          将为你与物主建立商品咨询会话（同一商品仅一个会话）。未认证账号将无法联系。
        </Typography.Text>
      </Modal>

      {/* 试算下单抽屉 */}
      {item && <OrderQuoteDrawer open={quoteOpen} onClose={() => setQuoteOpen(false)} item={item} />}
    </div>
  );
}

/** 单张鉴权图片：blob URL 由 useFileUrl 管理生命周期。 */
function DetailImage({ fileId, big }: { fileId: string; big?: boolean }) {
  const { url, error } = useFileUrl(fileId);
  if (error) {
    return (
      <div
        style={{
          width: big ? 240 : 72,
          height: big ? 180 : 72,
          background: '#fafafa',
          borderRadius: 6,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          color: '#bfbfbf',
          fontSize: 12,
        }}
      >
        图片加载失败
      </div>
    );
  }
  if (!url) {
    return (
      <div
        style={{
          width: big ? 240 : 72,
          height: big ? 180 : 72,
          background: '#fafafa',
          borderRadius: 6,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
        }}
      >
        <Spin size="small" />
      </div>
    );
  }
  return (
    <Image
      src={url}
      width={big ? 240 : 72}
      height={big ? 180 : 72}
      style={{ objectFit: 'cover', borderRadius: 6, border: '1px solid #f0f0f0' }}
    />
  );
}

/** 价格区：按启用情况展示出售/出租两套。 */
function PriceArea({
  item,
}: {
  item: {
    forSale: boolean;
    salePriceCents: number | null;
    forRent: boolean;
    dailyRentCents: number | null;
    depositCents: number;
    minRentDays: number | null;
    maxRentDays: number | null;
    serviceFeeCents: number;
    serviceFeeNote: string;
  };
}) {
  const rows: Array<{ label: string; value: string; strong?: boolean }> = [];
  if (item.forSale) rows.push({ label: '售价', value: formatCentsYuan(item.salePriceCents), strong: true });
  if (item.forRent) {
    rows.push({ label: '日租', value: `${formatCentsYuan(item.dailyRentCents)}/天`, strong: true });
    rows.push({ label: '押金', value: formatCentsYuan(item.depositCents) });
    if (item.minRentDays != null || item.maxRentDays != null) {
      rows.push({
        label: '租期',
        value: `${item.minRentDays ?? '—'} ~ ${item.maxRentDays ?? '—'} 天`,
      });
    }
    if (item.serviceFeeCents > 0) {
      rows.push({
        label: '服务费',
        value: `${formatCentsYuan(item.serviceFeeCents)}${item.serviceFeeNote ? `（${item.serviceFeeNote}）` : ''}`,
      });
    }
  }
  if (rows.length === 0) return null;
  return (
    <Space direction="vertical" size={4}>
      {rows.map((r) => (
        <div key={r.label} style={{ display: 'flex', gap: 16 }}>
          <Typography.Text type="secondary" style={{ width: 56, flexShrink: 0 }}>
            {r.label}
          </Typography.Text>
          <Typography.Text strong={r.strong} style={r.strong ? { color: '#d4380d', fontSize: 16 } : undefined}>
            {r.value}
          </Typography.Text>
        </div>
      ))}
    </Space>
  );
}

/** 物主操作区：编辑/提交审核/上下架，按状态禁用。 */
function OwnerActions({
  item,
  onEdit,
  onPublish,
  onShelf,
  busy,
}: {
  item: {
    availability?: string;
    reviewStatus?: string;
  };
  onEdit: () => void;
  onPublish: () => void;
  onShelf: (on: boolean) => void;
  busy: boolean;
}) {
  const locked = item.availability === 'OCCUPIED' || item.availability === 'RENTING_OUT' || item.availability === 'SOLD';
  return (
    <Space wrap>
      <Tooltip title={locked ? '当前状态不可编辑' : undefined}>
        <Button icon={<EditOutlined />} disabled={locked} loading={busy} onClick={onEdit}>
          编辑
        </Button>
      </Tooltip>
      {item.reviewStatus === 'DRAFT' && (
        <Button type="primary" loading={busy} onClick={onPublish}>
          提交审核
        </Button>
      )}
      {item.reviewStatus === 'APPROVED' && item.availability === 'AVAILABLE' && (
        <Button danger icon={<StopOutlined />} disabled={busy} onClick={() => onShelf(false)}>
          下架
        </Button>
      )}
      {item.reviewStatus === 'APPROVED' && item.availability === 'OFF_SHELF' && (
        <Button type="primary" disabled={busy} onClick={() => onShelf(true)}>
          重新上架
        </Button>
      )}
    </Space>
  );
}
