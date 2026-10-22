import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Button, Form, Input, Modal, Select, Space, Table, Typography } from 'antd';
import {
  createAdminMeetingPlace,
  listAdminMeetingPlaces,
  setAdminMeetingPlaceActive,
  updateAdminMeetingPlace,
} from '@educycle/api';
import type { AdminMeetingPlace } from '@educycle/api';
import { ErrorState, LoadingBlock, PageHeader, StatusTag, formatDateTime } from '@educycle/shared';

const ACTIVE_META: Record<string, { label: string; color: string }> = {
  'true': { label: '启用', color: 'success' },
  'false': { label: '停用', color: 'default' },
};

const FILTER_OPTIONS = [
  { value: 'all', label: '全部' },
  { value: 'active', label: '启用' },
  { value: 'inactive', label: '停用' },
];

/**
 * 面交点管理（11 §3.3）：列表含停用项（筛选全部/启用/停用）；
 * 新增/编辑 Modal（name≤64 必填、area≤128 必填、note≤255）；启用/停用即时生效。
 */
export function MeetingPlacesPage() {
  const queryClient = useQueryClient();
  const { message } = App.useApp();
  const [filter, setFilter] = useState<'all' | 'active' | 'inactive'>('all');
  const [editing, setEditing] = useState<AdminMeetingPlace | null>(null);
  const [creating, setCreating] = useState(false);
  const [form] = Form.useForm();

  const q = useQuery({
    queryKey: ['admin', 'meeting-places'],
    queryFn: listAdminMeetingPlaces,
  });

  const items = (q.data ?? []).filter((p) =>
    filter === 'all' ? true : filter === 'active' ? p.active : !p.active,
  );

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'meeting-places'] });
  };

  const saveMut = useMutation({
    mutationFn: async () => {
      const v = await form.validateFields();
      const body = { name: v.name.trim(), area: v.area.trim(), note: v.note?.trim() || undefined };
      return editing ? updateAdminMeetingPlace(editing.id, body) : createAdminMeetingPlace(body);
    },
    onSuccess: () => {
      message.success(editing ? '面交点已更新' : '面交点已新增');
      setEditing(null);
      setCreating(false);
      refresh();
    },
    onError: (err) => {
      const code = (err as { code?: string } | null)?.code;
      if (code === 'CONFLICT') message.warning('面交点名称已存在');
      else message.error(err instanceof Error ? err.message : '保存失败，请重试');
    },
  });

  const activeMut = useMutation({
    mutationFn: ({ id, active }: { id: string; active: boolean }) => setAdminMeetingPlaceActive(id, active),
    onSuccess: (_d, { active }) => {
      message.success(active ? '已启用' : '已停用');
      refresh();
    },
    onError: (err) => message.error(err instanceof Error ? err.message : '操作失败，请重试'),
  });

  const openCreate = () => {
    form.resetFields();
    setCreating(true);
  };

  const openEdit = (p: AdminMeetingPlace) => {
    form.setFieldsValue({ name: p.name, area: p.area ?? '', note: p.note ?? '' });
    setEditing(p);
  };

  const doToggleActive = (p: AdminMeetingPlace) => {
    if (p.active) {
      // 停用需确认
      Modal.confirm({
        title: `停用「${p.name}」？`,
        content: '停用后不可被新订单选择，已有订单不受影响。',
        okText: '停用',
        okButtonProps: { danger: true },
        cancelText: '取消',
        onOk: () => Promise.resolve(activeMut.mutate({ id: p.id, active: false })),
      });
    } else {
      activeMut.mutate({ id: p.id, active: true });
    }
  };

  const columns = [
    { title: '名称', dataIndex: 'name', key: 'name', width: 160 },
    { title: '区域', dataIndex: 'area', key: 'area', width: 180 },
    {
      title: '备注',
      dataIndex: 'note',
      key: 'note',
      render: (v: string | null) =>
        v ? (
          <Typography.Text ellipsis style={{ maxWidth: 200, display: 'block' }} title={v}>
            {v}
          </Typography.Text>
        ) : (
          '—'
        ),
    },
    {
      title: '状态',
      dataIndex: 'active',
      key: 'active',
      width: 80,
      render: (v: boolean) => <StatusTag value={String(v)} meta={ACTIVE_META} />,
    },
    {
      title: '创建时间',
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 150,
      render: (v: string) => <span style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(v)}</span>,
    },
    {
      title: '操作',
      key: 'actions',
      width: 180,
      render: (_: unknown, p: AdminMeetingPlace) => (
        <Space size={8}>
          <Button type="link" size="small" style={{ padding: 0 }} onClick={() => openEdit(p)}>
            编辑
          </Button>
          <Button
            type="link"
            size="small"
            danger={!p.active}
            style={{ padding: 0 }}
            loading={activeMut.isPending}
            onClick={() => doToggleActive(p)}
          >
            {p.active ? '停用' : '启用'}
          </Button>
        </Space>
      ),
    },
  ];

  const modalOpen = creating || !!editing;

  return (
    <div>
      <PageHeader
        title="面交点"
        extra={
          <Button type="primary" onClick={openCreate}>
            新增面交点
          </Button>
        }
      />

      <Space wrap style={{ marginBottom: 12 }}>
        <Select value={filter} onChange={setFilter} options={FILTER_OPTIONS} style={{ width: 110 }} />
      </Space>

      {q.isLoading ? (
        <LoadingBlock tip="面交点加载中" />
      ) : q.isError ? (
        <ErrorState message="加载失败" onRetry={() => void q.refetch()} />
      ) : (
        <Table
          rowKey="id"
          size="small"
          columns={columns}
          dataSource={items}
          pagination={false}
          locale={{ emptyText: '暂无面交点' }}
        />
      )}

      <Modal
        title={editing ? `编辑面交点 · ${editing.name}` : '新增面交点'}
        open={modalOpen}
        onCancel={() => {
          setCreating(false);
          setEditing(null);
        }}
        onOk={() => saveMut.mutate()}
        confirmLoading={saveMut.isPending}
        okText="保存"
        cancelText="取消"
        destroyOnClose
      >
        <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
          <Form.Item name="name" label="名称" rules={[{ required: true, max: 64, message: '1–64 字符' }]}>
            <Input placeholder="如：一食堂门口" maxLength={64} />
          </Form.Item>
          <Form.Item name="area" label="区域" rules={[{ required: true, max: 128, message: '1–128 字符' }]}>
            <Input placeholder="如：东区 / 南门" maxLength={128} />
          </Form.Item>
          <Form.Item name="note" label="备注（可选）" rules={[{ max: 255 }]}>
            <Input.TextArea rows={2} maxLength={255} />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
