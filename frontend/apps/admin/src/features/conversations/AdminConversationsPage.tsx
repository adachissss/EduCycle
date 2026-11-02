import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Card, Image, Input, Select, Space, Table, Tag, Typography } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useNavigate } from 'react-router-dom';
import { listAdminConversations, listAdminUsers } from '@educycle/api';
import type { AdminConversationItem } from '@educycle/api';
import {
  CONVERSATION_KIND_META,
  LoadingBlock,
  PageHeader,
  StatusTag,
  formatDateTime,
  useFileUrl,
} from '@educycle/shared';

const SIZE = 20;

function lastMessagePreview(conv: AdminConversationItem): string {
  const m = conv.lastMessage;
  if (!m) return '暂无消息';
  if (m.hidden) return '[已隐藏消息]';
  if (m.type === 'IMAGE') return '[图片]';
  return m.text ?? '[图片]';
}

/**
 * 会话监管列表（05 §3.4）：类型/参与者筛选（参与者经用户搜索选择）；
 * 服务端分页；只读监管，进入详情页处理消息。
 */
export function AdminConversationsPage() {
  const navigate = useNavigate();
  const [kind, setKind] = useState<'ALL' | 'ITEM' | 'ORDER' | 'DEMAND'>('ALL');
  const [participantId, setParticipantId] = useState<string | undefined>(undefined);
  const [participantKw, setParticipantKw] = useState('');
  const [page, setPage] = useState(0);

  const listQ = useQuery({
    queryKey: ['admin', 'conversations', { kind, participantId, page, size: SIZE }],
    queryFn: () =>
      listAdminConversations({
        kind: kind === 'ALL' ? undefined : kind,
        participantId,
        page,
        size: SIZE,
      }),
  });

  // 参与者搜索：用户名/昵称 → 选择后传 participantId
  const usersQ = useQuery({
    queryKey: ['admin', 'users', 'search', participantKw],
    queryFn: () => listAdminUsers({ keyword: participantKw, page: 0, size: 10 }),
    enabled: participantKw.length > 0,
  });

  const columns: ColumnsType<AdminConversationItem> = [
    {
      title: '类型',
      dataIndex: 'kind',
      width: 110,
      render: (v: string) => <StatusTag value={v} meta={CONVERSATION_KIND_META} />,
    },
    {
      title: '关联对象',
      key: 'target',
      width: 220,
      render: (_: unknown, conv) => {
        if (conv.item) {
          return (
            <Space size={6}>
              <ItemThumb fileId={conv.item.imageFileId} />
              <Typography.Text ellipsis style={{ maxWidth: 160 }}>
                {conv.item.title}
              </Typography.Text>
            </Space>
          );
        }
        if (conv.order) {
          return (
            <Typography.Text type="secondary">
              订单 {conv.order.orderNo || conv.order.id}
            </Typography.Text>
          );
        }
        if (conv.sourceDemand) {
          return (
            <Space size={6}>
              <Tag color="geekblue" style={{ marginInlineEnd: 0 }}>
                求租
              </Tag>
              <Typography.Text ellipsis style={{ maxWidth: 140 }}>
                {conv.sourceDemand.title}
              </Typography.Text>
            </Space>
          );
        }
        return '—';
      },
    },
    {
      title: '参与者 1',
      key: 'p1',
      width: 140,
      render: (_: unknown, conv) => (
        <ParticipantCell name={conv.participant1.nickname} />
      ),
    },
    {
      title: '参与者 2',
      key: 'p2',
      width: 140,
      render: (_: unknown, conv) => <ParticipantCell name={conv.participant2.nickname} />,
    },
    {
      title: '最近消息',
      key: 'last',
      render: (_: unknown, conv) => (
        <Typography.Text type="secondary" ellipsis style={{ maxWidth: 260 }}>
          {lastMessagePreview(conv)}
        </Typography.Text>
      ),
    },
    {
      title: '创建时间',
      dataIndex: 'createdAt',
      width: 150,
      render: (v: string) => formatDateTime(v),
    },
    {
      title: '操作',
      key: 'ops',
      width: 90,
      fixed: 'right',
      render: (_: unknown, conv) => (
        <Button size="small" onClick={() => navigate(`/admin/conversations/${conv.id}`)}>
          详情
        </Button>
      ),
    },
  ];

  return (
    <div>
      <PageHeader title="会话监管" />
      <Card size="small">
        <Space wrap style={{ marginBottom: 12 }}>
          <Select
            value={kind}
            style={{ width: 130 }}
            onChange={(v) => {
              setKind(v);
              setPage(0);
            }}
            options={[
              { label: '全部类型', value: 'ALL' },
              { label: '商品咨询', value: 'ITEM' },
              { label: '订单会话', value: 'ORDER' },
              { label: '求租沟通', value: 'DEMAND' },
            ]}
          />
          <Select
            showSearch
            allowClear
            placeholder="搜索用户（用户名/昵称）"
            style={{ width: 240 }}
            value={participantId}
            searchValue={participantKw}
            filterOption={false}
            onSearch={(v) => setParticipantKw(v)}
            onSelect={(v) => {
              setParticipantId(v as string);
              setPage(0);
            }}
            onClear={() => {
              setParticipantId(undefined);
              setParticipantKw('');
              setPage(0);
            }}
            notFoundContent={usersQ.isLoading ? '搜索中…' : '无匹配用户'}
            options={(usersQ.data?.items ?? []).map((u) => ({
              label: `${u.nickname}（${u.username}）`,
              value: u.id,
            }))}
          />
          <Button
            type="primary"
            onClick={() => setPage(0)}
          >
            查询
          </Button>
        </Space>
        {listQ.isLoading ? (
          <LoadingBlock />
        ) : (
          <Table
            rowKey="id"
            size="small"
            columns={columns}
            dataSource={listQ.data?.items ?? []}
            scroll={{ x: 1000 }}
            pagination={{
              current: page + 1,
              pageSize: SIZE,
              total: listQ.data?.total ?? 0,
              showTotal: (t) => `共 ${t} 条`,
              onChange: (p) => setPage(p - 1),
            }}
          />
        )}
      </Card>
    </div>
  );
}

function ParticipantCell({ name }: { name: string }) {
  return <Typography.Text>{name}</Typography.Text>;
}

function ItemThumb({ fileId }: { fileId: string | null }) {
  const { url } = useFileUrl(fileId);
  if (!fileId || !url)
    return <div style={{ width: 32, height: 32, background: '#fafafa', borderRadius: 4 }} />;
  return (
    <Image
      src={url}
      width={32}
      height={32}
      preview={false}
      style={{ objectFit: 'cover', borderRadius: 4 }}
    />
  );
}
