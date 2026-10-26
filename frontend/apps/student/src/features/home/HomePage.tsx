import { ReactNode, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Alert, Card, Col, Input, Modal, Row, Space, Typography } from 'antd';
import {
  AppstoreOutlined,
  CloseOutlined,
  CommentOutlined,
  FileTextOutlined,
  InfoCircleOutlined,
  InboxOutlined,
  MobileOutlined,
  PlusSquareOutlined,
  ReadOutlined,
  RightOutlined,
  SearchOutlined,
  TagsOutlined,
  SkinOutlined,
} from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import type { DemandSummary, OrderSummary } from '@educycle/api';
import {
  getCurrentNotice,
  getMySanctions,
  listCategories,
  listDemands,
  listItems,
  listOrders,
} from '@educycle/api';
import {
  AUTH_STATUS_META,
  ErrorState,
  ItemCard,
  LoadingBlock,
  SANCTION_TYPE_LABELS,
  StatusTag,
  formatCentsYuan,
  formatDateTime,
} from '@educycle/shared';
import { useSession } from '../../store/session';
import { useIsMobile } from '../../layout/AppShell';

const ORDER_TABS = ['bought', 'sold', 'rented', 'rented_out'] as const;
type OrderTab = (typeof ORDER_TABS)[number];

function daysUntil(iso: string): number {
  return Math.max(0, Math.ceil((new Date(iso).getTime() - Date.now()) / 86_400_000));
}

/** 品类 code → 快捷入口图标（未匹配用通用标签图标）。 */
const CATEGORY_ICONS: Record<string, ReactNode> = {
  TEXTBOOK: <ReadOutlined />,
  FORMAL_WEAR: <SkinOutlined />,
  DIGITAL_ACCESSORY: <MobileOutlined />,
};

/** 分类快捷入口：图标 + 名称，等宽均分，超出横向滚动。 */
function CategoryEntry({ icon, label, onClick }: { icon: ReactNode; label: string; onClick: () => void }) {
  return (
    <div
      onClick={onClick}
      style={{
        flex: '1 0 0',
        minWidth: 76,
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        gap: 6,
        padding: '8px 4px',
        borderRadius: 10,
        cursor: 'pointer',
      }}
    >
      <span
        style={{
          width: 40,
          height: 40,
          borderRadius: 12,
          background: '#f0f6ff',
          color: '#1677ff',
          fontSize: 18,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
        }}
      >
        {icon}
      </span>
      <span style={{ fontSize: 13, color: '#1f2937', maxWidth: 72, textAlign: 'center' }}>{label}</span>
    </div>
  );
}

/** 发布快捷操作卡：图标 + 标题 + 说明。 */
function PublishAction({
  bg,
  iconColor,
  icon,
  title,
  desc,
  onClick,
}: {
  bg: string;
  iconColor: string;
  icon: ReactNode;
  title: string;
  desc: string;
  onClick: () => void;
}) {
  return (
    <div
      onClick={onClick}
      style={{
        flex: 1,
        display: 'flex',
        alignItems: 'center',
        gap: 10,
        background: bg,
        borderRadius: 12,
        padding: '12px 14px',
        cursor: 'pointer',
        minWidth: 0,
      }}
    >
      <span style={{ fontSize: 20, color: iconColor, flexShrink: 0 }}>{icon}</span>
      <div style={{ minWidth: 0 }}>
        <div style={{ fontSize: 14, fontWeight: 500, color: '#1f2937' }}>{title}</div>
        <div style={{ fontSize: 12, color: '#6b7280', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
          {desc}
        </div>
      </div>
    </div>
  );
}

/** 紧凑空状态（140–160px，小图标 + 说明 + 轻量入口）。 */
function CompactEmpty({ icon, text, action }: { icon: ReactNode; text: string; action?: ReactNode }) {
  return (
    <div
      style={{
        background: '#fff',
        borderRadius: 12,
        height: 150,
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        justifyContent: 'center',
        gap: 6,
        marginBottom: 20,
      }}
    >
      <span style={{ fontSize: 24, color: '#d9d9d9' }}>{icon}</span>
      <div style={{ fontSize: 13, color: '#9ca3af' }}>{text}</div>
      {action}
    </div>
  );
}

/** 区块标题 + “更多”入口。 */
function SectionTitle({ title, onMore }: { title: string; onMore: () => void }) {
  return (
    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 10 }}>
      <Typography.Title level={5} style={{ margin: 0 }}>
        {title}
      </Typography.Title>
      <Typography.Link onClick={onMore}>
        查看全部 <RightOutlined />
      </Typography.Link>
    </div>
  );
}

/**
 * 求租预览行：
 * - 宽屏（PC）：标题/品类/日期/最高日租单行并排；
 * - 窄屏（移动端）：三层堆叠（标题最多两行 → 品类 + 租赁日期 → 最高日租），
 *   各字段独占一行或自动换行，避免 nowrap 字段相互重叠。
 */
