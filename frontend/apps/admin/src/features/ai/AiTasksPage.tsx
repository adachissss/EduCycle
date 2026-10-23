import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  Alert,
  Button,
  DatePicker,
  Drawer,
  Select,
  Space,
  Spin,
  Table,
  Typography,
} from 'antd';
import type { Dayjs } from 'dayjs';
import { getAdminUser, listAdminAiTasks } from '@educycle/api';
import type { AdminAiTaskListItem } from '@educycle/api';
import {
  AI_FLOW_TYPE_META,
  AI_TASK_STATUS_META,
  EmptyState,
  ErrorState,
  LoadingBlock,
  PageHeader,
  StatusTag,
  aiErrorText,
  formatDateTime,
} from '@educycle/shared';

const PAGE_SIZE = 20;

const FLOW_OPTIONS = Object.entries(AI_FLOW_TYPE_META).map(([value, { label }]) => ({
  value,
  label,
}));

const STATUS_OPTIONS = Object.entries(AI_TASK_STATUS_META).map(([value, { label }]) => ({
  value,
  label,
}));

/**
 * AI 任务监控（12 §3.7）：flowType/status/时间区间筛选；
 * 列表：任务 ID/流程/发起人/模型/状态/耗时/时间/错误码；
 * 行点击 → 详情 Drawer（inputSummary/output JSON pretty，敏感字段后端已裁剪）。
 */
export function AiTasksPage() {
  const [flowType, setFlowType] = useState<string | undefined>(undefined);
  const [status, setStatus] = useState<string | undefined>(undefined);
  const [range, setRange] = useState<[Dayjs | null, Dayjs | null] | null>(null);
  const [page, setPage] = useState(0);
  const [detail, setDetail] = useState<AdminAiTaskListItem | null>(null);

  const from = range?.[0] ? range[0].startOf('day').toISOString() : undefined;
  const to = range?.[1] ? range[1].endOf('day').toISOString() : undefined;

  const q = useQuery({
    queryKey: ['admin', 'ai-tasks', { flowType, status, from, to, page }],
    queryFn: () => listAdminAiTasks({ flowType, status, from, to, page, size: PAGE_SIZE }),
  });

  const columns = [
    {
      title: '任务 ID',
      dataIndex: 'id',
      key: 'id',
      width: 90,
      render: (v: string) => <Typography.Text style={{ fontSize: 12 }}>#{v}</Typography.Text>,
    },
    {
      title: '流程类型',
      dataIndex: 'flowType',
      key: 'flowType',
      width: 110,
      render: (v: string) => AI_FLOW_TYPE_META[v]?.label ?? v,
    },
    {
      title: '发起人',
      dataIndex: 'initiatorId',
      key: 'initiator',
      width: 110,
      render: (v: string | null) =>
        v ? <Typography.Text style={{ fontSize: 12 }}>#{v}</Typography.Text> : '—',
    },
    {
      title: '模型',
      dataIndex: 'modelId',
      key: 'model',
      width: 140,
      render: (v: string | null) => v ?? '—',
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 90,
      render: (v: string) => <StatusTag value={v} meta={AI_TASK_STATUS_META} />,
    },
    {
      title: '耗时',
      dataIndex: 'durationMs',
      key: 'duration',
      width: 90,
      render: (v: number | null) =>
        v != null ? `${(v / 1000).toFixed(2)}s` : '—',
    },
    {
      title: '错误',
      dataIndex: 'error',
      key: 'error',
      width: 200,
      render: (v: string | null, r: AdminAiTaskListItem) =>
        r.status === 'FAILED' && v ? (
          <Space direction="vertical" size={0}>
            <Typography.Text type="danger" style={{ fontSize: 12 }}>
              {v}
            </Typography.Text>
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              {aiErrorText(v)}
            </Typography.Text>
          </Space>
        ) : (
          '—'
        ),
    },
    {
      title: '创建时间',
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 140,
      render: (v: string) => <span style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(v)}</span>,
    },
    {
      title: '完成时间',
      dataIndex: 'finishedAt',
      key: 'finishedAt',
      width: 140,
      render: (v: string | null) =>
        v ? (
          <span style={{ fontSize: 12, color: '#8c8c8c' }}>{formatDateTime(v)}</span>
        ) : (
          '—'
        ),
    },
  ];

  return (
    <div>
      <PageHeader title="AI 任务监控" />

      <Space wrap style={{ marginBottom: 12 }}>
        <Select
          placeholder="流程类型"
          allowClear
          value={flowType}
          onChange={(v) => {
            setFlowType(v);
            setPage(0);
          }}
          options={FLOW_OPTIONS}
          style={{ width: 150 }}
        />
        <Select
          placeholder="状态"
          allowClear
          value={status}
          onChange={(v) => {
            setStatus(v);
            setPage(0);
          }}
          options={STATUS_OPTIONS}
          style={{ width: 130 }}
        />
        <DatePicker.RangePicker
          value={range}
          onChange={(v) => {
            setRange(v);
            setPage(0);
          }}
          allowClear
          style={{ width: 260 }}
        />
        <Button onClick={() => { setFlowType(undefined); setStatus(undefined); setRange(null); setPage(0); }}>
          重置
        </Button>
      </Space>

      {q.isLoading ? (
        <LoadingBlock tip="任务列表加载中" />
      ) : q.isError ? (
        <ErrorState message="加载失败" onRetry={() => void q.refetch()} />
      ) : (q.data?.items ?? []).length === 0 ? (
        <EmptyState description="暂无 AI 任务" />
      ) : (
        <Table
          rowKey="id"
          size="small"
          columns={columns}
          dataSource={q.data?.items ?? []}
          pagination={{
            current: page + 1,
            pageSize: PAGE_SIZE,
            total: q.data?.total ?? 0,
            showSizeChanger: false,
            onChange: (p) => setPage(p - 1),
          }}
          scroll={{ x: 1150 }}
          onRow={(r) => ({
            onClick: () => setDetail(r),
            style: { cursor: 'pointer' },
          })}
        />
      )}

      <TaskDetailDrawer task={detail} onClose={() => setDetail(null)} />
    </div>
  );
}

