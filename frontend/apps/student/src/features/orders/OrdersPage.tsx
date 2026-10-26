import { useEffect, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Empty, Select, Spin, Tabs, Tag, Typography } from 'antd';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { listOrders } from '@educycle/api';
import type { OrderStage, OrderSummary } from '@educycle/api';
import {
  FileImage,
  LoadingBlock,
  ORDER_STAGE_META,
  ORDER_TYPE_META,
  PageHeader,
  StatusTag,
  formatCentsYuan,
  formatDateTime,
  orderStageLabel,
} from '@educycle/shared';

/** 阶段标签：租赁待响应显示「待物主确认约定」。 */
function stageMeta(orderType: string) {
  return (stage: string) => ({
    ...ORDER_STAGE_META,
    [stage]: { label: orderStageLabel(stage, orderType), color: ORDER_STAGE_META[stage]?.color ?? 'default' },
  });
}

const PAGE_SIZE = 20;

const TABS = [
  { key: 'bought', label: '我买到的' },
  { key: 'sold', label: '我卖出的' },
  { key: 'rented', label: '我租入的' },
  { key: 'rented_out', label: '我租出的' },
] as const;

/** 待响应倒计时（纯展示；归零后触发一次重取，以后端为准）。 */
function ResponseCountdown({ deadlineAt, onExpired, verb = '响应' }: { deadlineAt: string; onExpired: () => void; verb?: string }) {
  const [left, setLeft] = useState(() => new Date(deadlineAt).getTime() - Date.now());
  const firedRef = useRef(false);
  useEffect(() => {
    setLeft(new Date(deadlineAt).getTime() - Date.now());
    firedRef.current = false;
    const t = setInterval(() => {
      const l = new Date(deadlineAt).getTime() - Date.now();
      setLeft(l);
      if (l <= 0 && !firedRef.current) {
        firedRef.current = true;
        clearInterval(t);
        onExpired();
      }
    }, 1000);
    return () => clearInterval(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [deadlineAt]);
  const m = Math.max(0, Math.floor(left / 60_000));
  const s = Math.max(0, Math.floor((left % 60_000) / 1000));
  return (
    <Typography.Text type={left < 5 * 60_000 ? 'danger' : 'secondary'} style={{ fontSize: 12 }}>
      剩余 {m} 分 {s.toString().padStart(2, '0')} 秒{verb}
    </Typography.Text>
  );
}

/**
 * 我的订单（06 §3.2）：四 tab + 阶段筛选 + 卡片列表（加载更多）+ 待响应倒计时。
 */
export function OrdersPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const initialTab = TABS.find((t) => t.key === searchParams.get('tab'))?.key ?? 'bought';
  const [tab, setTab] = useState<string>(initialTab);
  const [stage, setStage] = useState<OrderStage | undefined>(undefined);
  const [size, setSize] = useState(PAGE_SIZE);

  const q = useQuery({
    queryKey: ['orders', 'list', { tab, stage, size }],
    queryFn: () => listOrders({ tab, stage, page: 0, size }),
  });

  const items: OrderSummary[] = q.data?.items ?? [];
  const total = q.data?.total ?? 0;
  const iAmOwner = tab === 'sold' || tab === 'rented_out';

  return (
    <div style={{ maxWidth: 880, margin: '0 auto' }}>
      <PageHeader title="我的订单" />

      <Tabs
        activeKey={tab}
        onChange={(k) => {
          setTab(k);
          setSize(PAGE_SIZE);
        }}
        items={TABS.map((t) => ({ key: t.key, label: t.label }))}
        style={{ marginBottom: 8 }}
      />

      <Select
        placeholder="按阶段筛选"
        allowClear
        value={stage}
        onChange={(v) => setStage(v as OrderStage | undefined)}
        options={Object.entries(ORDER_STAGE_META).map(([k, v]) => ({ value: k, label: v.label }))}
        style={{ width: 160, marginBottom: 12 }}
        size="small"
      />

      {q.isLoading ? (
        <LoadingBlock tip="订单加载中" />
      ) : q.isError ? (
        <Empty description="加载失败，请重试" />
      ) : items.length === 0 ? (
        <Empty
          description={
            {
              bought: '还没有买到的订单',
              sold: '还没有卖出的订单',
              rented: '还没有租入的订单',
              rented_out: '还没有租出的订单',
            }[tab] ?? '暂无订单'
          }
        />
      ) : (
        <>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            {items.map((o) => (
              <div
                key={o.id}
                onClick={() => navigate(`/orders/${o.id}`)}
                style={{
                  background: '#fff',
                  borderRadius: 12,
                  padding: 12,
                  cursor: 'pointer',
                  display: 'flex',
                  gap: 12,
                  alignItems: 'flex-start',
                }}
              >
                {o.itemImage ? (
                  <FileImage fileId={o.itemImage} width={56} height={56} />
                ) : (
                  <div
                    style={{
                      width: 56,
                      height: 56,
                      borderRadius: 8,
                      background: '#f5f5f5',
                      flexShrink: 0,
                    }}
                  />
                )}
                <div style={{ minWidth: 0, flex: 1 }}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                    <Typography.Text strong ellipsis style={{ fontSize: 14, maxWidth: 220 }}>
                      {o.itemTitle}
                    </Typography.Text>
                    <StatusTag value={o.orderType} meta={ORDER_TYPE_META} />
                    <StatusTag value={o.stage} meta={stageMeta(o.orderType)(o.stage)} />
                    {o.disputeFlag && <Tag color="red">争议中</Tag>}
                  </div>
                  <Typography.Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 4 }}>
                    {o.orderNo} · 对方：{o.counterparty.nickname}
                  </Typography.Text>
                  <div
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'space-between',
                      flexWrap: 'wrap',
                      gap: 6,
                      marginTop: 4,
                    }}
                  >
                    <Typography.Text strong style={{ color: '#d4380d' }}>
                      {formatCentsYuan(o.totalCents)}
                    </Typography.Text>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {formatDateTime(o.updatedAt)}
                    </Typography.Text>
                  </div>
                  {o.stage === 'PENDING_RESPONSE' && iAmOwner && o.responseDeadlineAt && (
                    <div style={{ marginTop: 4 }}>
                      <ResponseCountdown
                        deadlineAt={o.responseDeadlineAt}
                        onExpired={() => void q.refetch()}
                        verb={o.orderType === 'RENTAL' ? '确认约定' : '响应'}
                      />
                    </div>
                  )}
                </div>
              </div>
            ))}
          </div>
          {items.length < total && (
            <div style={{ textAlign: 'center', marginTop: 12 }}>
              <Button loading={q.isFetching} onClick={() => setSize((s) => s + PAGE_SIZE)}>
                加载更多（剩余 {total - items.length}）
              </Button>
            </div>
          )}
        </>
      )}
      {q.isFetching && !q.isLoading && <Spin size="small" style={{ display: 'block', margin: '12px auto' }} />}
    </div>
  );
}
