import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Card, Col, Divider, Rate, Row, Space, Tabs, Tag, Typography } from 'antd';
import { ArrowLeftOutlined, StarFilled } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import { errorCode, getUserProfile, listUserDemands, listUserItems, listUserReviews } from '@educycle/api';
import {
  AvatarImage,
  EmptyState,
  ErrorState,
  ItemCard,
  LoadingBlock,
  ORDER_TYPE_META,
  PageHeader,
  formatCentsYuan,
  formatDateTime,
} from '@educycle/shared';

const PAGE_SIZE = 6;

const is404 = (e: unknown) => errorCode(e) === 'NOT_FOUND';

/**
 * 公开用户主页（10 §3）：昵称/头像/认证/评分 + 在售在租商品 + 活跃求租 + 评价。
 * 只展示公开内容；已售/下架商品、结束求租不展示。
 */
export function UserHomePage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const [tab, setTab] = useState('items');
  const [itemSize, setItemSize] = useState(PAGE_SIZE);
  const [demandSize, setDemandSize] = useState(PAGE_SIZE);

  const profileQ = useQuery({
    queryKey: ['user-profile', id],
    queryFn: () => getUserProfile(id),
    enabled: !!id,
  });
  const reviewsQ = useQuery({
    queryKey: ['user-reviews', id, 'home'],
    queryFn: () => listUserReviews(id, 0, 5),
    enabled: !!id,
  });
  const itemsQ = useQuery({
    queryKey: ['user-items', id, itemSize],
    queryFn: () => listUserItems(id, 0, itemSize),
    enabled: !!id,
  });
  const demandsQ = useQuery({
    queryKey: ['user-demands', id, demandSize],
    queryFn: () => listUserDemands(id, 0, demandSize),
    enabled: !!id,
  });

  if (is404(profileQ.error) || is404(reviewsQ.error)) {
    return <EmptyState description="用户不存在" />;
  }
  if (profileQ.isLoading || reviewsQ.isLoading || itemsQ.isLoading || demandsQ.isLoading) {
    return <LoadingBlock tip="用户主页加载中" />;
  }
  if (profileQ.isError || reviewsQ.isError || itemsQ.isError || demandsQ.isError) {
    return (
      <ErrorState
        message="加载失败"
        onRetry={() => {
          void profileQ.refetch();
          void reviewsQ.refetch();
          void itemsQ.refetch();
          void demandsQ.refetch();
        }}
      />
    );
  }

  const profile = profileQ.data!;
  const reviews = reviewsQ.data!;
  const items = itemsQ.data!;
  const demands = demandsQ.data!;
  const avg = reviews.avgScore ?? 0;

  return (
    <div style={{ maxWidth: 960, margin: '0 auto' }}>
      <PageHeader
        title={
          <Space size={8} wrap>
            <Button
              type="text"
              icon={<ArrowLeftOutlined />}
              onClick={() => navigate(-1)}
              style={{ padding: '0 4px' }}
            />
            用户主页
          </Space>
        }
      />

      <Card size="small" style={{ marginBottom: 16 }}>
        <Space align="center" size={18} wrap>
          <AvatarImage fileId={profile.avatarFileId} size={64} />
          <div style={{ flex: 1, minWidth: 200 }}>
            <Space size={8} wrap>
              <Typography.Text strong style={{ fontSize: 20 }}>
                {profile.nickname}
              </Typography.Text>
              {profile.verified && <Tag color="success">已认证</Tag>}
            </Space>
            <div style={{ marginTop: 6 }}>
              <Space size={6} align="center">
                <Rate disabled allowHalf value={avg} style={{ fontSize: 14 }} />
                <Typography.Text strong style={{ color: '#faad14' }}>
                  {avg.toFixed(1)}
                </Typography.Text>
                <Typography.Link onClick={() => setTab('reviews')}>
                  {reviews.count} 条评价
                </Typography.Link>
              </Space>
            </div>
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              加入于 {formatDateTime(profile.createdAt)}
            </Typography.Text>
          </div>
          <Space size={24} style={{ textAlign: 'center' }}>
            <div>
              <div style={{ fontSize: 20, fontWeight: 600 }}>{items.total}</div>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                在售/在租
              </Typography.Text>
            </div>
            <div>
              <div style={{ fontSize: 20, fontWeight: 600 }}>{demands.total}</div>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                活跃求租
              </Typography.Text>
            </div>
            <div>
              <div style={{ fontSize: 20, fontWeight: 600 }}>{reviews.count}</div>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                评价
              </Typography.Text>
            </div>
          </Space>
        </Space>
      </Card>

      <Card size="small">
        <Tabs
          activeKey={tab}
          onChange={setTab}
          items={[
            {
              key: 'items',
              label: `在售/在租（${items.total}）`,
              children:
                items.items.length === 0 ? (
                  <EmptyState description="暂无在售或在租商品" />
                ) : (
                  <>
                    <Row gutter={[12, 12]}>
                      {items.items.map((it) => (
                        <Col xs={12} sm={8} md={8} key={it.id}>
                          <ItemCard item={it} onClick={() => navigate(`/items/${it.id}`)} />
                        </Col>
                      ))}
                    </Row>
                    {items.items.length < items.total && (
                      <div style={{ textAlign: 'center', marginTop: 12 }}>
                        <Button loading={itemsQ.isFetching} onClick={() => setItemSize((s) => s + PAGE_SIZE)}>
                          加载更多
                        </Button>
                      </div>
                    )}
                  </>
                ),
            },
            {
              key: 'demands',
              label: `求租（${demands.total}）`,
              children:
                demands.items.length === 0 ? (
                  <EmptyState description="暂无进行中的求租" />
                ) : (
                  <>
                    <Space direction="vertical" size={10} style={{ width: '100%' }}>
                      {demands.items.map((d) => (
                        <Card
                          key={d.id}
                          size="small"
                          hoverable
                          onClick={() => navigate(`/demands/${d.id}`)}
                        >
                          <Space direction="vertical" size={6} style={{ width: '100%' }}>
                            <Space size={8} wrap>
                              <Typography.Text strong style={{ fontSize: 15 }}>
                                {d.title}
                              </Typography.Text>
                              <Tag color="geekblue">{d.categoryName}</Tag>
                            </Space>
                            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                              {d.startDate} ~ {d.returnDate} · 最高日租{' '}
                              {formatCentsYuan(d.maxDailyRentCents)}/天
                            </Typography.Text>
                            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                              发布于 {formatDateTime(d.createdAt)}
                            </Typography.Text>
                          </Space>
                        </Card>
                      ))}
                    </Space>
                    {demands.items.length < demands.total && (
                      <div style={{ textAlign: 'center', marginTop: 12 }}>
                        <Button loading={demandsQ.isFetching} onClick={() => setDemandSize((s) => s + PAGE_SIZE)}>
                          加载更多
                        </Button>
                      </div>
                    )}
                  </>
                ),
            },
            {
              key: 'reviews',
              label: `评价（${reviews.count}）`,
              children:
                reviews.items.length === 0 ? (
                  <EmptyState description="还没有评价" />
                ) : (
                  <>
                    <Space direction="vertical" size={10} style={{ width: '100%' }}>
                      {reviews.items.map((r, i) => {
                        const t = ORDER_TYPE_META[r.orderType];
                        return (
                          <Card key={`${r.createdAt}-${i}`} size="small">
                            <Space size={8} align="start">
                              <Rate disabled value={r.score} style={{ fontSize: 14 }} />
                              {r.content && (
                                <Typography.Text style={{ fontSize: 14 }}>{r.content}</Typography.Text>
                              )}
                            </Space>
                            <div style={{ marginTop: 6, fontSize: 12, color: '#8c8c8c' }}>
                              {t && <Tag color={t.color}>{t.label}</Tag>}
                              {formatDateTime(r.createdAt)}
                            </div>
                          </Card>
                        );
                      })}
                    </Space>
                    <div style={{ textAlign: 'center', marginTop: 12 }}>
                      <Button onClick={() => navigate(`/users/${id}/reviews`)}>查看全部评价</Button>
                    </div>
                  </>
                ),
            },
          ]}
        />
      </Card>

      {reviews.count > 0 && (
        <div style={{ marginTop: 12, textAlign: 'center' }}>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            <StarFilled style={{ color: '#faad14' }} /> 评价仅来自已完成订单
          </Typography.Text>
        </div>
      )}
      <Divider />
    </div>
  );
}
