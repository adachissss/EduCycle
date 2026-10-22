import { useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  App,
  Button,
  Card,
  Input,
  InputNumber,
  Modal,
  Radio,
  Select,
  Space,
  Spin,
  Tag,
  Timeline,
  Typography,
} from 'antd';
import { ArrowLeftOutlined, RobotOutlined } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import {
  createAiTask,
  getAdminCase,
  getAdminItem,
  getAdminUser,
  getAiTask,
  issueCaseSanction,
  processCase,
} from '@educycle/api';
import type { AdminCaseDetail, AiTaskDetail } from '@educycle/api';
import {
  APPEAL_RESULT_META,
  APPEAL_STATUS_META,
  CASE_KIND_META,
  CASE_STATUS_META,
  CASE_TARGET_TYPE_META,
  EvidenceList,
  ErrorState,
  LoadingBlock,
  ORDER_STAGE_META,
  PageHeader,
  REASON_TYPE_META,
  SANCTION_LEVEL_META,
  SANCTION_STATUS_META,
  SANCTION_TYPE_LABELS,
  SANCTION_TYPE_MATRIX,
  StatusTag,
  formatDateTime,
  useErrorHandler,
} from '@educycle/shared';



/** 对象快照（按 targetType 取详情并给出管理端跳转）。 */
function TargetSnapshot({ detail }: { detail: AdminCaseDetail }) {
  const navigate = useNavigate();
  const { targetType, targetId } = detail.caseDetail;

  const itemQ = useQuery({
    queryKey: ['admin', 'items', 'detail', targetId],
    queryFn: () => getAdminItem(targetId),
    enabled: targetType === 'ITEM',
    retry: 0,
  });
  const userQ = useQuery({
    queryKey: ['admin', 'users', 'detail', targetId],
    queryFn: () => getAdminUser(targetId),
    enabled: targetType === 'USER',
    retry: 0,
  });

  if (itemQ.isLoading || userQ.isLoading) {
    return (
      <div style={{ padding: 8 }}>
        <Spin size="small" />
      </div>
    );
  }

  if (targetType === 'ITEM') {
    const it = itemQ.data;
    return (
      <Space size={8} wrap>
        <Typography.Text strong>{it?.title ?? `商品 #${targetId}`}</Typography.Text>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          {it ? `物主 ${it.owner?.nickname ?? '—'}` : '详情加载失败'}
        </Typography.Text>
        <Button type="link" size="small" style={{ padding: 0 }} onClick={() => navigate(`/admin/items/${targetId}`)}>
          商品详情
        </Button>
      </Space>
    );
  }

  if (targetType === 'USER') {
    const u = userQ.data;
    return (
      <Space size={8} wrap>
        <Typography.Text strong>{u?.user?.nickname ?? `用户 #${targetId}`}</Typography.Text>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          {u?.user?.username ?? ''}
        </Typography.Text>
        <Button type="link" size="small" style={{ padding: 0 }} onClick={() => navigate(`/admin/users/${targetId}`)}>
          用户详情
        </Button>
      </Space>
    );
  }

  if (targetType === 'ORDER') {
    return (
      <Space size={8} wrap>
        <Typography.Text strong>订单 #{targetId}</Typography.Text>
        <Button type="link" size="small" style={{ padding: 0 }} onClick={() => navigate(`/admin/orders/${targetId}`)}>
          订单详情
        </Button>
      </Space>
    );
  }

  if (targetType === 'MESSAGE') {
    return (
      <Space size={8} wrap>
        <Typography.Text strong>聊天消息 #{targetId}</Typography.Text>
        <Button type="link" size="small" style={{ padding: 0 }} onClick={() => navigate('/admin/conversations')}>
          会话监管
        </Button>
      </Space>
    );
  }

  return <Typography.Text>求租需求 #{targetId}</Typography.Text>;
}

