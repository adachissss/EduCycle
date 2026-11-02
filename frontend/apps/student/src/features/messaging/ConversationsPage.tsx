import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Badge, Button, Card, Image, List, Space, Tag, Typography } from 'antd';
import { RightOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { listConversations } from '@educycle/api';
import type { Conversation } from '@educycle/api';
import {
  AvatarImage,
  CONVERSATION_KIND_META,
  EmptyState,
  ErrorState,
  LoadingBlock,
  PageHeader,
  StatusTag,
  formatDateTime,
  useFileUrl,
} from '@educycle/shared';

const SIZE = 20;

/** 最近一条消息摘要：隐藏占位 / 图片 / 文本（截断）。 */
function lastMessagePreview(conv: Conversation): string {
  const m = conv.lastMessage;
  if (!m) return '暂无消息，说点什么吧';
  if (m.hidden) return '[已隐藏消息]';
  if (m.type === 'IMAGE') return '[图片]';
  return m.text ?? '[图片]';
}

/**
 * 会话列表（05 §3.1）：按最近消息倒序；未读角标；加载更多。
 * 点击进入详情（未读清零以详情页已读为准，不在此处清零）。
 */
export function ConversationsPage() {
  const navigate = useNavigate();
  const [page, setPage] = useState(0);

  const listQ = useQuery({
    queryKey: ['conversations', 'list', page],
    queryFn: () => listConversations({ page, size: SIZE }),
  });

  const items = listQ.data?.items ?? [];
  const total = listQ.data?.total ?? 0;
  const hasMore = items.length < total;

  return (
    <div style={{ maxWidth: 760, margin: '0 auto' }}>
      <PageHeader title="消息" />
      <Card size="small">
        {listQ.isLoading ? (
          <LoadingBlock tip="会话加载中" />
        ) : listQ.isError ? (
          <ErrorState message={listQ.error.message} onRetry={() => void listQ.refetch()} />
        ) : items.length === 0 ? (
          <EmptyState description="还没有会话，去商品市场逛逛">
            <Button type="primary" onClick={() => navigate('/items')}>
              去逛逛
            </Button>
          </EmptyState>
        ) : (
          <>
            <List
              itemLayout="horizontal"
              dataSource={items}
              renderItem={(conv) => (
                <List.Item
                  style={{ padding: '14px 4px', cursor: 'pointer' }}
                  onClick={() => navigate(`/conversations/${conv.id}`)}
                  extra={
                    <Typography.Text
                      type="secondary"
                      style={{ fontSize: 12, flexShrink: 0, marginInlineStart: 8 }}
                    >
                      {formatDateTime(conv.lastMessage?.createdAt, false)}
                    </Typography.Text>
                  }
                >
                  {/* 头像固定尺寸不收缩，与文字区保持 12px 间距（List.Item 为 flex 容器，无默认 gap） */}
                  <span style={{ flexShrink: 0, marginInlineEnd: 12, display: 'inline-flex' }}>
                    <AvatarImage fileId={conv.partner.avatarFileId} size={44} />
                  </span>
                  <List.Item.Meta
                    title={
                      <Space size={8}>
                        <Typography.Text strong ellipsis style={{ maxWidth: 220, minWidth: 0 }}>
                          {conv.partner.nickname}
                        </Typography.Text>
                        <StatusTag value={conv.kind} meta={CONVERSATION_KIND_META} />
                      </Space>
                    }
                    description={
                      <Space direction="vertical" size={2} style={{ width: '100%' }}>
                        <ConversationTarget conv={conv} />
                        <Typography.Text
                          type={conv.unreadCount > 0 ? undefined : 'secondary'}
                          strong={conv.unreadCount > 0}
                          ellipsis
                          style={{ maxWidth: '100%', fontSize: 13 }}
                        >
                          {lastMessagePreview(conv)}
                        </Typography.Text>
                      </Space>
                    }
                  />
                  {conv.unreadCount > 0 && <Badge count={conv.unreadCount} size="small" offset={[4, -2]} />}
                </List.Item>
              )}
            />
            {hasMore && (
              <div style={{ textAlign: 'center', marginTop: 12 }}>
                <Button
                  loading={listQ.isFetching}
                  onClick={() => setPage((p) => p + 1)}
                >
                  加载更多
                </Button>
              </div>
            )}
          </>
        )}
      </Card>
    </div>
  );
}

/** 关联对象行：商品（标题+缩略图）或订单号。 */
function ConversationTarget({ conv }: { conv: Conversation }) {
  const { url } = useFileUrl(conv.item?.imageFileId ?? null);
  if (conv.item) {
    return (
      <Space size={6}>
        {url ? (
          <Image src={url} width={20} height={20} preview={false} style={{ objectFit: 'cover', borderRadius: 4 }} />
        ) : null}
        <Typography.Text type="secondary" ellipsis style={{ maxWidth: 240, minWidth: 0, fontSize: 12 }}>
          {conv.item.title}
        </Typography.Text>
        <RightOutlined style={{ fontSize: 10, color: '#bfbfbf', flexShrink: 0 }} />
      </Space>
    );
  }
  if (conv.order) {
    // 长订单号窄屏下省略截断，避免换行撑高或与右侧时间重叠
    return (
      <Typography.Text type="secondary" ellipsis style={{ fontSize: 12, maxWidth: '100%' }}>
        订单 {conv.order.orderNo || conv.order.id}
      </Typography.Text>
    );
  }
  if (conv.sourceDemand) {
    return (
      <Space size={6} style={{ maxWidth: '100%', minWidth: 0 }}>
        <Tag color="geekblue" style={{ marginInlineEnd: 0 }}>
          求租
        </Tag>
        <Typography.Text type="secondary" ellipsis style={{ maxWidth: 220, minWidth: 0, fontSize: 12 }}>
          {conv.sourceDemand.title}
        </Typography.Text>
      </Space>
    );
  }
  return null;
}
