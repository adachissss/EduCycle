import { App, Button, Input, Modal, Space, Typography } from 'antd';
import { useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { getMySanctions, isApiError, submitAppeal } from '@educycle/api';
import type { SanctionMineItem } from '@educycle/api';
import {
  EmptyState,
  ErrorState,
  FileUpload,
  LoadingBlock,
  PageHeader,
  SANCTION_LEVEL_META,
  SANCTION_TYPE_LABELS,
  StatusTag,
  formatDateTime,
  useErrorHandler,
} from '@educycle/shared';

const APPEAL_WINDOW_MS = 72 * 3600 * 1000;

function daysLeft(expiresAt: string | null): string {
  if (!expiresAt) return '至人工解除';
  const d = Math.ceil((new Date(expiresAt).getTime() - Date.now()) / 86400_000);
  return d > 0 ? `剩余 ${d} 天` : '即将到期';
}

/**
 * 我的处罚（08 §3.4）：生效处罚卡片（申诉 72h 窗口，每笔一次）+ 近期处罚只读列表。
 */
export function SanctionsPage() {
  const { message } = App.useApp();
  const handleApiError = useErrorHandler({ verificationPath: '/verification', sanctionsPath: '/sanctions' });

  const q = useQuery({ queryKey: ['sanctions', 'me'], queryFn: getMySanctions });

  const [appealFor, setAppealFor] = useState<SanctionMineItem | null>(null);
  const [appealContent, setAppealContent] = useState('');
  const [appealFiles, setAppealFiles] = useState<string[]>([]);
  /** 已申诉的处罚 id（CONFLICT 后本地标记，等待复核）。 */
  const [appealedIds, setAppealedIds] = useState<Set<string>>(new Set());

  const appealMut = useMutation({
    mutationFn: () => submitAppeal(appealFor!.id, { content: appealContent.trim(), evidenceFileIds: appealFiles.length > 0 ? appealFiles : undefined }),
    onSuccess: (res) => {
      message.success(`申诉已提交，复核目标时间 ${formatDateTime(res.reviewDueAt)}`);
      setAppealedIds((prev) => new Set(prev).add(appealFor!.id));
      setAppealFor(null);
      setAppealContent('');
      setAppealFiles([]);
    },
    onError: (err) => {
      if (isApiError(err) && err.code === 'CONFLICT') {
        message.info('已申诉，等待复核');
        setAppealedIds((prev) => new Set(prev).add(appealFor!.id));
        setAppealFor(null);
      } else if (isApiError(err) && err.code === 'APPEAL_WINDOW_CLOSED') {
        message.warning('申诉窗口已关闭（72 小时）');
        setAppealFor(null);
        void q.refetch();
      } else {
        handleApiError(err);
      }
    },
  });

  if (q.isLoading) return <LoadingBlock tip="处罚加载中" />;
  if (q.isError || !q.data) return <ErrorState message="处罚加载失败" onRetry={() => void q.refetch()} />;

  const { active, recent } = q.data;
  const appealOpen = !!appealFor;
  const windowOpen = (s: SanctionMineItem) => Date.now() < new Date(s.effectiveAt).getTime() + APPEAL_WINDOW_MS;

  return (
    <div style={{ maxWidth: 880, margin: '0 auto' }}>
      <PageHeader title="我的处罚" />

      <div
        style={{
          background: '#f0f6ff',
          borderRadius: 10,
          padding: '8px 12px',
          fontSize: 12,
          color: '#5b6b7f',
          marginBottom: 12,
        }}
      >
        处罚到期或解除后能力自动恢复；每笔处罚仅限一次申诉（72 小时窗口）。
      </div>

      {active.length === 0 && recent.length === 0 ? (
        <EmptyState description="当前没有处罚记录" />
      ) : (
        <Space direction="vertical" size={12} style={{ width: '100%' }}>
          {active.map((s) => {
            const appealed = appealedIds.has(s.id);
            const inWindow = windowOpen(s);
            return (
              <div key={s.id} style={{ background: '#fff', borderRadius: 12, padding: 12 }}>
                <Space size={8} wrap>
                  <StatusTag value={s.level} meta={SANCTION_LEVEL_META} />
                  <Typography.Text strong style={{ fontSize: 13 }}>
                    {SANCTION_TYPE_LABELS[s.type] ?? s.type}
                  </Typography.Text>
                </Space>
                <div style={{ marginTop: 6, fontSize: 13 }}>
                  <Typography.Text style={{ fontSize: 13 }}>{s.reason}</Typography.Text>
                </div>
                <Typography.Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 4 }}>
                  生效 {formatDateTime(s.effectiveAt)} → 到期 {formatDateTime(s.expiresAt)}（{daysLeft(s.expiresAt)}）
                </Typography.Text>
                <div style={{ marginTop: 10 }}>
                  {appealed ? (
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      已申诉，等待复核
                    </Typography.Text>
                  ) : inWindow ? (
                    <Button size="small" onClick={() => setAppealFor(s)}>
                      申诉
                    </Button>
                  ) : (
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      申诉窗口已关闭（72 小时）
                    </Typography.Text>
                  )}
                </div>
              </div>
            );
          })}

          {recent.length > 0 && (
            <div>
              <Typography.Text strong style={{ fontSize: 13 }}>
                近期处罚
              </Typography.Text>
              <div style={{ marginTop: 8, display: 'flex', flexDirection: 'column', gap: 8 }}>
                {recent.map((s) => (
                  <div key={s.id} style={{ background: '#fafafa', borderRadius: 10, padding: 10, display: 'flex', justifyContent: 'space-between', gap: 8, flexWrap: 'wrap' }}>
                    <Space size={8}>
                      <StatusTag value={s.level} meta={SANCTION_LEVEL_META} />
                      <Typography.Text style={{ fontSize: 13 }}>{SANCTION_TYPE_LABELS[s.type] ?? s.type}</Typography.Text>
                      <Typography.Text type="secondary" ellipsis style={{ fontSize: 12, maxWidth: 220 }}>
                        {s.reason}
                      </Typography.Text>
                    </Space>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {formatDateTime(s.effectiveAt)} → {formatDateTime(s.expiresAt)}
                    </Typography.Text>
                  </div>
                ))}
              </div>
            </div>
          )}
        </Space>
      )}

      {/* 申诉 Modal */}
      <Modal
        title={`申诉 · ${appealFor ? (SANCTION_TYPE_LABELS[appealFor.type] ?? appealFor.type) : ''}`}
        open={appealOpen}
        onCancel={() => setAppealFor(null)}
        onOk={() => {
          if (!appealContent.trim()) {
            message.warning('请填写申诉理由');
            return;
          }
          appealMut.mutate();
        }}
        okText="提交申诉"
        confirmLoading={appealMut.isPending}
        width={520}
      >
        <Space direction="vertical" size={12} style={{ width: '100%', marginTop: 8 }}>
          <div>
            <Typography.Text style={{ fontSize: 13 }}>
              申诉理由 <Typography.Text type="danger">*</Typography.Text>
            </Typography.Text>
            <Input.TextArea
              value={appealContent}
              onChange={(e) => setAppealContent(e.target.value)}
              rows={4}
              maxLength={1000}
              showCount
              placeholder="请说明申诉理由与事实依据（≤1000 字）"
              style={{ marginTop: 6 }}
            />
          </div>
          <div>
            <Typography.Text style={{ fontSize: 13 }}>证据（可选，图/视频/PDF，单文件 ≤50MB）</Typography.Text>
            <div style={{ marginTop: 6 }}>
              <FileUpload
                purpose="case_evidence"
                value={appealFiles}
                onChange={setAppealFiles}
                maxCount={9}
                maxMB={50}
                accept="image/*,video/mp4,video/quicktime,video/webm,application/pdf"
                image={false}
              />
            </div>
          </div>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            每笔处罚仅限一次申诉；提交后进入复核，目标处理时间 48 小时。
          </Typography.Text>
        </Space>
      </Modal>
    </div>
  );
}
