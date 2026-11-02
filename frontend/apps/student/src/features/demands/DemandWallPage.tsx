import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { App, Button, Card, Col, Input, Row, Select, Space, Spin, Tag, Typography } from 'antd';
import { MessageOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { listCategories, listDemands } from '@educycle/api';
import type { Category, DemandSummary } from '@educycle/api';
import { AvatarImage, EmptyState, ErrorState, LoadingBlock, PageHeader, formatCentsYuan, formatDateTime } from '@educycle/shared';
import { useSession } from '../../store/session';
import { DemandContactDrawer } from './DemandContactDrawer';
import { attrLabelMap } from './DemandForm';

const PAGE_SIZE = 10;

/**
 * 求租墙（09 §3.1）：品类/关键字筛选 + 卡片列表（宽屏 2 列、窄屏 1 列）+ 加载更多。
 * 仅展示 ACTIVE 且未过期（后端过滤）；他人需求卡片右下角「联系」直接建立会话。
 */
export function DemandWallPage() {
  const navigate = useNavigate();
  const { message } = App.useApp();
  const me = useSession((s) => s.user);
  const [categoryId, setCategoryId] = useState<string | undefined>(undefined);
  const [keyword, setKeyword] = useState('');
  const [size, setSize] = useState(PAGE_SIZE);
  const [contactTarget, setContactTarget] = useState<DemandSummary | null>(null);

  const categoriesQ = useQuery({ queryKey: ['categories'], queryFn: listCategories });
  const q = useQuery({
    queryKey: ['demands', 'wall', { categoryId, keyword, size }],
    queryFn: () =>
      listDemands({ categoryId, keyword: keyword.trim() || undefined, page: 0, size }),
  });

  const items: DemandSummary[] = q.data?.items ?? [];
  const total = q.data?.total ?? 0;

  const resetSize = () => setSize(PAGE_SIZE);

  const openContact = (d: DemandSummary) => {
    if (me?.authStatus !== 'VERIFIED') {
      message.warning('完成校园认证后即可联系求租者');
      navigate('/verification');
      return;
    }
    setContactTarget(d);
  };

  return (
    <div style={{ maxWidth: 960, margin: '0 auto' }}>
      <PageHeader
        title="求租墙"
        extra={
          <Button type="primary" onClick={() => navigate('/demands/new')}>
            发布求租
          </Button>
        }
      />

      <Space wrap style={{ marginBottom: 12 }}>
        <Select
          placeholder="按品类筛选"
          allowClear
          value={categoryId}
          onChange={(v) => {
            setCategoryId(v);
            resetSize();
          }}
          options={categoriesQ.data?.map((c) => ({ label: c.name, value: c.id }))}
          style={{ width: 160 }}
          size="small"
        />
        <Input.Search
          placeholder="搜索标题/用途"
          allowClear
          value={keyword}
          onChange={(e) => {
            setKeyword(e.target.value);
            resetSize();
          }}
          style={{ width: 220 }}
          size="small"
        />
      </Space>

      {q.isLoading ? (
        <LoadingBlock tip="求租需求加载中" />
      ) : q.isError ? (
        <ErrorState message="加载失败" onRetry={() => void q.refetch()} />
      ) : items.length === 0 ? (
        <EmptyState description="暂无生效中的求租需求">
          <Button type="primary" onClick={() => navigate('/demands/new')}>
            发布第一个求租
          </Button>
        </EmptyState>
      ) : (
        <>
          <Row gutter={[12, 12]}>
            {items.map((d) => (
              <Col xs={24} md={12} key={d.id}>
                <DemandWallCard
                  d={d}
                  categories={categoriesQ.data}
                  isMine={!!me && d.publisher?.id === me.id}
                  onClick={() => navigate(`/demands/${d.id}`)}
                  onContact={() => openContact(d)}
                />
              </Col>
            ))}
          </Row>
          {items.length < total && (
            <div style={{ textAlign: 'center', marginTop: 12 }}>
              <Button loading={q.isFetching} onClick={() => setSize((s) => s + PAGE_SIZE)}>
                加载更多（剩余 {total - items.length}）
              </Button>
            </div>
          )}
          {q.isFetching && !q.isLoading && (
            <Spin size="small" style={{ display: 'block', margin: '12px auto' }} />
          )}
        </>
      )}

      {contactTarget && (
        <DemandContactDrawer
          open
          demand={contactTarget}
          onClose={() => setContactTarget(null)}
        />
      )}
    </div>
  );
}

/** 求租墙卡片：标题/品类/日期区间/最高日租/属性摘要/发布者 + 右下角「联系」。 */
function DemandWallCard({
  d,
  categories,
  isMine,
  onClick,
  onContact,
}: {
  d: DemandSummary;
  categories: Category[] | undefined;
  isMine: boolean;
  onClick: () => void;
  onContact: () => void;
}) {
  const labels = attrLabelMap(categories, d.categoryId);
  const attrs = Object.entries(d.requiredAttrs ?? {});
  const shown = attrs.slice(0, 2);
  const extra = attrs.length - shown.length;

  return (
    <Card
      size="small"
      hoverable
      onClick={onClick}
      styles={{ body: { display: 'flex', flexDirection: 'column', gap: 8 } }}
    >
      <div style={{ display: 'flex', alignItems: 'flex-start', gap: 8 }}>
        <Typography.Text strong ellipsis style={{ fontSize: 15, flex: 1 }} title={d.title}>
          {d.title}
        </Typography.Text>
        <Tag color="geekblue" style={{ flexShrink: 0 }}>
          {d.categoryName}
        </Tag>
      </div>
      <div style={{ fontSize: 13, color: '#4b5563' }}>
        {d.startDate} ~ {d.returnDate} · 最高日租 ≤ {formatCentsYuan(d.maxDailyRentCents)}/天
      </div>
      {attrs.length > 0 && (
        <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
          {shown.map(([k, v]) => (
            <Tag key={k} style={{ marginInlineEnd: 0 }}>
              {labels.get(k) ?? k}: {v}
            </Tag>
          ))}
          {extra > 0 && <Tag style={{ marginInlineEnd: 0 }}>+{extra}</Tag>}
        </div>
      )}
      <div style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 12, color: '#8c8c8c' }}>
        <AvatarImage fileId={d.publisher?.avatarFileId} size={24} />
        <span>{d.publisher?.nickname ?? '—'}</span>
        <span style={{ marginLeft: 'auto' }}>{formatDateTime(d.createdAt)}</span>
      </div>
      {!isMine && (
        <div style={{ display: 'flex', justifyContent: 'flex-end' }}>
          <Button
            size="small"
            type="primary"
            icon={<MessageOutlined />}
            onClick={(e) => {
              e.stopPropagation();
              onContact();
            }}
          >
            联系
          </Button>
        </div>
      )}
    </Card>
  );
}