function HomeDemandRow({ d, isMobile, onClick }: { d: DemandSummary; isMobile: boolean; onClick: () => void }) {
  if (isMobile) {
    return (
      <div
        onClick={onClick}
        style={{ display: 'flex', flexDirection: 'column', gap: 4, cursor: 'pointer', padding: '8px 0' }}
      >
        <Typography.Paragraph strong ellipsis={{ rows: 2 }} style={{ fontSize: 14, marginBottom: 0 }}>
          {d.title}
        </Typography.Paragraph>
        <div style={{ display: 'flex', flexWrap: 'wrap', gap: '2px 10px', fontSize: 12, color: '#6b7280' }}>
          <span style={{ whiteSpace: 'nowrap' }}>{d.categoryName}</span>
          <span style={{ whiteSpace: 'nowrap' }}>
            {d.startDate} ~ {d.returnDate}
          </span>
        </div>
        {d.maxDailyRentCents != null && (
          <span style={{ fontSize: 13, fontWeight: 600, color: '#d4380d', whiteSpace: 'nowrap' }}>
            ≤ {formatCentsYuan(d.maxDailyRentCents)}/天
          </span>
        )}
      </div>
    );
  }
  return (
    <div
      onClick={onClick}
      style={{
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'space-between',
        cursor: 'pointer',
        padding: '8px 0',
      }}
    >
      <Space size={12} style={{ minWidth: 0 }}>
        <Typography.Text strong ellipsis style={{ maxWidth: 240 }}>
          {d.title}
        </Typography.Text>
        <Typography.Text type="secondary" style={{ fontSize: 12, whiteSpace: 'nowrap' }}>
          {d.categoryName}
        </Typography.Text>
        <Typography.Text type="secondary" style={{ fontSize: 12, whiteSpace: 'nowrap' }}>
          {d.startDate} ~ {d.returnDate}
        </Typography.Text>
      </Space>
      {d.maxDailyRentCents != null && (
        <Typography.Text style={{ color: '#d4380d', whiteSpace: 'nowrap' }}>
          ≤ {formatCentsYuan(d.maxDailyRentCents)}/天
        </Typography.Text>
      )}
    </div>
  );
}

/**
 * 学生首页（03）：状态横幅、公告、品类快捷入口、最新商品、求租墙预览、我的订单待办。
 * 各区块独立 loading/空/错误态，任一数据源失败不阻塞其余区块；
 * 横幅仅本会话内可关闭（刷新恢复）；SUSPENDED 横幅由 AppShell 全局展示，此处不重复。
 */
