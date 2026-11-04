import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Badge, Button, Card, List, Space, Tabs, Typography } from 'antd';
import { CheckOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import {
  getUnreadCount,
  listNotifications,
  markAllNotificationsRead,
  markNotificationRead,
} from '@educycle/api';
import type { NotificationItem } from '@educycle/api';
import {
  EmptyState,
  ErrorState,
  LoadingBlock,
  NOTIFICATION_REF_META,
  PageHeader,
  StatusTag,
  formatDateTime,
} from '@educycle/shared';

const SIZE = 20;

/** 通知跳转（05 §3.3）：按 refType 映射；无 ref 留在通知页。 */
function refPath(n: NotificationItem): string | null {
  if (!n.refType || !n.refId) return null;
  switch (n.refType) {
    case 'TICKET':
      return `/tickets/${n.refId}`;
    case 'ORDER':
      return `/orders/${n.refId}`;
    case 'ITEM':
      return `/items/${n.refId}`;
    case 'FUND':
      // 通知 ref 为款项 ID，无“款项 → 订单”查询接口；进订单列表核对
      return '/orders';
    case 'CASE':
      return `/cases/${n.refId}`;
    case 'SANCTION':
      return '/sanctions';
    case 'VERIFICATION':
      return '/verification';
    case 'DEMAND':
      return `/demands/${n.refId}`;
    default:
      return null;
  }
}

/**
 * 通知中心（05 §3.3）：全部/未读筛选；行点击标记已读并按 refType 跳转；
 * “全部已读”后列表与角标同步（TopBar 角标独立轮询在本页停用，以页面数据为准）。
 */
export function NotificationsPage() {
  const navigate = useNavigate();
  const { message } = App.useApp();
  const queryClient = useQueryClient();
  const [filter, setFilter] = useState<'all' | 'unread'>('all');
  const [page, setPage] = useState(0);

  const listQ = useQuery({
    queryKey: ['notifications', 'list', filter, page],
    queryFn: () => listNotifications({ unreadOnly: filter === 'unread', page, size: SIZE }),
  });

  // 全局通知未读：决定“全部已读”可用性（不只检查当前页，05 §5.3）
  const unreadQ = useQuery({
    queryKey: ['notifications', 'unread-count'],
    queryFn: getUnreadCount,
  });

  const readMut = useMutation({
    mutationFn: markNotificationRead,
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['notifications'] });
    },
    onError: (err) => {
      message.error(err instanceof Error ? err.message : '标记已读失败');
    },
  });

  const readAllMut = useMutation({
    mutationFn: markAllNotificationsRead,
    onSuccess: () => {
      message.success('已全部标记为已读');
      void queryClient.invalidateQueries({ queryKey: ['notifications'] });
    },
    onError: (err) => {
      message.error(err instanceof Error ? err.message : '操作失败，请重试');
    },
  });

  const onRowClick = (n: NotificationItem) => {
    if (!n.readAt) readMut.mutate(n.id);
    const path = refPath(n);
    if (path) navigate(path);
  };

  // 离开页面：TopBar 角标独立轮询恢复，先同步一次
  useEffect(
    () => () => {
      void queryClient.invalidateQueries({ queryKey: ['notifications', 'unread-count'] });
    },
    [queryClient],
  );

  const items = listQ.data?.items ?? [];
  const total = listQ.data?.total ?? 0;
  const hasMore = items.length < total;
  // 全局未读未知时退回当前页判定
  const globalUnread = unreadQ.data
    ? unreadQ.data.count
    : items.some((n) => !n.readAt)
      ? 1
      : items.length > 0
        ? 0
        : 1;

  return (
    <div style={{ maxWidth: 760, margin: '0 auto' }}>
      <PageHeader
        title="通知中心"
        extra={
          <Button
            icon={<CheckOutlined />}
            onClick={() => readAllMut.mutate()}
            loading={readAllMut.isPending}
            disabled={globalUnread === 0}
          >
            全部已读
          </Button>
        }
      />
      <Card size="small">
        <Tabs
          activeKey={filter}
          onChange={(k) => {
            setFilter(k as 'all' | 'unread');
            setPage(0);
          }}
          items={[
            { key: 'all', label: '全部' },
            { key: 'unread', label: '未读' },
          ]}
        />
        {listQ.isLoading ? (
          <LoadingBlock tip="通知加载中" />
        ) : listQ.isError ? (
          <ErrorState message={listQ.error.message} onRetry={() => void listQ.refetch()} />
        ) : items.length === 0 ? (
          <EmptyState description={filter === 'unread' ? '没有未读通知' : '还没有通知'} />
        ) : (
          <>
            <List
              dataSource={items}
              renderItem={(n) => (
                <List.Item
                  style={{ padding: '12px 4px', cursor: 'pointer' }}
                  onClick={() => onRowClick(n)}
                  extra={
                    <Typography.Text type="secondary" style={{ fontSize: 12, flexShrink: 0 }}>
                      {formatDateTime(n.createdAt, false)}
                    </Typography.Text>
                  }
                >
                  <Space align="start" size={10} style={{ width: '100%' }}>
                    {!n.readAt ? (
                      <Badge style={{ marginTop: 8 }} />
                    ) : (
                      <span style={{ width: 6, display: 'inline-block', marginTop: 8 }} />
                    )}
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <Space size={8} wrap>
                        <Typography.Text strong>{n.title}</Typography.Text>
                        {n.refType ? <StatusTag value={n.refType} meta={NOTIFICATION_REF_META} /> : null}
                      </Space>
                      <div
                        style={{
                          color: n.readAt ? 'rgba(0,0,0,.65)' : 'rgba(0,0,0,.88)',
                          fontSize: 13,
                          display: '-webkit-box',
                          WebkitLineClamp: 2,
                          WebkitBoxOrient: 'vertical',
                          overflow: 'hidden',
                        }}
                      >
                        {n.body}
                      </div>
                    </div>
                  </Space>
                </List.Item>
              )}
            />
            {hasMore && (
              <div style={{ textAlign: 'center', marginTop: 12 }}>
                <Button loading={listQ.isFetching} onClick={() => setPage((p) => p + 1)}>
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