/** AI 内容检查（08 §3.6）：仅 ITEM/DEMAND/MESSAGE 可用。 */
function AiCheckBlock({ targetType, targetId }: { targetType: string; targetId: string }) {
  const { message } = App.useApp();
  const [running, setRunning] = useState(false);
  const [task, setTask] = useState<AiTaskDetail | null>(null);
  const timerRef = useRef<number | null>(null);

  const run = async () => {
    setRunning(true);
    setTask(null);
    try {
      const { taskId } = await createAiTask('CONTENT_REVIEW', {
        targetType,
        targetId: Number(targetId),
      });
      for (let i = 0; i < 20; i++) {
        await new Promise((r) => {
          timerRef.current = window.setTimeout(r, 1500);
        });
        const t = await getAiTask(taskId);
        if (t.status === 'SUCCEEDED') {
          setTask(t);
          return;
        }
        if (t.status === 'FAILED' || t.status === 'EXPIRED') {
          throw new Error(t.error ?? 'AI 任务失败');
        }
      }
      throw new Error('AI 任务超时');
    } catch (err) {
      message.error(err instanceof Error ? err.message : 'AI 内容检查失败，可重试');
    } finally {
      setRunning(false);
    }
  };

  const out = (task?.output ?? null) as
    | { riskTypes?: string[]; hits?: Array<{ content: string; type: string }>; suggestedAction?: string; confidence?: number }
    | null;

  return (
    <div>
      <Space>
        <Button icon={<RobotOutlined />} loading={running} onClick={() => void run()}>
          AI 内容检查
        </Button>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          AI 建议仅供参考，最终处置由人工决定
        </Typography.Text>
      </Space>
      {task && out && (
        <div style={{ marginTop: 10, background: '#fafafa', borderRadius: 8, padding: 10 }}>
          {out.riskTypes && out.riskTypes.length > 0 ? (
            <div style={{ marginBottom: 6 }}>
              {out.riskTypes.map((r) => (
                <Tag key={r} color="volcano" style={{ marginBottom: 4 }}>
                  {r}
                </Tag>
              ))}
            </div>
          ) : (
            <Tag color="success" style={{ marginBottom: 6 }}>
              未识别到风险类型
            </Tag>
          )}
          {out.hits && out.hits.length > 0 && (
            <div style={{ marginBottom: 6 }}>
              {out.hits.map((h, i) => (
                <div key={i} style={{ fontSize: 12, marginBottom: 2 }}>
                  <Tag>{h.type}</Tag>
                  <Typography.Text style={{ fontSize: 12 }}>{h.content}</Typography.Text>
                </div>
              ))}
            </div>
          )}
          {out.suggestedAction && (
            <div style={{ fontSize: 12, marginBottom: 4 }}>
              <Typography.Text type="secondary" style={{ fontSize: 12, marginRight: 6 }}>
                建议
              </Typography.Text>
              {out.suggestedAction}
            </div>
          )}
          {typeof out.confidence === 'number' && (
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              置信度 {(out.confidence * 100).toFixed(0)}%
            </Typography.Text>
          )}
        </div>
      )}
    </div>
  );
}

/**
 * 管理端案件详情（08 §3.6）：
 * 学生端全部信息 + 对象快照 + AI 内容检查 + 处理区（处理中/结案）+ 处罚区（等级/类型/期限/理由）。
 */
