import { useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import dayjs, { Dayjs } from 'dayjs';
import { App, Button, Card, Col, DatePicker, Empty, Input, Progress, Row, Space, Spin, Switch, Table, Tag, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import {
  downloadBlob,
  exportLedgerCsv,
  exportSummaryCsv,
  getAdminOverview,
  getItemLifecycle,
  getStatsFunnel,
  getStatsSummary,
} from '@educycle/api';
import type { AdminOverview, ItemLifecycle, StatsFunnel, StatsSummary } from '@educycle/api';
import { ErrorState, LoadingBlock, PageHeader, formatCentsYuan, formatDateTime } from '@educycle/shared';

const { RangePicker } = DatePicker;

/** 概览卡（与工作台一致，10 §3.3①）：当前时刻快照，不随区间变化。 */
const OVERVIEW_CARDS: Array<{ label: string; field: keyof AdminOverview; to: string; hint?: string }> = [
  { label: '待审认证', field: 'pendingVerifications', to: '/admin/verifications', hint: 'status=PENDING' },
  { label: '待审商品', field: 'pendingItems', to: '/admin/items', hint: 'reviewStatus=PENDING' },
  { label: '待审求租', field: 'pendingDemands', to: '/admin/demands', hint: 'status=PENDING' },
  { label: '开放案件', field: 'openCases', to: '/admin/cases', hint: 'status=OPEN' },
  { label: '待复核申诉', field: 'pendingAppeals', to: '/admin/appeals', hint: 'status=PENDING' },
  { label: '超时待响应订单', field: 'overduePendingOrders', to: '/admin/orders', hint: 'stage=PENDING_RESPONSE' },
  { label: '24h 新订单', field: 'newOrders24h', to: '/admin/orders' },
  { label: '有效商品', field: 'activeItems', to: '/admin/items' },
];

const fmtPct = (v: number | null | undefined, digits = 1) =>
  v == null ? '—' : `${(v * 100).toFixed(digits)}%`;
const fmtHoursToDays = (h: number | null) => (h == null ? '—' : `${(h / 24).toFixed(1)} 天`);

/**
 * 运营统计（10 §3.3）：
 * 控制条（区间 + 演示口径）+ ①概览卡 ②转化漏斗 ③汇总统计 ④单件资产周转 ⑤订单 CSV 导出。
 */
export function AdminReportsPage() {
  const { message } = App.useApp();
  const [range, setRange] = useState<[Dayjs, Dayjs]>([dayjs().subtract(6, 'day'), dayjs()]);
  const [includeDemo, setIncludeDemo] = useState(false);
  const from = range[0].format('YYYY-MM-DD');
  const to = range[1].format('YYYY-MM-DD');
  const validRange = !!range && !!range[0] && !!range[1];

  const funnelQ = useQuery({
    queryKey: ['admin', 'reports', 'funnel', from, to],
    queryFn: () => getStatsFunnel(from, to),
    enabled: validRange,
  });
  const summaryQ = useQuery({
    queryKey: ['admin', 'reports', 'summary', from, to, includeDemo],
    queryFn: () => getStatsSummary(from, to, includeDemo),
    enabled: validRange,
  });

  const exportMut = useMutation({
    mutationFn: () => exportLedgerCsv('ORDERS', from, to),
    onSuccess: ({ blob, filename }) => {
      downloadBlob(blob, filename);
      message.success('订单 CSV 已导出');
    },
    onError: (err) => {
      const msg = err instanceof Error ? err.message : '导出失败';
      const trace = (err as { traceId?: string | null })?.traceId;
      message.error(trace ? `${msg}（${trace}）` : msg);
    },
  });

  const summaryExportMut = useMutation({
    mutationFn: () => exportSummaryCsv(from, to, includeDemo),
    onSuccess: ({ blob, filename }) => {
      downloadBlob(blob, filename);
      message.success('汇总统计 CSV 已导出');
    },
    onError: (err) => {
      const msg = err instanceof Error ? err.message : '导出失败';
      const trace = (err as { traceId?: string | null })?.traceId;
      message.error(trace ? `${msg}（${trace}）` : msg);
    },
  });

  return (
    <div>
      <PageHeader title="运营统计" />

      {/* 控制条 */}
      <Card size="small" style={{ marginBottom: 12 }}>
        <Space wrap align="center">
          <RangePicker
            value={range}
            allowClear={false}
            onChange={(v) => {
              if (v && v[0] && v[1]) setRange([v[0], v[1]]);
            }}
            disabledDate={(d) => d && d.isAfter(dayjs())}
          />
          <Space size={4}>
            <Switch
              size="small"
              checked={includeDemo}
              onChange={setIncludeDemo}
              checkedChildren="含演示"
              unCheckedChildren="剔除演示"
            />
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              关闭时剔除演示账号数据
            </Typography.Text>
          </Space>
          <Button
            type="primary"
            loading={exportMut.isPending}
            onClick={() => exportMut.mutate()}
          >
            导出订单 CSV
          </Button>
          <Button
            loading={summaryExportMut.isPending}
            onClick={() => summaryExportMut.mutate()}
          >
            导出汇总 CSV
          </Button>
        </Space>
      </Card>

      {/* ① 概览卡 */}
      <OverviewCards />

      {/* ② 转化漏斗 */}
      <Card size="small" title="转化漏斗" style={{ marginBottom: 12 }} styles={{ body: { paddingTop: 12 } }}>
        {funnelQ.isLoading ? (
          <LoadingBlock tip="漏斗数据加载中" />
        ) : funnelQ.isError ? (
          <ErrorState message="加载失败" onRetry={() => void funnelQ.refetch()} />
        ) : (
          <FunnelChart data={funnelQ.data!} />
        )}
      </Card>

      {/* ③ 汇总统计 */}
      <Card size="small" title={`汇总统计（${from} ~ ${to}）`} style={{ marginBottom: 12 }}>
        {summaryQ.isLoading ? (
          <LoadingBlock tip="汇总数据加载中" />
        ) : summaryQ.isError ? (
          <ErrorState message="加载失败" onRetry={() => void summaryQ.refetch()} />
        ) : (
          <SummaryGroups data={summaryQ.data!} />
        )}
      </Card>

      {/* ④ 单件资产周转 */}
      <LifecycleSection />

      {/* 口径说明 */}
      <Typography.Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 16 }}>
        统计口径：出售/租赁金额不含押金与平台服务费；平台收入仅服务收支台账；租出中不计入已完成租赁。
        漏斗为同一发布批次、观察截止当前时间，不使用不同时间窗总量直接相除。
      </Typography.Text>
    </div>
  );
}

