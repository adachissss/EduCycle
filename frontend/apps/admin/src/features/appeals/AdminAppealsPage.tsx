import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Button, Input, InputNumber, Modal, Select, Space, Table, Tag, Typography } from 'antd';
import { useLocation, useNavigate } from 'react-router-dom';
import { listAdminAppeals, reviewAppeal } from '@educycle/api';
import type { AdminAppealListItem } from '@educycle/api';
import {
  APPEAL_RESULT_META,
  APPEAL_STATUS_META,
  EvidenceList,
  ErrorState,
  LoadingBlock,
  PageHeader,
  SANCTION_LEVEL_META,
  SANCTION_TYPE_LABELS,
  SANCTION_TYPE_MATRIX,
  StatusTag,
  formatDateTime,
} from '@educycle/shared';

const PAGE_SIZE = 20;

/**
 * 管理端申诉复核（08 §3.8）：
 * 状态筛选 + 列表（超期目标红色标记）+ 行展开（处罚全文/申诉全文/证据）+
 * 复核（维持/减轻/撤销；减轻附新等级与类型）。
 */
export function AdminAppealsPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const { message } = App.useApp();
  const qc = useQueryClient();

  const [status, setStatus] = useState<string | undefined>(() => {
    const df = (location.state as { defaultFilter?: string } | null)?.defaultFilter;
    if (df) {
      const [k, v] = df.split('=');
      if (k === 'status' && v) return v;
    }
    return undefined;
  });
  const [page, setPage] = useState(0);

  const q = useQuery({
    queryKey: ['admin', 'appeals', { status, page }],
    queryFn: () => listAdminAppeals({ status, page, size: PAGE_SIZE }),
  });

  // —— 复核弹窗 ——
  const [reviewFor, setReviewFor] = useState<AdminAppealListItem | null>(null);
  const [result, setResult] = useState<'UPHOLDED' | 'REDUCED' | 'REVERSED'>('UPHOLDED');
  const [note, setNote] = useState('');
  const [rLevel, setRLevel] = useState<string | undefined>(undefined);
  const [rTypes, setRTypes] = useState<string[]>([]);
  const [rDays, setRDays] = useState<number | null>(1);

  const reviewMut = useMutation({
    mutationFn: () =>
      reviewAppeal(reviewFor!.id, {
        result,
        note: note.trim(),
        reduced:
          result === 'REDUCED'
            ? {
                level: rLevel,
                sanctionTypes: rTypes.length > 0 ? rTypes : undefined,
                durationDays: rLevel === 'L4' ? undefined : rLevel === 'L3' ? 7 : rDays ?? undefined,
              }
            : undefined,
      }),
    onSuccess: (_res, ) => {
      message.success(
        result === 'REVERSED'
          ? '处罚已解除，账号状态已重算'
          : result === 'REDUCED'
            ? '处罚已减轻，新处罚已生效'
            : '申诉已维持原处罚',
      );
      setReviewFor(null);
      void qc.invalidateQueries({ queryKey: ['admin', 'appeals'] });
      void qc.invalidateQueries({ queryKey: ['admin', 'sanctions'] });
    },
    onError: (err) => message.error(err instanceof Error ? err.message : '复核失败'),
  });

  const onReview = () => {
    if (!reviewFor) return;
    if (!note.trim()) {
      message.warning('请填写复核意见');
      return;
    }
    if (result === 'REDUCED' && !rLevel) {
      message.warning('请选择减轻后的等级');
      return;
    }
    reviewMut.mutate();
  };

  const columns = [
    { title: 'ID', dataIndex: 'id', key: 'id', width: 60 },
    {
      title: '申诉人',
      dataIndex: 'userNickname',
      key: 'userNickname',
      width: 120,
      render: (v: string, r: AdminAppealListItem) => (
        <Button type="link" size="small" style={{ padding: 0 }} onClick={() => navigate(`/admin/users/${r.userId}`)}>
          {v}
        </Button>
      ),
    },
    {
      title: '处罚',
      key: 'sanction',
      width: 160,
      render: (_: unknown, r: AdminAppealListItem) => (
        <Space size={6}>
          <StatusTag value={r.sanctionLevel} meta={SANCTION_LEVEL_META} />
          <Typography.Text style={{ fontSize: 12 }}>{SANCTION_TYPE_LABELS[r.sanctionType] ?? r.sanctionType}</Typography.Text>
        </Space>
      ),
    },
    {
      title: '申诉内容',
      dataIndex: 'content',
      key: 'content',
      ellipsis: true,
      render: (v: string) => <Typography.Text style={{ fontSize: 12 }}>{v}</Typography.Text>,
    },
    {
      title: '提交时间',
      dataIndex: 'submittedAt',
      key: 'submittedAt',
      width: 140,
      render: (v: string) => formatDateTime(v),
    },
    {
      title: '复核目标',
      dataIndex: 'reviewDueAt',
      key: 'reviewDueAt',
      width: 150,
      render: (v: string, r: AdminAppealListItem) => (
        <Space size={6}>
          <span>{formatDateTime(v)}</span>
          {r.overdue && <Tag color="red">超期</Tag>}
        </Space>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 90,
      render: (v: string) => <StatusTag value={v} meta={APPEAL_STATUS_META} />,
    },
    {
      title: '操作',
      key: 'actions',
      width: 90,
      render: (_: unknown, r: AdminAppealListItem) =>
        r.status === 'PENDING' ? (
          <Button
            size="small"
            type="primary"
            onClick={() => {
              setReviewFor(r);
              setResult('UPHOLDED');
              setNote('');
              setRLevel(undefined);
              setRTypes([]);
              setRDays(1);
            }}
          >
            复核
          </Button>
        ) : (
          '—'
        ),
    },
  ];

  const expandedRowRender = (r: AdminAppealListItem) => (
    <div style={{ padding: '8px 12px', display: 'flex', flexDirection: 'column', gap: 10 }}>
      <div>
        <Typography.Text strong style={{ fontSize: 12 }}>
          原处罚理由
        </Typography.Text>
        <div>
          <Typography.Text style={{ fontSize: 12 }}>{r.sanctionReason}</Typography.Text>
        </div>
      </div>
      <div>
        <Typography.Text strong style={{ fontSize: 12 }}>
          申诉全文
        </Typography.Text>
        <div>
          <Typography.Text style={{ fontSize: 12, whiteSpace: 'pre-wrap' }}>{r.content}</Typography.Text>
        </div>
      </div>
      {r.evidenceFileIds.length > 0 && (
        <div>
          <Typography.Text strong style={{ fontSize: 12 }}>
            申诉证据（{r.evidenceFileIds.length}）
          </Typography.Text>
          <div style={{ marginTop: 6 }}>
            <EvidenceList fileIds={r.evidenceFileIds} namePrefix={`appeal-${r.id}`} />
          </div>
        </div>
      )}
    </div>
  );

  return (
    <div>
      <PageHeader title="申诉复核" />

      <Space wrap style={{ marginBottom: 12 }}>
        <Select
          placeholder="状态"
          allowClear
          value={status}
          onChange={(v) => {
            setStatus(v);
            setPage(0);
          }}
          options={Object.entries(APPEAL_STATUS_META).map(([k, v]) => ({ value: k, label: v.label }))}
          style={{ width: 130 }}
        />
      </Space>

      {q.isLoading ? (
        <LoadingBlock tip="申诉加载中" />
      ) : q.isError ? (
        <ErrorState message="申诉加载失败" onRetry={() => void q.refetch()} />
      ) : (
        <Table
          rowKey="id"
          size="small"
          columns={columns}
          dataSource={q.data?.items ?? []}
          expandable={{ expandedRowRender }}
          pagination={{
            current: page + 1,
            pageSize: PAGE_SIZE,
            total: q.data?.total ?? 0,
            showSizeChanger: false,
            onChange: (p) => setPage(p - 1),
          }}
          scroll={{ x: 1000 }}
        />
      )}

      {/* 复核弹窗 */}
      <Modal
        title={`申诉复核 · ${reviewFor?.userNickname ?? ''}`}
        open={!!reviewFor}
        onCancel={() => setReviewFor(null)}
        onOk={onReview}
        okText="确认复核"
        confirmLoading={reviewMut.isPending}
        width={520}
      >
        <Space direction="vertical" size={12} style={{ width: '100%', marginTop: 8 }}>
          {reviewFor && (
            <div style={{ background: '#fafafa', borderRadius: 8, padding: '8px 12px' }}>
              <Space size={6} wrap>
                <StatusTag value={reviewFor.sanctionLevel} meta={SANCTION_LEVEL_META} />
                <Typography.Text style={{ fontSize: 12 }}>{SANCTION_TYPE_LABELS[reviewFor.sanctionType] ?? reviewFor.sanctionType}</Typography.Text>
              </Space>
              <div style={{ marginTop: 4 }}>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  {reviewFor.content}
                </Typography.Text>
              </div>
            </div>
          )}
          <div>
            <Typography.Text style={{ fontSize: 13 }}>
              复核结果 <Typography.Text type="danger">*</Typography.Text>
            </Typography.Text>
            <Select
              value={result}
              onChange={setResult}
              options={Object.entries(APPEAL_RESULT_META).map(([k, v]) => ({ value: k, label: v.label }))}
              style={{ width: '100%', marginTop: 6 }}
            />
          </div>
          {result === 'REDUCED' && (
            <Space size={8} wrap align="start">
              <div>
                <Typography.Text style={{ fontSize: 13 }}>减轻后等级</Typography.Text>
                <Select
                  value={rLevel}
                  onChange={(v) => {
                    setRLevel(v);
                    setRTypes([]);
                    if (v === 'L2') setRDays(1);
                    if (v === 'L3') setRDays(7);
                  }}
                  placeholder="选择等级"
                  options={Object.entries(SANCTION_LEVEL_META).map(([k, v]) => ({ value: k, label: v.label }))}
                  style={{ width: 160, marginTop: 6 }}
                />
              </div>
              {rLevel && rLevel !== 'L1' && (
                <div>
                  <Typography.Text style={{ fontSize: 13 }}>处罚类型</Typography.Text>
                  <Select
                    mode="multiple"
                    value={rTypes}
                    onChange={setRTypes}
                    placeholder="可多选"
                    options={SANCTION_TYPE_MATRIX[rLevel].map((t) => ({ value: t, label: SANCTION_TYPE_LABELS[t] ?? t }))}
                    style={{ width: 220, marginTop: 6 }}
                  />
                </div>
              )}
              {rLevel === 'L2' && (
                <div>
                  <Typography.Text style={{ fontSize: 13 }}>期限（天）</Typography.Text>
                  <InputNumber value={rDays} onChange={(v) => setRDays(v)} min={1} max={3} style={{ marginTop: 6 }} />
                </div>
              )}
              {rLevel === 'L3' && <Typography.Text type="secondary" style={{ fontSize: 12 }}>固定 7 天</Typography.Text>}
              {rLevel === 'L4' && <Typography.Text type="secondary" style={{ fontSize: 12 }}>至人工解除</Typography.Text>}
            </Space>
          )}
          <div>
            <Typography.Text style={{ fontSize: 13 }}>
              复核意见 <Typography.Text type="danger">*</Typography.Text>
            </Typography.Text>
            <Input.TextArea
              value={note}
              onChange={(e) => setNote(e.target.value)}
              rows={3}
              maxLength={300}
              showCount
              placeholder="复核意见（将通知申诉人）"
              style={{ marginTop: 6 }}
            />
          </div>
        </Space>
      </Modal>
    </div>
  );
}