/** 详情 Drawer：inputSummary / output JSON pretty + 失败错误码。 */
function TaskDetailDrawer({ task, onClose }: { task: AdminAiTaskListItem | null; onClose: () => void }) {
  return (
    <Drawer
      title={task ? `任务 #${task.id} · ${AI_FLOW_TYPE_META[task.flowType]?.label ?? task.flowType}` : '任务详情'}
      open={!!task}
      onClose={onClose}
      width={560}
      destroyOnClose
    >
      {task && (
        <Space direction="vertical" size={12} style={{ width: '100%' }}>
          <Alert
            type="info"
            showIcon
            message="列表与详情不展示 API Key、图片 Base64、完整提示词与完整聊天内容（后端已裁剪）"
          />
          <div>
            <JsonBlock label="输入摘要" data={task.inputSummary} />
          </div>
          <div>
            <JsonBlock label="结构化输出" data={task.output} />
          </div>
          {task.status === 'FAILED' && task.error && (
            <div>
              <Typography.Text strong style={{ fontSize: 12 }}>
                错误
              </Typography.Text>
              <div style={{ marginTop: 4 }}>
                <Typography.Text type="danger" style={{ fontSize: 12 }}>
                  {task.error}
                </Typography.Text>
                <div style={{ marginTop: 2 }}>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    {aiErrorText(task.error)}
                  </Typography.Text>
                </div>
              </div>
            </div>
          )}
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            发起人 <InitiatorName id={task.initiatorId} /> · 模型 {task.modelId ?? '—'} · 创建{' '}
            {formatDateTime(task.createdAt)}
            {task.finishedAt ? ` · 完成 ${formatDateTime(task.finishedAt)}` : ''}
            {task.durationMs != null ? ` · 耗时 ${(task.durationMs / 1000).toFixed(2)}s` : ''}
          </Typography.Text>
        </Space>
      )}
    </Drawer>
  );
}

/** JSON pretty（不可解析时原样展示）。 */
function JsonBlock({ label, data }: { label: string; data: Record<string, unknown> | null }) {
  if (!data) {
    return (
      <div>
        <Typography.Text strong style={{ fontSize: 12 }}>
          {label}
        </Typography.Text>
        <div style={{ marginTop: 4 }}>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            —
          </Typography.Text>
        </div>
      </div>
    );
  }
  return (
    <div>
      <Typography.Text strong style={{ fontSize: 12 }}>
        {label}
      </Typography.Text>
      <pre
        style={{
          background: '#fafafa',
          border: '1px solid #f0f0f0',
          borderRadius: 8,
          padding: 10,
          fontSize: 12,
          maxHeight: 280,
          overflow: 'auto',
          margin: '4px 0 0',
          whiteSpace: 'pre-wrap',
          wordBreak: 'break-all',
        }}
      >
        {JSON.stringify(data, null, 2)}
      </pre>
    </div>
  );
}

/** 发起人昵称（按 ID 查后台用户；查不到时回退 ID）。 */
function InitiatorName({ id }: { id: string | null }) {
  const q = useQuery({
    queryKey: ['admin', 'users', 'detail', id],
    queryFn: () => getAdminUser(id!),
    enabled: !!id,
    retry: 0,
  });
  if (!id) return '—';
  if (q.isLoading) return <Spin size="small" style={{ display: 'inline-block' }} />;
  const name = q.data?.user?.nickname;
  return name ? `${name}（#${id}）` : `#${id}`;
}