export function AdminCaseDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const qc = useQueryClient();
  const { message } = App.useApp();
  const handleApiError = useErrorHandler({});

  const q = useQuery({
    queryKey: ['admin', 'case', id],
    queryFn: () => getAdminCase(id!),
    retry: 0,
    enabled: !!id,
  });

  // —— 处理 ——
  const [closeOpen, setCloseOpen] = useState(false);
  const [closeStatus, setCloseStatus] = useState<'RESOLVED' | 'DISMISSED'>('RESOLVED');
  const [closeResult, setCloseResult] = useState('');
  const processMut = useMutation({
    mutationFn: (req: { status: 'PROCESSING' | 'RESOLVED' | 'DISMISSED'; result?: string }) => processCase(id!, req),
    onSuccess: (_res, vars) => {
      if (vars.status === 'PROCESSING') {
        message.success('已标记为处理中');
      } else {
        message.success('结案将重算订单争议标记并通知相关用户');
      }
      setCloseOpen(false);
      setCloseResult('');
      refresh();
    },
    onError: handleApiError,
  });

  // —— 处罚 ——
  const [level, setLevel] = useState<'L1' | 'L2' | 'L3' | 'L4' | undefined>(undefined);
  const [types, setTypes] = useState<string[]>([]);
  const [days, setDays] = useState<number | null>(1);
  const [reason, setReason] = useState('');
  const sanctionMut = useMutation({
    mutationFn: () =>
      issueCaseSanction(id!, {
        level: level!,
        sanctionTypes: types,
        reason: reason.trim(),
        durationDays: level === 'L4' ? undefined : days ?? undefined,
      }),
    onSuccess: () => {
      const msg = level === 'L4'
        ? '账号暂停已生效，至人工解除'
        : types.includes('ITEM_TAKEDOWN')
          ? '处罚已生效（批量下架已执行）'
          : '处罚已生效，限制即时生效';
      message.success(msg);
      setLevel(undefined);
      setTypes([]);
      setDays(1);
      setReason('');
      refresh();
    },
    onError: handleApiError,
  });

  const refresh = () => {
    void qc.invalidateQueries({ queryKey: ['admin', 'case', id] });
    void qc.invalidateQueries({ queryKey: ['admin', 'sanctions'] });
    void qc.invalidateQueries({ queryKey: ['admin', 'appeals'] });
    void qc.invalidateQueries({ queryKey: ['admin', 'orders', 'detail', id] });
  };

  if (q.isLoading) return <LoadingBlock tip="案件加载中" />;
  if (q.isError || !q.data) return <ErrorState message="案件加载失败" onRetry={() => void q.refetch()} />;

  const d = q.data;
  const c = d.caseDetail;
  const open = c.status === 'OPEN';
  const processing = c.status === 'PROCESSING';
  const targetMeta = CASE_TARGET_TYPE_META[c.targetType] ?? { label: c.targetType, color: 'default' };
  const canAi = c.targetType === 'ITEM' || c.targetType === 'DEMAND' || c.targetType === 'MESSAGE';

  const onLevelChange = (v: 'L1' | 'L2' | 'L3' | 'L4') => {
    setLevel(v);
    setTypes([]);
    if (v === 'L2') setDays(1);
    if (v === 'L3') setDays(7);
  };

  return (
    <div>
      <PageHeader
        title={
          <Space size={8}>
            <Button type="text" icon={<ArrowLeftOutlined />} onClick={() => navigate('/admin/cases')} style={{ padding: '0 4px' }} />
            案件处理
          </Space>
        }
        extra={
          <Space size={6} wrap>
            <StatusTag value={c.kind} meta={CASE_KIND_META} />
            <StatusTag value={c.status} meta={CASE_STATUS_META} />
          </Space>
        }
      >
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          案件 #{c.id} · 发起于 {formatDateTime(c.createdAt)}
          {c.resolvedAt ? ` · 结案于 ${formatDateTime(c.resolvedAt)}` : ''}
        </Typography.Text>
      </PageHeader>

      <Space direction="vertical" size={12} style={{ width: '100%' }}>
        {/* 举报/纠纷信息 */}
        <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>举报 / 纠纷信息</Typography.Text>}>
          <Space direction="vertical" size={8} style={{ width: '100%' }}>
            <div>
              <Tag color={targetMeta.color}>{targetMeta.label} #{c.targetId}</Tag>
              <Typography.Text strong style={{ fontSize: 13 }}>
                {REASON_TYPE_META[c.reasonType]?.label ?? c.reasonType}
              </Typography.Text>
            </div>
            {c.description && <Typography.Text style={{ fontSize: 13 }}>{c.description}</Typography.Text>}
            <div style={{ display: 'flex', gap: 24, flexWrap: 'wrap', fontSize: 13 }}>
              <span>
                <Typography.Text type="secondary" style={{ fontSize: 12, marginRight: 6 }}>
                  发起人
                </Typography.Text>
                {c.reporter?.nickname ?? '—'}
              </span>
              {c.targetUser && (
                <span>
                  <Typography.Text type="secondary" style={{ fontSize: 12, marginRight: 6 }}>
                    被举报人
                  </Typography.Text>
                  {c.targetUser.nickname}
                </span>
              )}
            </div>
            <div>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                对象快照
              </Typography.Text>
              <div style={{ marginTop: 4 }}>
                <TargetSnapshot detail={d} />
              </div>
            </div>
          </Space>
        </Card>

        {/* 证据 */}
        <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>证据（{d.evidence.length}）</Typography.Text>}>
          {d.evidence.length === 0 ? (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              未提交证据
            </Typography.Text>
          ) : (
            <EvidenceList fileIds={d.evidence} namePrefix={`case-${c.id}`} />
          )}
        </Card>

        {/* AI 内容检查 */}
        {canAi && (
          <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>AI 内容检查</Typography.Text>}>
            <AiCheckBlock targetType={c.targetType} targetId={c.targetId} />
          </Card>
        )}

        {/* 处罚记录 */}
        <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>处罚记录（{d.sanctions.length}）</Typography.Text>}>
          {d.sanctions.length === 0 ? (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              尚无处罚
            </Typography.Text>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              {d.sanctions.map((s) => (
                <div key={s.id} style={{ background: '#fafafa', borderRadius: 8, padding: 10, display: 'flex', justifyContent: 'space-between', gap: 8, flexWrap: 'wrap' }}>
                  <Space size={8} wrap>
                    <StatusTag value={s.level} meta={SANCTION_LEVEL_META} />
                    <Typography.Text style={{ fontSize: 13 }}>{SANCTION_TYPE_LABELS[s.type] ?? s.type}</Typography.Text>
                    <StatusTag value={s.status} meta={SANCTION_STATUS_META} />
                    <Typography.Text type="secondary" ellipsis style={{ fontSize: 12, maxWidth: 240 }}>
                      {s.reason}
                    </Typography.Text>
                  </Space>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    {formatDateTime(s.effectiveAt)} → {s.expiresAt ? formatDateTime(s.expiresAt) : '至人工解除'}
                  </Typography.Text>
                </div>
              ))}
            </div>
          )}
        </Card>

        {/* 申诉记录 */}
        <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>申诉记录（{d.appeals.length}）</Typography.Text>}>
          {d.appeals.length === 0 ? (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              无申诉
            </Typography.Text>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              {d.appeals.map((a) => (
                <div key={a.id} style={{ background: '#fafafa', borderRadius: 8, padding: 10 }}>
                  <Space size={8} wrap>
                    <StatusTag value={a.status} meta={APPEAL_STATUS_META} />
                    {a.result && <StatusTag value={a.result} meta={APPEAL_RESULT_META} />}
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {formatDateTime(a.submittedAt)}
                    </Typography.Text>
                  </Space>
                  <div style={{ marginTop: 6 }}>
                    <Typography.Text style={{ fontSize: 13 }}>{a.content}</Typography.Text>
                  </div>
                  {a.reviewNote && (
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      复核意见：{a.reviewNote}
                    </Typography.Text>
                  )}
                </div>
              ))}
            </div>
          )}
        </Card>

        {/* 订单事件流 */}
        {d.orderEvents.length > 0 && (
          <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>订单事件流</Typography.Text>}>
            <Timeline
              items={d.orderEvents.map((e) => ({
                children: (
                  <div>
                    <Typography.Text style={{ fontSize: 13 }}>{e.eventType}</Typography.Text>
                    {e.reason && <Typography.Text type="secondary" style={{ fontSize: 12, marginLeft: 8 }}>{e.reason}</Typography.Text>}
                    <div>
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        {formatDateTime(e.createdAt)}
                      </Typography.Text>
                    </div>
                  </div>
                ),
              }))}
            />
          </Card>
        )}

        {/* 处理区 */}
        {(open || processing) && (
          <Card size="small" style={{ borderRadius: 12 }} title={<Typography.Text strong>处理</Typography.Text>}>
            <Space wrap>
              {open && (
                <Button loading={processMut.isPending} onClick={() => processMut.mutate({ status: 'PROCESSING' })}>
                  标记处理中
                </Button>
              )}
              <Button
                type="primary"
                danger
                loading={processMut.isPending}
                onClick={() => {
                  setCloseStatus('RESOLVED');
                  setCloseResult('');
                  setCloseOpen(true);
                }}
              >
                结案
              </Button>
            </Space>
          </Card>
        )}

        {/* 处罚区 */}
        {(open || processing) && (
          <Card
            size="small"
            style={{ borderRadius: 12 }}
            title={
              <Space size={8}>
                <Typography.Text strong>处罚</Typography.Text>
                {c.targetUser && (
                  <Typography.Text type="secondary" style={{ fontSize: 12, fontWeight: 400 }}>
                    处罚对象：{c.targetUser.nickname}
                  </Typography.Text>
                )}
              </Space>
            }
          >
            <Space direction="vertical" size={10} style={{ width: '100%' }}>
              <div>
                <Typography.Text style={{ fontSize: 13 }}>
                  等级 <Typography.Text type="danger">*</Typography.Text>
                </Typography.Text>
                <Select
                  value={level}
                  onChange={onLevelChange}
                  placeholder="选择处罚等级"
                  options={Object.entries(SANCTION_LEVEL_META).map(([k, v]) => ({ value: k, label: `${v.label}${v.hint ? `（${v.hint}）` : ''}` }))}
                  style={{ width: 280, marginTop: 6 }}
                />
              </div>
              {level === 'L1' && (
                <Alert type="info" showIcon message="L1 仅留痕，不选处罚类型、不设期限。" style={{ maxWidth: 480 }} />
              )}
              {level && level !== 'L1' && (
                <div>
                  <Typography.Text style={{ fontSize: 13 }}>
                    处罚类型 <Typography.Text type="danger">*</Typography.Text>
                  </Typography.Text>
                  <Select
                    mode="multiple"
                    value={types}
                    onChange={setTypes}
                    placeholder="选择处罚类型（可多选）"
                    options={SANCTION_TYPE_MATRIX[level].map((t) => ({ value: t, label: SANCTION_TYPE_LABELS[t] ?? t }))}
                    style={{ width: '100%', maxWidth: 480, marginTop: 6 }}
                  />
                </div>
              )}
              {level === 'L2' && (
                <div>
                  <Typography.Text style={{ fontSize: 13 }}>期限（天，1–3）</Typography.Text>
                  <InputNumber
                    value={days}
                    onChange={(v) => setDays(v)}
                    min={1}
                    max={3}
                    style={{ marginLeft: 8 }}
                  />
                </div>
              )}
              {level === 'L3' && (
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  期限固定 7 天
                </Typography.Text>
              )}
              {level === 'L4' && (
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  至人工解除（不设期限）
                </Typography.Text>
              )}
              <div>
                <Typography.Text style={{ fontSize: 13 }}>
                  处罚理由 <Typography.Text type="danger">*</Typography.Text>
                </Typography.Text>
                <Input.TextArea
                  value={reason}
                  onChange={(e) => setReason(e.target.value)}
                  rows={3}
                  maxLength={300}
                  showCount
                  placeholder="处罚理由（将展示给用户，≤300 字）"
                  style={{ marginTop: 6 }}
                />
              </div>
              <Button
                type="primary"
                loading={sanctionMut.isPending}
                onClick={() => {
                  if (!level) {
                    message.warning('请选择处罚等级');
                    return;
                  }
                  if (level !== 'L1' && types.length === 0) {
                    message.warning('请选择处罚类型');
                    return;
                  }
                  if (level === 'L2' && (!days || days < 1 || days > 3)) {
                    message.warning('L2 期限须为 1–3 天');
                    return;
                  }
                  if (!reason.trim()) {
                    message.warning('请填写处罚理由');
                    return;
                  }
                  sanctionMut.mutate();
                }}
              >
                下发处罚
              </Button>
            </Space>
          </Card>
        )}
      </Space>

      {/* 结案确认 */}
      <Modal
        title="结案"
        open={closeOpen}
        onCancel={() => setCloseOpen(false)}
        onOk={() => {
          if (!closeResult.trim()) {
            message.warning('请填写处理结论');
            return;
          }
          processMut.mutate({ status: closeStatus, result: closeResult.trim() });
        }}
        confirmLoading={processMut.isPending}
        okText="确认结案"
      >
        <Space direction="vertical" size={10} style={{ width: '100%', marginTop: 8 }}>
          <Alert
            type="info"
            showIcon
            message="结案将重算订单争议标记并通知相关用户"
          />
          <Radio.Group
            value={closeStatus}
            onChange={(e) => setCloseStatus(e.target.value)}
            options={[
              { value: 'RESOLVED', label: '已处理（采纳举报/纠纷）' },
              { value: 'DISMISSED', label: '驳回（证据不足/不成立）' },
            ]}
          />
          <div>
            <Typography.Text style={{ fontSize: 13 }}>
              处理结论 <Typography.Text type="danger">*</Typography.Text>
            </Typography.Text>
            <Input.TextArea
              value={closeResult}
              onChange={(e) => setCloseResult(e.target.value)}
              rows={3}
              maxLength={300}
              showCount
              placeholder="处理结论（将展示给用户）"
              style={{ marginTop: 6 }}
            />
          </div>
        </Space>
      </Modal>
    </div>
  );
}