export function HomePage() {
  const navigate = useNavigate();
  const isMobile = useIsMobile();
  const user = useSession((s) => s.user);
  const [dismissed, setDismissed] = useState<string[]>([]);
  const [noticeOpen, setNoticeOpen] = useState(false);

  const dismiss = (key: string) => setDismissed((prev) => (prev.includes(key) ? prev : [...prev, key]));
  const visible = (key: string) => !dismissed.includes(key);

  // —— 数据源（并行，独立 key，互不阻塞） ——
  const sanctionsQ = useQuery({ queryKey: ['sanctions', 'me'], queryFn: getMySanctions, retry: 0 });
  const noticeQ = useQuery({ queryKey: ['notices', 'current'], queryFn: getCurrentNotice, retry: 0 });
  const categoriesQ = useQuery({ queryKey: ['categories'], queryFn: listCategories, retry: 0 });
  const itemsQ = useQuery({
    queryKey: ['items', { page: 0, size: 6 }],
    queryFn: () => listItems({ page: 0, size: 6 }),
    retry: 0,
  });
  const demandsQ = useQuery({
    queryKey: ['demands', { page: 0, size: 4 }],
    queryFn: () => listDemands({ page: 0, size: 4 }),
    retry: 0,
  });
  const ordersQ = useQuery({
    queryKey: ['orders', 'home-todos'],
    queryFn: async () => {
      const results = await Promise.all(
        ORDER_TABS.map((tab) =>
          listOrders({ tab, page: 0, size: 20 })
            .then((p) => p.items)
            .catch(() => [] as OrderSummary[]),
        ),
      );
      const byTab = {} as Record<OrderTab, OrderSummary[]>;
      ORDER_TABS.forEach((tab, i) => (byTab[tab] = results[i]));
      return byTab;
    },
    retry: 0,
  });

  // 待办计数：待响应=我是物主（sold/rented_out）且 PENDING_RESPONSE；待交接/归还=任意一侧
  const todos = useMemo(() => {
    const byTab = ordersQ.data;
    if (!byTab) return { pendingResponse: 0, handoverReturn: 0, ready: false };
    const pendingResponse = [
      ...byTab.sold,
      ...byTab.rented_out,
    ].filter((o) => o.stage === 'PENDING_RESPONSE').length;
    const handoverReturn = ORDER_TABS.flatMap((t) => byTab[t]).filter((o) =>
      o.stage === 'AWAITING_HANDOVER' || o.stage === 'AWAITING_RETURN',
    ).length;
    return { pendingResponse, handoverReturn, ready: true };
  }, [ordersQ.data]);

  const activeSanctions = sanctionsQ.data?.active ?? [];

  return (
    <div style={{ maxWidth: 960, margin: '0 auto' }}>
      {/* 搜索（复用 /items 关键字搜索） */}
      <Input
        allowClear
        prefix={<SearchOutlined style={{ color: '#bfbfbf' }} />}
        placeholder="搜索教材、数码、租赁物品…"
        style={{ background: '#fff', borderRadius: 12, height: 40, marginBottom: 12 }}
        onPressEnter={(e) => {
          const k = (e.target as HTMLInputElement).value.trim();
          if (k) navigate(`/items?keyword=${encodeURIComponent(k)}`);
        }}
      />

      {/* 紧凑用户信息条：昵称 + 认证状态 */}
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          gap: 8,
          background: '#fff',
          borderRadius: 12,
          padding: '10px 16px',
          marginBottom: 12,
        }}
      >
        <Typography.Text strong style={{ fontSize: 15 }}>
          {user?.nickname ?? '同学'}
        </Typography.Text>
        <StatusTag value={user?.authStatus ?? 'UNVERIFIED'} meta={AUTH_STATUS_META} />
        {user?.authStatus === 'VERIFIED' && (
          <span style={{ flex: 1 }} />
        )}
        {user?.authStatus === 'VERIFIED' && (
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            校园认证用户
          </Typography.Text>
        )}
      </div>

      {/* 状态横幅（可关闭，仅本会话） */}
      {user?.accountStatus !== 'DISABLED' && (
        <>
          {user?.authStatus === 'REJECTED' && visible('auth-rejected') && (
            <Alert
              type="error"
              showIcon
              closable
              onClose={() => dismiss('auth-rejected')}
              style={{ marginBottom: 8 }}
              message="认证被驳回，请查看原因后重新提交"
              action={
                <a onClick={() => navigate('/verification')}>
                  去处理 <RightOutlined />
                </a>
              }
            />
          )}
          {user?.authStatus === 'UNVERIFIED' && visible('auth-unverified') && (
            <Alert
              type="warning"
              showIcon
              closable
              onClose={() => dismiss('auth-unverified')}
              style={{ marginBottom: 8 }}
              message="完成校园认证后可发布商品与下单"
              action={
                <a onClick={() => navigate('/verification')}>
                  去认证 <RightOutlined />
                </a>
              }
            />
          )}
          {user?.authStatus === 'PENDING' && visible('auth-pending') && (
            <Alert
              type="info"
              showIcon
              closable
              onClose={() => dismiss('auth-pending')}
              style={{ marginBottom: 8 }}
              message="校园认证审核中，审核结果将通过通知提醒"
              action={
                <a onClick={() => navigate('/verification')}>
                  查看进度 <RightOutlined />
                </a>
              }
            />
          )}
          {activeSanctions.map((s) => (
            <Alert
              key={s.id}
              type="warning"
              showIcon
              closable
              onClose={() => dismiss(`sanction-${s.id}`)}
              style={{ marginBottom: 8 }}
              message={`生效处罚：${SANCTION_TYPE_LABELS[s.type] ?? s.type}${
                s.expiresAt ? `，${daysUntil(s.expiresAt)} 天` : '，至人工解除'
              }`}
              action={
                <a onClick={() => navigate('/sanctions')}>
                  查看处罚 <RightOutlined />
                </a>
              }
            />
          ))}
        </>
      )}

      {/* 公告：单行提示条（点击查看全文，保留关闭） */}
      {noticeQ.data && visible('notice') && (
        <div
          onClick={() => setNoticeOpen(true)}
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: 8,
            background: '#f0f6ff',
            borderRadius: 10,
            padding: '8px 12px',
            marginBottom: 12,
            cursor: 'pointer',
          }}
        >
          <InfoCircleOutlined style={{ color: '#1677ff', fontSize: 14 }} />
          <Typography.Text ellipsis style={{ flex: 1, fontSize: 13, color: '#1f2937' }}>
            {noticeQ.data.title}
          </Typography.Text>
          <Typography.Link onClick={(e) => { e.stopPropagation(); setNoticeOpen(true); }} style={{ fontSize: 13 }}>
            查看全文
          </Typography.Link>
          <CloseOutlined
            style={{ color: '#bfbfbf', fontSize: 12, cursor: 'pointer' }}
            onClick={(e) => { e.stopPropagation(); dismiss('notice'); }}
          />
        </div>
      )}
      <Modal title={noticeQ.data?.title} open={noticeOpen} onCancel={() => setNoticeOpen(false)} footer={null}>
        <div style={{ whiteSpace: 'pre-wrap', marginBottom: 12 }}>{noticeQ.data?.content}</div>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          发布时间：{formatDateTime(noticeQ.data?.publishedAt)}
        </Typography.Text>
      </Modal>

      {/* 分类快捷导航：图标 + 名称 */}
      <div style={{ background: '#fff', borderRadius: 12, padding: '12px 8px', marginBottom: 12, overflowX: 'auto' }}>
        <div style={{ display: 'flex', gap: 4, minWidth: 320 }}>
          <CategoryEntry icon={<AppstoreOutlined />} label="全部商品" onClick={() => navigate('/items')} />
          {categoriesQ.data?.map((c) => (
            <CategoryEntry
              key={c.id}
              icon={CATEGORY_ICONS[c.code] ?? <TagsOutlined />}
              label={c.name}
              onClick={() => navigate(`/items?categoryId=${c.id}`)}
            />
          ))}
        </div>
      </div>

      {/* 发布快捷操作：商品（浅蓝）/ 求租（浅灰）并列 */}
      <div style={{ display: 'flex', gap: 12, marginBottom: 12 }}>
        <PublishAction
          bg="#eef4ff"
          iconColor="#1677ff"
          icon={<PlusSquareOutlined />}
          title="发布商品"
          desc="出售或出租闲置物品"
          onClick={() => navigate('/items/new')}
        />
        <PublishAction
          bg="#f5f6f8"
          iconColor="#4b5563"
          icon={<FileTextOutlined />}
          title="发布求租"
          desc="告诉同学你需要什么"
          onClick={() => navigate('/demands/new')}
        />
      </div>

      {/* 最新闲置 */}
      <SectionTitle title="最新闲置" onMore={() => navigate('/items')} />
      {itemsQ.isLoading ? (
        <LoadingBlock tip="商品加载中" />
      ) : itemsQ.isError ? (
        <ErrorState message={itemsQ.error.message} onRetry={() => void itemsQ.refetch()} />
      ) : (itemsQ.data?.items.length ?? 0) === 0 ? (
        <CompactEmpty
          icon={<InboxOutlined />}
          text="暂无商品，期待第一件校园好物"
          action={
            <Typography.Link onClick={() => navigate('/items/new')} style={{ fontSize: 13 }}>
              去发布
            </Typography.Link>
          }
        />
      ) : (
        <Row gutter={[12, 12]} style={{ marginBottom: 20 }}>
          {itemsQ.data?.items.map((it) => (
            <Col xs={12} sm={8} md={6} key={it.id}>
              <ItemCard item={it} onClick={() => navigate(`/items/${it.id}`)} />
            </Col>
          ))}
        </Row>
      )}

      {/* 同学求租 */}
      <SectionTitle title="同学求租" onMore={() => navigate('/demands')} />
      {demandsQ.isLoading ? (
        <LoadingBlock tip="求租加载中" />
      ) : demandsQ.isError ? (
        <ErrorState message={demandsQ.error.message} onRetry={() => void demandsQ.refetch()} />
      ) : (demandsQ.data?.items.length ?? 0) === 0 ? (
        <CompactEmpty icon={<CommentOutlined />} text="暂时没有求租需求" />
      ) : (
        <Card size="small" style={{ marginBottom: 20 }}>
          <Space direction="vertical" size={0} style={{ width: '100%' }}>
            {demandsQ.data?.items.map((d) => (
              <HomeDemandRow
                key={d.id}
                d={d}
                isMobile={isMobile}
                onClick={() => navigate(`/demands/${d.id}`)}
              />
            ))}
          </Space>
        </Card>
      )}

      {/* 我的订单待办（无待办隐藏） */}
      {todos.ready && todos.pendingResponse + todos.handoverReturn > 0 && (
        <Card size="small" style={{ marginBottom: 20 }}>
          <Space direction="vertical" size={8} style={{ width: '100%' }}>
            {todos.pendingResponse > 0 && (
              <Alert
                type="warning"
                showIcon
                message={`你有 ${todos.pendingResponse} 单待响应（租赁单需你确认约定），超时将自动取消`}
                action={
                  <a onClick={() => navigate('/orders?tab=sold')}>
                    去处理 <RightOutlined />
                  </a>
                }
              />
            )}
            {todos.handoverReturn > 0 && (
              <Alert
                type="info"
                showIcon
                message={`你有 ${todos.handoverReturn} 单待交接/归还`}
                action={
                  <a onClick={() => navigate('/orders')}>
                    去查看 <RightOutlined />
                  </a>
                }
              />
            )}
          </Space>
        </Card>
      )}
    </div>
  );
}
