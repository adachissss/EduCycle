import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Empty, Spin, Tabs, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import { listMyCases } from '@educycle/api';
import type { MyCaseListItem } from '@educycle/api';
import {
  CASE_KIND_META,
  CASE_STATUS_META,
  CASE_TARGET_TYPE_META,
  LoadingBlock,
  ErrorState,
  PageHeader,
  REASON_TYPE_META,
  StatusTag,
  formatDateTime,
} from '@educycle/shared';

const PAGE_SIZE = 20;

/** 目标展示（列表数据不含标题，详情内解析）。 */
function targetText(c: MyCaseListItem): string {
  if (c.refType === 'ORDER' || c.orderId) return `订单 #${c.refId ?? c.orderId}`;
  if (c.refType === 'USER') return `用户 #${c.refId}`;
  if (c.refType === 'MESSAGE') return '聊天消息';
  const t = c.refType ? CASE_TARGET_TYPE_META[c.refType] : null;
  return `${t?.label ?? '对象'} #${c.refId}`;
}

/** 我的案件（08 §3.2）：我发起的 / 涉及我的。 */
export function MyCasesPage() {
  const navigate = useNavigate();
  const [tab, setTab] = useState<'REPORTED' | 'INVOLVED'>('REPORTED');
  const [size, setSize] = useState(PAGE_SIZE);

  const q = useQuery({
    queryKey: ['cases', 'mine', { tab, size }],
    queryFn: () => listMyCases({ tab, page: 0, size }),
  });

  const items = q.data?.items ?? [];
  const total = q.data?.total ?? 0;

  return (
    <div style={{ maxWidth: 880, margin: '0 auto' }}>
      <PageHeader title="我的案件" />

      <Tabs
        activeKey={tab}
        onChange={(k) => {
          setTab(k as 'REPORTED' | 'INVOLVED');
          setSize(PAGE_SIZE);
        }}
        items={[
          { key: 'REPORTED', label: '我发起的' },
          { key: 'INVOLVED', label: '涉及我的' },
        ]}
        style={{ marginBottom: 8 }}
      />

      {q.isLoading ? (
        <LoadingBlock tip="案件加载中" />
      ) : q.isError ? (
        <ErrorState message="案件加载失败" onRetry={() => void q.refetch()} />
      ) : items.length === 0 ? (
        <Empty description="没有相关案件" />
      ) : (
        <>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            {items.map((c) => (
              <div
                key={c.id}
                onClick={() => navigate(`/cases/${c.id}`)}
                style={{
                  background: '#fff',
                  borderRadius: 12,
                  padding: 12,
                  cursor: 'pointer',
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'flex-start',
                  gap: 10,
                  flexWrap: 'wrap',
                }}
              >
                <div style={{ minWidth: 0, flex: 1 }}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                    <StatusTag value={c.kind} meta={CASE_KIND_META} />
                    <StatusTag value={c.status} meta={CASE_STATUS_META} />
                    <Typography.Text strong style={{ fontSize: 13 }}>
                      {REASON_TYPE_META[c.reasonType]?.label ?? c.reasonType}
                    </Typography.Text>
                  </div>
                  <Typography.Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 4 }}>
                    {targetText(c)} · 案件 #{c.id}
                  </Typography.Text>
                  {c.description && (
                    <Typography.Text type="secondary" ellipsis style={{ fontSize: 12, display: 'block', marginTop: 2, maxWidth: 420 }}>
                      {c.description}
                    </Typography.Text>
                  )}
                </div>
                <Typography.Text type="secondary" style={{ fontSize: 12, flexShrink: 0 }}>
                  {formatDateTime(c.createdAt)}
                </Typography.Text>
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
          {q.isFetching && !q.isLoading && <Spin size="small" style={{ display: 'block', margin: '12px auto' }} />}
        </>
      )}
    </div>
  );
}
