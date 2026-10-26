import { useEffect, useState, type ReactNode } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Card,
  Col,
  Descriptions,
  Grid,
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
  // 当前主图（多图时缩略图点击切换；切换商品时回到第一张）
  const [activeImage, setActiveImage] = useState(0);
  useEffect(() => setActiveImage(0), [id]);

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

  const active = Math.min(activeImage, Math.max(item.images.length - 1, 0));
  // 长描述：详细说明/瑕疵/配件/属性移到双栏下方全宽区，上方专注"看商品、看价格"
  const longDesc = (item.description?.length ?? 0) > 120;
  // 过滤历史脏数据（字面量 "undefined"/"null"，来自早期表单 bug）
  const attrEntries = Object.entries(item.attrs).filter(([, v]) => v != null && !/^(undefined|null)$/i.test(String(v)));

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

      {/* 主区：桌面左图右信息（图列更宽）；移动端图在上、信息在下。
          描述过长时，详细描述/瑕疵/配件/属性移到下方全宽区块，主区只承担「看商品、看价格」。 */}
      <Card size="small" style={{ marginBottom: 16 }}>
        <Row gutter={[24, 16]}>
          <Col xs={24} md={11}>
            <ItemImages item={item} active={active} onActive={setActiveImage} />
          </Col>
          <Col xs={24} md={13}>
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
              {!longDesc && item.description && (
                <div style={{ whiteSpace: 'pre-wrap', lineHeight: 1.7 }}>{item.description}</div>
              )}
              {!longDesc && item.flaws && (
                <div>
                  <Typography.Text strong>瑕疵说明：</Typography.Text>
                  <div style={{ whiteSpace: 'pre-wrap' }}>{item.flaws}</div>
                </div>
              )}
              {!longDesc && item.accessories.length > 0 && (
                <div>
                  <Typography.Text strong>配件：</Typography.Text>{' '}
                  {item.accessories.map((a) => (
                    <Tag key={a}>{a}</Tag>
                  ))}
                </div>
              )}
              {!longDesc && Object.keys(item.attrs).length > 0 && (
                <Descriptions
                  column={{ xs: 1, sm: 2 }}
                  size="small"
                  items={attrEntries.map(([k, v]) => ({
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

      {/* 长描述：详细说明 + 属性全宽展示 */}
      {longDesc && (
        <Card size="small" title="详细描述" style={{ marginBottom: 16 }}>
          <Space direction="vertical" size={12} style={{ width: '100%' }}>
            <div style={{ whiteSpace: 'pre-wrap', lineHeight: 1.7 }}>{item.description}</div>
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
            {attrEntries.length > 0 && (
              <Descriptions
                column={{ xs: 1, sm: 2 }}
                size="small"
                items={attrEntries.map(([k, v]) => ({
                  key: k,
                  label: attrLabels.get(k) ?? k,
                  children: String(v),
                }))}
              />
            )}
          </Space>
        </Card>
      )}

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
            {item.forSale ? (
              <Tooltip title={busy ? busyTip : undefined}>
                <Button type="primary" disabled={busy} icon={<ShopOutlined />} onClick={() => setQuoteOpen(true)}>
                  立即购买
                </Button>
              </Tooltip>
            ) : (
              <Button
                type="primary"
                icon={<MessageOutlined />}
                disabled={item.availability === 'SOLD'}
                onClick={() => setContactOpen(true)}
              >
                联系物主
              </Button>
            )}
            {item.forRent && (
              <Button icon={<MessageOutlined />} disabled={item.availability === 'SOLD'} onClick={() => setContactOpen(true)}>
                协商租赁
              </Button>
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
          将为你与物主建立商品咨询会话（同一商品仅一个会话）。{item.forRent ? '会话内可填写租赁约定（租金、押金、租期、交接安排），物主确认后商品锁定。' : ''}未认证账号将无法联系。
        </Typography.Text>
      </Modal>

      {/* 试算下单抽屉 */}
      {item && <OrderQuoteDrawer open={quoteOpen} onClose={() => setQuoteOpen(false)} item={item} />}
    </div>
  );
}

/** 详情页图片区：主图占满列宽、按图片自身比例展示（不拉伸不裁切）；多图缩略图点击切换；主图点击放大（高清原图）。 */
function ItemImages({
  item,
  active,
  onActive,
}: {
  item: { images: string[] };
  active: number;
  onActive: (i: number) => void;
}) {
  const screens = Grid.useBreakpoint();
  if (item.images.length === 0) {
    return (
      <div
        style={{
          width: '100%',
          height: 200,
          background: '#fafafa',
          borderRadius: 8,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          color: '#bfbfbf',
          fontSize: 12,
        }}
      >
        暂无图片
      </div>
    );
  }
  return (
    <Image.PreviewGroup>
      <MainDetailImage fileId={item.images[active]} maxHeight={screens.md ? 560 : undefined} />
      {item.images.length > 1 && (
        <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8, marginTop: 8 }}>
          {item.images.map((fid, i) => (
            <ThumbDetailImage key={fid} fileId={fid} active={i === active} onClick={() => onActive(i)} />
          ))}
        </div>
      )}
    </Image.PreviewGroup>
  );
}

/** 主图：宽度 100% 随列自适应，高度按图片比例；桌面端 maxHeight 封顶后 contain 居中，完整展示不裁切。 */
function MainDetailImage({ fileId, maxHeight }: { fileId: string; maxHeight?: number }) {
  const { url, error } = useFileUrl(fileId);
  if (error) return <ImageBox h={maxHeight ?? 200}>图片加载失败</ImageBox>;
  if (!url)
    return (
      <ImageBox h={maxHeight ?? 200}>
        <Spin size="small" />
      </ImageBox>
    );
  return (
    <Image
      src={url}
      style={{
        display: 'block',
        width: '100%',
        height: 'auto',
        ...(maxHeight ? { maxHeight, objectFit: 'contain' } : {}),
        background: '#fafafa',
        borderRadius: 8,
      }}
    />
  );
}

/** 缩略图：点击切换主图（非预览入口，预览走主图点击）。 */
function ThumbDetailImage({ fileId, active, onClick }: { fileId: string; active: boolean; onClick: () => void }) {
  const { url, error } = useFileUrl(fileId);
  return (
    <div
      role="button"
      tabIndex={0}
      onClick={onClick}
      onKeyDown={(e) => {
        if (e.key === 'Enter' || e.key === ' ') onClick();
      }}
      style={{
        width: 64,
        height: 64,
        borderRadius: 6,
        overflow: 'hidden',
        cursor: 'pointer',
        border: active ? '2px solid #1677ff' : '1px solid #f0f0f0',
        opacity: active ? 1 : 0.65,
        background: '#fafafa',
        transition: 'opacity 0.2s',
      }}
    >
      {url ? (
        <img src={url} alt="" style={{ width: '100%', height: '100%', objectFit: 'cover', display: 'block' }} />
      ) : error ? (
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', fontSize: 10, color: '#bfbfbf' }}>
          加载失败
        </div>
      ) : (
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
          <Spin size="small" />
        </div>
      )}
    </div>
  );
}

/** 图片占位框（空态/加载/失败）。 */
function ImageBox({ h, children }: { h: number; children?: ReactNode }) {
  return (
    <div
      style={{
        width: '100%',
        height: h,
        background: '#fafafa',
        borderRadius: 8,
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        color: '#bfbfbf',
        fontSize: 12,
      }}
    >
      {children}
    </div>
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
