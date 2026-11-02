import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Card, Rate, Space, Spin, Tag, Typography } from 'antd';
import { useNavigate, useParams } from 'react-router-dom';
import { errorCode, getUserProfile, listUserReviews } from '@educycle/api';
import { AvatarImage, EmptyState, ErrorState, LoadingBlock, ORDER_TYPE_META, formatDateTime } from '@educycle/shared';

const PAGE_SIZE = 10;

const is404 = (e: unknown) => errorCode(e) === 'NOT_FOUND';

/**
 * 用户公开评价页（10 §3.1）：头部头像+昵称+均分（5 星、1 位小数）+评价数，
 * 列表仅 VISIBLE，加载更多；用户不存在显示 404 空状态。
 */
export function UserReviewsPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const [size, setSize] = useState(PAGE_SIZE);

  const profileQ = useQuery({
    queryKey: ['user-profile', id],
    queryFn: () => getUserProfile(id),
    enabled: !!id,
  });
  const reviewsQ = useQuery({
    queryKey: ['user-reviews', id, size],
    queryFn: () => listUserReviews(id, 0, size),
    enabled: !!id,
  });

  if (is404(profileQ.error) || is404(reviewsQ.error)) {
    return <EmptyState description="用户不存在" />;
  }

  if (profileQ.isLoading || reviewsQ.isLoading) {
    return <LoadingBlock tip="评价加载中" />;
  }
  if (profileQ.isError || reviewsQ.isError) {
    return (
      <ErrorState
        message="加载失败"
        onRetry={() => {
          void profileQ.refetch();
          void reviewsQ.refetch();
        }}
      />
    );
  }

  const profile = profileQ.data!;
  const reviews = reviewsQ.data!;
  const total = reviews.count;

  return (
    <div style={{ maxWidth: 720, margin: '0 auto' }}>
      {/* 用户头部 */}
      <Card size="small" style={{ marginBottom: 16 }}>
        <Space align="center" size={14}>
          <AvatarImage fileId={profile.avatarFileId} size={48} />
          <div>
            <Space size={8} wrap>
              <span style={{ fontWeight: 600, fontSize: 15 }}>{profile.nickname}</span>
              {profile.verified && <Tag color="success">已认证</Tag>}
              <Typography.Link style={{ fontSize: 12 }} onClick={() => navigate(`/users/${id}`)}>
                查看主页
              </Typography.Link>
            </Space>
            <Space size={6} align="center" style={{ marginTop: 4 }}>
              <Rate disabled allowHalf value={reviews.avgScore} style={{ fontSize: 13 }} />
              <Typography.Text strong style={{ color: '#faad14' }}>
                {reviews.avgScore.toFixed(1)}
              </Typography.Text>
              <span style={{ fontSize: 12, color: '#8c8c8c' }}>（{total} 条评价）</span>
            </Space>
          </div>
        </Space>
      </Card>

      {/* 评价列表 */}
      {reviews.items.length === 0 ? (
        <EmptyState description="还没有评价" />
      ) : (
        <>
          {reviews.items.map((r, i) => {
            const t = ORDER_TYPE_META[r.orderType];
            return (
              <Card key={`${r.createdAt}-${i}`} size="small" style={{ marginBottom: 12 }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                  <Rate disabled value={r.score} style={{ fontSize: 14 }} />
                  {r.content && (
                    <Typography.Text style={{ flex: 1, fontSize: 14 }}>{r.content}</Typography.Text>
                  )}
                </div>
                <div
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    marginTop: 8,
                    fontSize: 12,
                    color: '#8c8c8c',
                  }}
                >
                  {t && <Tag color={t.color} style={{ marginInlineEnd: 8 }}>{t.label}</Tag>}
                  <span style={{ marginLeft: 'auto' }}>{formatDateTime(r.createdAt)}</span>
                </div>
              </Card>
            );
          })}
          {size < total && (
            <div style={{ textAlign: 'center', marginTop: 8 }}>
              <Button loading={reviewsQ.isFetching} onClick={() => setSize((s) => s + PAGE_SIZE)}>
                加载更多（剩余 {total - size}）
              </Button>
            </div>
          )}
          {reviewsQ.isFetching && (
            <Spin size="small" style={{ display: 'block', margin: '12px auto' }} />
          )}
        </>
      )}
    </div>
  );
}