/** ① 概览卡（当前时刻快照，点击跳转对应列表）。 */
function OverviewCards() {
  const navigate = useNavigate();
  const overviewQ = useQuery({ queryKey: ['admin', 'overview'], queryFn: getAdminOverview });

  if (overviewQ.isLoading) return <LoadingBlock tip="概览加载中" />;
  if (overviewQ.isError)
    return <ErrorState message="概览加载失败" onRetry={() => void overviewQ.refetch()} />;
  const d = overviewQ.data!;

  return (
    <Row gutter={[12, 12]} style={{ marginBottom: 12 }}>
      {OVERVIEW_CARDS.map((c) => (
        <Col xs={12} sm={8} md={6} key={c.field}>
          <Card
            size="small"
            hoverable
            style={{ height: '100%' }}
            onClick={() => navigate(c.to, { state: { defaultFilter: c.hint } })}
          >
            <div style={{ fontSize: 12, color: '#8c8c8c' }}>{c.label}</div>
            <div style={{ fontSize: 22, fontWeight: 600, marginTop: 2 }}>{d[c.field] as number}</div>
          </Card>
        </Col>
      ))}
    </Row>
  );
}

/** ② 转化漏斗：阶梯条 + 各级数量与相对上一级转化率。 */
function FunnelChart({ data }: { data: StatsFunnel }) {
  const steps: Array<{ label: string; value: number }> = [
    { label: '发布商品', value: data.itemsPublished },
    { label: '审核通过', value: data.itemsApproved },
    { label: '产生咨询', value: data.consultations },
    { label: '创建订单', value: data.ordersCreated },
    { label: '接单', value: data.ordersAccepted },
    { label: '完成交接', value: data.handoversDone },
    { label: '完成 · 出售', value: data.completed['sale'] ?? 0 },
    { label: '完成 · 租赁', value: data.completed['rental'] ?? 0 },
  ];
  const base = Math.max(data.itemsPublished, 1);

  return (
    <div>
      <Typography.Text type="secondary" style={{ fontSize: 12, display: 'block', marginBottom: 12 }}>
        统计口径：统计期内发布的商品为同一批次，关联其商品/会话/订单；观察截止为当前时间。
        批次商品数 {data.batch.itemsInBatch}。
      </Typography.Text>
      <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
        {steps.map((s, i) => {
          const prev = i > 0 ? steps[i - 1].value : null;
          const rate = prev == null || prev === 0 ? '—' : `${((s.value / prev) * 100).toFixed(1)}%`;
          const pct = Math.round((s.value / base) * 100);
          return (
            <div key={s.label} style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
              <div style={{ width: 92, fontSize: 13, color: '#4b5563', flexShrink: 0 }}>{s.label}</div>
              <Progress
                percent={pct}
                showInfo={false}
                style={{ width: '100%', margin: 0, flex: 1 }}
                strokeColor="#1677ff"
              />
              <div style={{ width: 56, textAlign: 'right', fontSize: 13, fontWeight: 600, flexShrink: 0 }}>
                {s.value}
              </div>
              <div style={{ width: 64, textAlign: 'right', fontSize: 12, color: '#8c8c8c', flexShrink: 0 }}>
                {rate}
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}

/** ③ 汇总统计卡片组。 */
function SummaryGroups({ data }: { data: StatsSummary }) {
  return (
    <Row gutter={[12, 12]}>
      <Col xs={24} md={12}>
        <GroupTitle>平台用户（累计）</GroupTitle>
        <Row gutter={[12, 12]}>
          <Col span={8}><MiniStat label="注册用户" value={String(data.users.registered)} /></Col>
          <Col span={8}><MiniStat label="已认证用户" value={String(data.users.verified)} /></Col>
          <Col span={8}>
            <MiniStat
              label="认证率"
              value={
                data.users.registered === 0
                  ? '—'
                  : `${((data.users.verified / data.users.registered) * 100).toFixed(0)}%`
              }
            />
          </Col>
        </Row>
      </Col>
      <Col xs={24} md={12}>
        <GroupTitle>订单</GroupTitle>
        <Row gutter={[12, 12]}>
          <Col span={8}><MiniStat label="创建" value={String(data.orders.created)} /></Col>
          <Col span={8}><MiniStat label="完成出售" value={String(data.orders.completedSale)} /></Col>
          <Col span={8}><MiniStat label="完成租赁" value={String(data.orders.completedRental)} /></Col>
        </Row>
      </Col>
      <Col xs={24} md={12}>
        <GroupTitle>金额</GroupTitle>
        <Row gutter={[12, 12]}>
          <Col span={8}><MiniStat label="出售成交额" value={formatCentsYuan(data.amounts.saleAmountCents)} /></Col>
          <Col span={8}><MiniStat label="租赁租金" value={formatCentsYuan(data.amounts.rentAmountCents)} /></Col>
          <Col span={8}>
            <MiniStat
              label="平均日租金"
              value={data.amounts.avgDailyRentCents == null ? '—' : `${formatCentsYuan(data.amounts.avgDailyRentCents)}/天`}
            />
          </Col>
        </Row>
      </Col>
      <Col xs={24} md={12}>
        <GroupTitle>周转</GroupTitle>
        <Row gutter={[12, 12]}>
          <Col span={12}><MiniStat label="出售平均周期" value={fmtHoursToDays(data.avgCycleHours.sale)} /></Col>
          <Col span={12}><MiniStat label="首次租赁平均周期" value={fmtHoursToDays(data.avgCycleHours.firstRental)} /></Col>
        </Row>
      </Col>
      <Col xs={24} md={12}>
        <GroupTitle>平台服务</GroupTitle>
        <Row gutter={[12, 12]}>
          <Col span={8}><MiniStat label="服务收入" value={formatCentsYuan(data.platform.serviceIncomeCents)} /></Col>
          <Col span={8}><MiniStat label="服务成本" value={formatCentsYuan(data.platform.serviceCostCents)} /></Col>
          <Col span={8}>
            <MiniStat
              label="服务净额"
              value={
                data.platform.serviceCostCents === 0
                  ? '未录入成本'
                  : formatCentsYuan(data.platform.serviceNetCents)
              }
            />
          </Col>
        </Row>
      </Col>
      <Col xs={24} md={12}>
        <GroupTitle>纠纷</GroupTitle>
        <Row gutter={[12, 12]}>
          <Col span={12}><MiniStat label="纠纷数" value={String(data.disputes.count)} /></Col>
          <Col span={12}><MiniStat label="纠纷率" value={fmtPct(data.disputes.rate)} /></Col>
        </Row>
      </Col>
      <Col xs={24} md={12}>
        <GroupTitle>评价</GroupTitle>
        <Row gutter={[12, 12]} align="middle">
          <Col span={8}>
            <MiniStat label="评价数" value={String(data.reviews.count)} />
            <div style={{ marginTop: 8 }}>
              <MiniStat label="均分" value={data.reviews.avgScore == null ? '—' : data.reviews.avgScore.toFixed(1)} />
            </div>
          </Col>
          <Col span={16}>
            <StarDistribution distribution={data.reviews.distribution} />
          </Col>
        </Row>
      </Col>
      <Col xs={24} md={12}>
        <GroupTitle>AI</GroupTitle>
        <Row gutter={[12, 12]}>
          <Col span={6}><MiniStat label="调用次数" value={String(data.ai.calls)} /></Col>
          <Col span={6}><MiniStat label="成功率" value={fmtPct(data.ai.successRate)} /></Col>
          <Col span={6}>
            <MiniStat label="平均耗时" value={data.ai.avgDurationMs == null ? '—' : `${(data.ai.avgDurationMs / 1000).toFixed(2)}s`} />
          </Col>
          <Col span={6}><MiniStat label="建议采纳" value={String(data.ai.adoptions)} /></Col>
        </Row>
      </Col>
    </Row>
  );
}

function GroupTitle({ children }: { children: React.ReactNode }) {
  return (
    <Typography.Text strong style={{ fontSize: 13, display: 'block', marginBottom: 8 }}>
      {children}
    </Typography.Text>
  );
}

function MiniStat({ label, value }: { label: string; value: string }) {
  return (
    <div
      style={{
        border: '1px solid #f0f0f0',
        borderRadius: 8,
        padding: '8px 10px',
        height: '100%',
        boxSizing: 'border-box',
      }}
    >
      <div style={{ fontSize: 12, color: '#8c8c8c' }}>{label}</div>
      <div style={{ fontSize: 16, fontWeight: 600, marginTop: 2, wordBreak: 'break-all' }}>{value}</div>
    </div>
  );
}

/** 1–5 星分布：横向条形（纯 CSS）。 */
function StarDistribution({ distribution }: { distribution: Record<string, number> }) {
  const counts = [5, 4, 3, 2, 1].map((s) => ({ s, n: distribution[String(s)] ?? 0 }));
  const max = Math.max(...counts.map((c) => c.n), 1);
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
      {counts.map(({ s, n }) => (
        <div key={s} style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 12 }}>
          <span style={{ width: 28, color: '#4b5563' }}>{s} 星</span>
          <div style={{ flex: 1, background: '#f5f5f5', borderRadius: 4, height: 12 }}>
            <div
              style={{
                width: `${(n / max) * 100}%`,
                minWidth: n > 0 ? 6 : 0,
                background: '#faad14',
                borderRadius: 4,
                height: '100%',
              }}
            />
          </div>
          <span style={{ width: 32, textAlign: 'right', color: '#8c8c8c' }}>{n}</span>
        </div>
      ))}
    </div>
  );
}

/** ④ 单件资产周转：itemId 查询 → 租赁记录 + 最终出售 + 汇总条。 */
function LifecycleSection() {
  const navigate = useNavigate();
  const [input, setInput] = useState('');
  const [itemId, setItemId] = useState<string | null>(null);

  const q = useQuery({
    queryKey: ['admin', 'reports', 'lifecycle', itemId],
    queryFn: () => getItemLifecycle(itemId!),
    enabled: !!itemId,
  });

  const doQuery = () => {
    const v = input.trim();
    if (!v) return;
    setItemId(v);
  };

  const d: ItemLifecycle | undefined = q.data;
  const notFound = q.isError && (q.error as { code?: string } | null)?.code === 'NOT_FOUND';

  return (
    <Card
      size="small"
      title="单件资产周转"
      style={{ marginBottom: 12 }}
      extra={
        <Space.Compact style={{ width: 280 }}>
          <Input
            placeholder="商品 ID"
            value={input}
            onChange={(e) => setInput(e.target.value)}
            onPressEnter={doQuery}
            allowClear
          />
          <Button type="primary" onClick={doQuery} loading={q.isFetching}>
            查询
          </Button>
        </Space.Compact>
      }
    >
      {itemId == null ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="输入商品 ID 查询其租赁与出售周转" />
      ) : q.isLoading ? (
        <Spin style={{ display: 'block', margin: '32px auto' }} />
      ) : q.isError ? (
        notFound ? (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="商品不存在或无周转记录" />
        ) : (
          <ErrorState message="加载失败" onRetry={() => void q.refetch()} />
        )
      ) : !d || (d.rentals.length === 0 && !d.sale) ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="该商品暂无租赁或出售记录" />
      ) : (
        <>
          <Typography.Text type="secondary" style={{ fontSize: 12, display: 'block', marginBottom: 10 }}>
            单件资产收益归属物主；数据以确认结清为准。
          </Typography.Text>

          <Typography.Text strong style={{ fontSize: 13 }}>
            租赁记录（{d!.rentals.length}）
          </Typography.Text>
          <Table
            rowKey={(r) => r.orderNo}
            size="small"
            style={{ marginTop: 8 }}
            pagination={false}
            dataSource={d!.rentals}
            columns={[
              {
                title: '订单号',
                dataIndex: 'orderNo',
                key: 'orderNo',
                render: (v: string) => (
                  <Typography.Link onClick={() => navigate('/admin/orders')}>{v}</Typography.Link>
                ),
              },
              { title: '租期', dataIndex: 'rentDays', key: 'rentDays', width: 90, render: (v: number) => `${v} 天` },
              { title: '租金', dataIndex: 'rentCents', key: 'rentCents', width: 110, render: (v: number) => formatCentsYuan(v) },
              {
                title: '完成时间',
                dataIndex: 'completedAt',
                key: 'completedAt',
                width: 150,
                render: (v: string) => (
                  <span style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(v)}</span>
                ),
              },
            ]}
          />

          <div style={{ marginTop: 12 }}>
            <Typography.Text strong style={{ fontSize: 13 }}>
              最终出售
            </Typography.Text>
            <div style={{ marginTop: 6 }}>
              {d!.sale ? (
                <Space size={12} wrap>
                  <Typography.Link onClick={() => navigate('/admin/orders')}>{d!.sale!.orderNo}</Typography.Link>
                  <Tag color="blue">{formatCentsYuan(d!.sale!.amountCents)}</Tag>
                  <span style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(d!.sale!.completedAt)}</span>
                </Space>
              ) : (
                <Typography.Text type="secondary">尚未出售</Typography.Text>
              )}
            </div>
          </div>

          <div
            style={{
              marginTop: 12,
              padding: '8px 12px',
              background: '#fafafa',
              border: '1px solid #f0f0f0',
              borderRadius: 8,
              fontSize: 13,
            }}
          >
            累计租出 <b>{d!.totalRentDays}</b> 天 / 租金 <b>{formatCentsYuan(d!.totalRentCents)}</b>；
            生命周期收益 <b>{formatCentsYuan(d!.lifecycleTotalCents)}</b>
            {!d!.sale && '（未售出时仅展示租金部分）'}
          </div>
        </>
      )}
    </Card>
  );
}
