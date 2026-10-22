import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Button, Card, Form, Input, Modal, Space, Table, Tag, Typography } from 'antd';
import { listAdminNotices, publishAdminNotice } from '@educycle/api';
import type { AdminNoticeItem } from '@educycle/api';
import { ErrorState, LoadingBlock, PageHeader, formatDateTime } from '@educycle/shared';

/**
 * 公告管理（11 §3.4）：版本列表（当前生效高亮）+ 发布公告 Modal；
 * 发布后旧版本立即失效，学生端首页展示最新版本。
 */
export function NoticesPage() {
  const queryClient = useQueryClient();
  const { message } = App.useApp();
  const [open, setOpen] = useState(false);
  const [form] = Form.useForm();

  const q = useQuery({
    queryKey: ['admin', 'notices'],
    queryFn: listAdminNotices,
  });

  const publishMut = useMutation({
    mutationFn: async () => {
      const v = await form.validateFields();
      return publishAdminNotice({ title: v.title.trim(), content: v.content.trim() });
    },
    onSuccess: () => {
      message.success('已发布，学生端刷新后可见');
      setOpen(false);
      form.resetFields();
      void queryClient.invalidateQueries({ queryKey: ['admin', 'notices'] });
      void queryClient.invalidateQueries({ queryKey: ['notices', 'current'] });
    },
    onError: (err) => message.error(err instanceof Error ? err.message : '发布失败，请重试'),
  });

  const columns = [
    {
      title: '标题',
      dataIndex: 'title',
      key: 'title',
      width: 220,
      render: (v: string, r: AdminNoticeItem) => (
        <Space size={8}>
          <Typography.Text strong={r.isCurrent}>{v}</Typography.Text>
          {r.isCurrent && <Tag color="success">当前生效</Tag>}
        </Space>
      ),
    },
    {
      title: '内容',
      dataIndex: 'content',
      key: 'content',
      render: (v: string) => (
        <Typography.Paragraph
          ellipsis={{ rows: 2 }}
          style={{ marginBottom: 0, maxWidth: 420 }}
        >
          {v}
        </Typography.Paragraph>
      ),
    },
    {
      title: '发布人',
      dataIndex: 'publishedBy',
      key: 'publisher',
      width: 100,
      render: (v: string) => <span style={{ fontSize: 12 }}>{v || '—'}</span>,
    },
    {
      title: '发布时间',
      dataIndex: 'publishedAt',
      key: 'publishedAt',
      width: 150,
      render: (v: string) => <span style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(v)}</span>,
    },
  ];

  return (
    <div>
      <PageHeader
        title="公告管理"
        extra={
          <Button
            type="primary"
            onClick={() => {
              form.resetFields();
              setOpen(true);
            }}
          >
            发布公告
          </Button>
        }
      />

      <Card size="small">
        {q.isLoading ? (
          <LoadingBlock tip="公告加载中" />
        ) : q.isError ? (
          <ErrorState message="加载失败" onRetry={() => void q.refetch()} />
        ) : (
          <Table
            rowKey="id"
            size="small"
            columns={columns}
            dataSource={q.data ?? []}
            pagination={{ pageSize: 10, showSizeChanger: false }}
            locale={{ emptyText: '暂无公告' }}
          />
        )}
      </Card>

      <Modal
        title="发布公告"
        open={open}
        onCancel={() => setOpen(false)}
        onOk={() => publishMut.mutate()}
        confirmLoading={publishMut.isPending}
        okText="发布"
        cancelText="取消"
        destroyOnClose
        width={560}
      >
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          发布后旧版本立即失效；学生端首页展示最新版本，新订单按下单时点快照记录。
        </Typography.Text>
        <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
          <Form.Item name="title" label="标题" rules={[{ required: true, max: 128, message: '1–128 字符' }]}>
            <Input placeholder="公告标题" maxLength={128} />
          </Form.Item>
          <Form.Item name="content" label="内容" rules={[{ required: true, message: '请输入公告内容' }]}>
            <Input.TextArea rows={6} placeholder="公告全文（支持换行）" />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
