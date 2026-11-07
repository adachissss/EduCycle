import { useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import dayjs, { Dayjs } from 'dayjs';
import { App, Button, DatePicker, Input, Result, Select, Space, Table, Tag, Typography } from 'antd';
import { downloadBlob, exportFeedbacksCsv, listFeedbacks } from '@educycle/api';
import type { Feedback, FeedbackCategory } from '@educycle/api';
import {
  ErrorState,
  FEEDBACK_CATEGORY_META,
  PageHeader,
  formatDateTime,
} from '@educycle/shared';
import { useSession } from '../../store/session';

const { RangePicker } = DatePicker;

/**
 * 用户反馈（只读）：按类型、日期区间与内容关键词查看匿名反馈，并导出当前筛选结果。
 * 反馈不含提交者字段，因此列表不展示任何身份信息。
 */
export function AdminFeedbackPage() {
  const role = useSession((s) => s.user?.role);
  const { message } = App.useApp();
  const [category, setCategory] = useState<FeedbackCategory>();
  const [keyword, setKeyword] = useState('');
  const [range, setRange] = useState<[Dayjs, Dayjs]>([dayjs().subtract(29, 'day'), dayjs()]);
  const [page, setPage] = useState(0);

  const from = range?.[0]?.format('YYYY-MM-DD');
  const to = range?.[1]?.format('YYYY-MM-DD');
  const validRange = !!from && !!to;

  const q = useQuery({
    queryKey: ['feedbacks', 'admin', category, keyword, from, to, page],
    queryFn: () =>
      listFeedbacks({ category, keyword, from, to, page, size: 20 }),
    enabled: role === 'ADMIN' && validRange,
  });

  const exportMut = useMutation({
    mutationFn: () => exportFeedbacksCsv({ category, keyword, from, to }),
    onSuccess: ({ blob, filename }) => {
      downloadBlob(blob, filename);
      message.success('反馈 CSV 已导出');
    },
    onError: (err) => {
      const msg = err instanceof Error ? err.message : '导出失败';
      const trace = (err as { traceId?: string | null })?.traceId;
      message.error(trace ? `${msg}（${trace}）` : msg);
    },
  });

  if (role !== 'ADMIN') {
    return <Result status="403" title="仅管理员可查看用户反馈" />;
  }

  return (
    <div>
      <PageHeader
        title="用户反馈"
        extra={
          <>
            <Button onClick={() => void q.refetch()}>刷新</Button>
            <Button
              type="primary"
              disabled={!validRange}
              loading={exportMut.isPending}
              onClick={() => exportMut.mutate()}
            >
              导出 CSV
            </Button>
          </>
        }
      >
        <Typography.Text type="secondary">
          用户匿名提交，系统不保存提交者身份；导出内容仅含编号、类型、内容与提交时间。
        </Typography.Text>
      </PageHeader>

      <Space wrap style={{ marginBottom: 16 }}>
        <Select
          aria-label="反馈类型"
          allowClear
          placeholder="全部类型"
          value={category}
          onChange={(v) => {
            setCategory(v);
            setPage(0);
          }}
          options={(Object.keys(FEEDBACK_CATEGORY_META) as FeedbackCategory[]).map((value) => ({
            value,
            label: FEEDBACK_CATEGORY_META[value].label,
          }))}
          style={{ width: 150 }}
        />
        <RangePicker
          value={range}
          allowClear={false}
          onChange={(v) => {
            if (v?.[0] && v?.[1]) {
              setRange([v[0], v[1]]);
              setPage(0);
            }
          }}
        />
        <Input.Search
          allowClear
          placeholder="搜索反馈内容"
          maxLength={100}
          onSearch={(v) => {
            setKeyword(v.trim());
            setPage(0);
          }}
          style={{ width: 240 }}
        />
      </Space>

      {q.isError ? (
        <ErrorState message="反馈加载失败" onRetry={() => void q.refetch()} />
      ) : (
        <Table<Feedback>
          rowKey="id"
          loading={q.isLoading}
          dataSource={q.data?.items ?? []}
          scroll={{ x: 760 }}
          columns={[
            { title: '编号', dataIndex: 'id', width: 75 },
            {
              title: '类型',
              dataIndex: 'category',
              width: 110,
              render: (v: FeedbackCategory) => (
                <Tag color={FEEDBACK_CATEGORY_META[v].color}>{FEEDBACK_CATEGORY_META[v].label}</Tag>
              ),
            },
            {
              title: '内容',
              dataIndex: 'content',
              render: (v: string) => (
                <Typography.Paragraph
                  title={v}
                  style={{ margin: 0, whiteSpace: 'pre-wrap' }}
                  ellipsis={{ rows: 3, tooltip: false }}
                >
                  {v}
                </Typography.Paragraph>
              ),
            },
            {
              title: '提交时间',
              dataIndex: 'createdAt',
              width: 170,
              render: (v: string) => formatDateTime(v),
            },
          ]}
          pagination={{
            current: page + 1,
            pageSize: 20,
            total: q.data?.total ?? 0,
            showSizeChanger: false,
            onChange: (p) => setPage(p - 1),
          }}
        />
      )}
    </div>
  );
}
