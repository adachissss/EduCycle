import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Alert, Button, Card, Col, Modal, Row, Space, Typography } from 'antd';
import { PlusSquareOutlined, RightOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import type { OrderSummary } from '@educycle/api';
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
  EmptyState,
  ErrorState,
  ItemCard,
  LoadingBlock,
  SANCTION_TYPE_LABELS,
  StatusTag,
  formatCentsYuan,
  formatDateTime,
} from '@educycle/shared';
import { useSession } from '../../store/session';

const ORDER_TABS = ['bought', 'sold', 'rented', 'rented_out'] as const;
type OrderTab = (typeof ORDER_TABS)[number];

function daysUntil(iso: string): number {
  return Math.max(0, Math.ceil((new Date(iso).getTime() - Date.now()) / 86_400_000));
}

/** 区块标题 + “更多”入口。 */
function SectionTitle({ title, onMore }: { title: string; onMore: () => void }) {
  return (
    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 10 }}>
      <Typography.Title level={5} style={{ margin: 0 }}>
        {title}
      </Typography.Title>
      <Typography.Link onClick={onMore}>
        更多 <RightOutlined />
      </Typography.Link>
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
      {/* 问候 + 认证状态 */}
      <Card size="small" style={{ marginBottom: 16 }}>
        <Space align="center">
          <Typography.Text strong style={{ fontSize: 16 }}>
            你好，{user?.nickname ?? '同学'}
          </Typography.Text>
          <StatusTag value={user?.authStatus ?? 'UNVERIFIED'} meta={AUTH_STATUS_META} />
        </Space>
      </Card>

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

      {/* 公告横幅（无公告/失败隐藏） */}
      {noticeQ.data && visible('notice') && (
        <Alert
          type="info"
          showIcon
          closable
          onClose={() => dismiss('notice')}
          style={{ marginBottom: 16 }}
          message={noticeQ.data.title}
          description={noticeQ.data.content.split(/\r?\n/)[0]}
          action={
            <a onClick={() => setNoticeOpen(true)}>查看全文</a>
          }
        />
      )}
      <Modal title={noticeQ.data?.title} open={noticeOpen} onCancel={() => setNoticeOpen(false)} footer={null}>
        <div style={{ whiteSpace: 'pre-wrap', marginBottom: 12 }}>{noticeQ.data?.content}</div>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          发布时间：{formatDateTime(noticeQ.data?.publishedAt)}
        </Typography.Text>
      </Modal>

      {/* 快捷入口：品类 + 发布按钮 */}
      <Card size="small" style={{ marginBottom: 20 }}>
        <Space wrap size={[12, 12]}>
          {categoriesQ.data?.map((c) => (
            <Button key={c.id} onClick={() => navigate(`/items?categoryId=${c.id}`)}>
              {c.name}
            </Button>
          ))}
          <Button type="primary" ghost icon={<PlusSquareOutlined />} onClick={() => navigate('/items/new')}>
            发布商品
          </Button>
          <Button type="primary" ghost icon={<PlusSquareOutlined />} onClick={() => navigate('/demands/new')}>
            发布求租
          </Button>
        </Space>
      </Card>

      {/* 最新商品 */}
      <SectionTitle title="最新商品" onMore={() => navigate('/items')} />
      {itemsQ.isLoading ? (
        <LoadingBlock tip="商品加载中" />
      ) : itemsQ.isError ? (
        <ErrorState message={itemsQ.error.message} onRetry={() => void itemsQ.refetch()} />
      ) : (itemsQ.data?.items.length ?? 0) === 0 ? (
        <Card size="small" style={{ marginBottom: 20 }}>
          <EmptyState description="还没有商品，成为第一个发布者" />
          <div style={{ textAlign: 'center', marginTop: 8 }}>
            <Button type="primary" onClick={() => navigate('/items/new')}>
              发布商品
            </Button>
          </div>
        </Card>
      ) : (
        <Row gutter={[12, 12]} style={{ marginBottom: 20 }}>
          {itemsQ.data?.items.map((it) => (
            <Col xs={12} sm={8} key={it.id}>
              <ItemCard item={it} onClick={() => navigate(`/items/${it.id}`)} />
            </Col>
          ))}
        </Row>
      )}

      {/* 求租墙预览 */}
      <SectionTitle title="求租墙" onMore={() => navigate('/demands')} />
      {demandsQ.isLoading ? (
        <LoadingBlock tip="求租加载中" />
      ) : demandsQ.isError ? (
        <ErrorState message={demandsQ.error.message} onRetry={() => void demandsQ.refetch()} />
      ) : (demandsQ.data?.items.length ?? 0) === 0 ? (
        <Card size="small" style={{ marginBottom: 20 }}>
          <EmptyState description="暂无求租需求" />
          <div style={{ textAlign: 'center', marginTop: 8 }}>
            <Button onClick={() => navigate('/demands/new')}>发布求租</Button>
          </div>
        </Card>
      ) : (
        <Card size="small" style={{ marginBottom: 20 }}>
          <Space direction="vertical" size={0} style={{ width: '100%' }}>
            {demandsQ.data?.items.map((d) => (
              <div
                key={d.id}
                onClick={() => navigate(`/demands/${d.id}`)}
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
                message={`你有 ${todos.pendingResponse} 单待响应，超时将自动取消`}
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
