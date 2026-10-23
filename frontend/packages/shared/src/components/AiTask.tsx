import { useCallback, useEffect, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { Button, Space, Spin, Tag, Typography } from 'antd';
import { RobotOutlined } from '@ant-design/icons';
import { createAiTask, errorCode, getAiTask } from '@educycle/api';
import type { AiTaskDetail } from '@educycle/api';

// —— 枚举文案（12 §3.7） ——

export const AI_FLOW_TYPE_META: Record<string, { label: string }> = {
  PUBLISH_ASSIST: { label: '发布助手' },
  DUAL_PRICING: { label: '双轨定价' },
  DEMAND_MATCHING: { label: '求租撮合' },
  CONTENT_REVIEW: { label: '内容审核' },
  HANDOVER_CHECKLIST: { label: '交接清单' },
};

export const AI_TASK_STATUS_META: Record<string, { label: string; color: string }> = {
  PENDING: { label: '排队中', color: 'default' },
  PROCESSING: { label: '处理中', color: 'processing' },
  SUCCEEDED: { label: '成功', color: 'success' },
  FAILED: { label: '失败', color: 'error' },
};

// —— 错误码 → 稳定业务文案（12 §3.1；不展示供应商细节） ——

export function aiErrorText(code: string): string {
  switch (code) {
    case 'AI_NOT_CONFIGURED':
      return 'AI 未配置，请走手工流程';
    case 'AI_TASK_LIMIT':
      return '今日 AI 次数已用完（20 次/流程），请明天再试';
    case 'AI_TIMEOUT':
    case 'AI_PROVIDER_UNAVAILABLE':
    case 'AI_BUSY':
    case 'AI_PROVIDER_RATE_LIMITED':
    case 'RATE_LIMITED':
      return 'AI 服务繁忙，请稍后重试';
    case 'AI_INVALID_OUTPUT':
      return 'AI 识别结果异常，请重试';
    case 'AI_PROVIDER_AUTH_ERROR':
    case 'AI_PROVIDER_BILLING_ERROR':
    case 'AI_PROVIDER_REQUEST_ERROR':
      return 'AI 服务异常，请重试或联系管理员';
    case 'NETWORK_ERROR':
      return '网络异常，请重试';
    default:
      return 'AI 任务失败，请重试';
  }
}

/** 是否可重试（AI_NOT_CONFIGURED / AI_TASK_LIMIT 重试无意义，展示手工流程）。 */
export function aiErrorRetryable(code: string): boolean {
  return code !== 'AI_NOT_CONFIGURED' && code !== 'AI_TASK_LIMIT';
}

// —— useAiTask：创建任务 → 1.5s 轮询详情直至终态（12 §3.1 状态机） ——

export type AiTaskPhase = 'idle' | 'running' | 'succeeded' | 'failed';

export interface AiTaskState {
  phase: AiTaskPhase;
  task: AiTaskDetail | null;
  /** 稳定业务错误码（AI_* / NETWORK_ERROR / AI_TASK_TIMEOUT）。 */
  error: string | null;
  startedAt: number | null;
}

const POLL_INTERVAL_MS = 1500;
const MAX_POLLS = 20;

export interface UseAiTaskResult extends AiTaskState {
  /** 创建任务并开始轮询；重复调用会中止上一次轮询。 */
  start(flowType: string, input: Record<string, unknown>, opts?: { refType?: string; refId?: string }): void;
  /** 回到初始态（不跨路由恢复任务，再次进入重新触发）。 */
  reset(): void;
}

export function useAiTask(): UseAiTaskResult {
  const [state, setState] = useState<AiTaskState>({ phase: 'idle', task: null, error: null, startedAt: null });
  const timerRef = useRef<number | null>(null);
  const aliveRef = useRef(true);
  const startedAtRef = useRef<number | null>(null);

  const clearTimer = useCallback(() => {
    if (timerRef.current != null) {
      window.clearTimeout(timerRef.current);
      timerRef.current = null;
    }
  }, []);

  useEffect(() => {
    aliveRef.current = true;
    return () => {
      aliveRef.current = false;
      clearTimer();
    };
  }, [clearTimer]);

  const start = useCallback(
    (flowType: string, input: Record<string, unknown>, opts?: { refType?: string; refId?: string }) => {
      clearTimer();
      startedAtRef.current = Date.now();
      setState({ phase: 'running', task: null, error: null, startedAt: startedAtRef.current });

      const finish = (partial: { phase: AiTaskPhase; task: AiTaskDetail | null; error: string | null }) => {
        if (!aliveRef.current) return;
        setState({ ...partial, startedAt: startedAtRef.current });
      };

      const poll = (taskId: string) => {
        let polls = 0;
        const tick = async () => {
          timerRef.current = null;
          if (!aliveRef.current) return;
          try {
            const t = await getAiTask(taskId);
            if (!aliveRef.current) return;
            if (t.status === 'SUCCEEDED') {
              finish({ phase: 'succeeded', task: t, error: null });
              return;
            }
            if (t.status === 'FAILED' || t.status === 'EXPIRED') {
              finish({ phase: 'failed', task: t, error: t.error ?? 'AI_TASK_FAILED' });
              return;
            }
            polls += 1;
            if (polls >= MAX_POLLS) {
              finish({ phase: 'failed', task: t, error: 'AI_TIMEOUT' });
              return;
            }
            timerRef.current = window.setTimeout(() => void tick(), POLL_INTERVAL_MS);
          } catch (err) {
            finish({ phase: 'failed', task: null, error: errorCode(err) });
          }
        };
        timerRef.current = window.setTimeout(() => void tick(), POLL_INTERVAL_MS);
      };

      createAiTask(flowType, input, opts?.refType, opts?.refId)
        .then(({ taskId }) => {
          if (aliveRef.current) poll(taskId);
        })
        .catch((err: unknown) => {
          finish({ phase: 'failed', task: null, error: errorCode(err) });
        });
    },
    [clearTimer],
  );

  const reset = useCallback(() => {
    clearTimer();
    startedAtRef.current = null;
    setState({ phase: 'idle', task: null, error: null, startedAt: null });
  }, [clearTimer]);

  return { ...state, start, reset };
}

// —— AiTaskPanel：通用 AI 任务组件（12 §3.1） ——

export interface AiTaskPanelProps {
  flowType: string;
  input: Record<string, unknown>;
  refType?: string;
  refId?: string;
  /** 触发按钮文案。 */
  buttonLabel?: string;
  /** 按钮下方的可选说明。 */
  description?: ReactNode;
  /** 结果区备注，默认“结果可修改/仅供参考”。 */
  outputNote?: string;
  /** 不可重试失败（AI_NOT_CONFIGURED 等）的降级文案，默认 aiErrorText。 */
  fallbackText?: string;
  /** 成功时渲染结构化输出。 */
  renderOutput: (output: Record<string, unknown>, task: AiTaskDetail) => ReactNode;
}

export function AiTaskPanel({
  flowType,
  input,
  refType,
  refId,
  buttonLabel = 'AI 建议',
  description,
  outputNote = '结果可修改 / 仅供参考',
  fallbackText,
  renderOutput,
}: AiTaskPanelProps) {
  const ai = useAiTask();
  const running = ai.phase === 'running';

  // 轮询期间每秒刷新已用时
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!running) return;
    const t = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(t);
  }, [running]);

  const trigger = () => ai.start(flowType, input, { refType, refId });
  const elapsed = ai.startedAt != null ? Math.max(0, Math.floor((now - ai.startedAt) / 1000)) : 0;

  return (
    <Space direction="vertical" size={10} style={{ width: '100%' }}>
      <Space wrap>
        <Button icon={<RobotOutlined />} loading={running} onClick={trigger}>
          {buttonLabel}
        </Button>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          AI 建议仅供参考，不自动生效
        </Typography.Text>
      </Space>
      {description && (
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          {description}
        </Typography.Text>
      )}
      {running && (
        <Space size={8}>
          <Spin size="small" />
          <Typography.Text style={{ fontSize: 13 }}>AI 分析中…（已用时 {elapsed}s）</Typography.Text>
        </Space>
      )}
      {ai.phase === 'failed' && ai.error && (
        <Space size={8} wrap>
          <Typography.Text type="danger" style={{ fontSize: 13 }}>
            {fallbackText ?? aiErrorText(ai.error)}
          </Typography.Text>
          {aiErrorRetryable(ai.error) && (
            <Button size="small" onClick={trigger}>
              重试
            </Button>
          )}
        </Space>
      )}
      {ai.phase === 'succeeded' && ai.task?.output != null && (
        <div style={{ background: '#fafafa', borderRadius: 8, padding: 10 }}>
          <Space size={6} style={{ marginBottom: 8 }}>
            <Tag color="purple">AI 建议</Tag>
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              {outputNote}
            </Typography.Text>
          </Space>
          {renderOutput(ai.task.output, ai.task)}
        </div>
      )}
    </Space>
  );
}

// —— 内容审核建议（CONTENT_REVIEW）：管理端四个入口复用（12 §3.6） ——

interface ContentReviewOutput {
  riskTypes?: string[];
  hits?: Array<{ content: string; type: string }>;
  suggestedAction?: string;
  confidence?: number;
}

const SUGGESTED_ACTION_META: Record<string, { label: string; color: string }> = {
  PASS: { label: '建议通过', color: 'success' },
  REVIEW: { label: '建议人工复核', color: 'warning' },
  HIDE: { label: '建议隐藏', color: 'error' },
};

export function AiContentReviewBlock({
  targetType,
  targetId,
}: {
  targetType: 'ITEM' | 'DEMAND' | 'MESSAGE';
  targetId: string;
}) {
  return (
    <AiTaskPanel
      flowType="CONTENT_REVIEW"
      input={{ targetType, targetId: Number(targetId) }}
      buttonLabel="AI 内容检查"
      outputNote="仅供复核参考，不自动生效"
      renderOutput={(output) => <ContentReviewResult out={output as unknown as ContentReviewOutput} />}
    />
  );
}

function ContentReviewResult({ out }: { out: ContentReviewOutput }) {
  return (
    <Space direction="vertical" size={8} style={{ width: '100%' }}>
      {out.riskTypes && out.riskTypes.length > 0 ? (
        <div>
          {out.riskTypes.map((r) => (
            <Tag key={r} color="volcano" style={{ marginBottom: 4 }}>
              {r}
            </Tag>
          ))}
        </div>
      ) : (
        <Tag color="success">未识别到风险类型</Tag>
      )}
      {out.hits && out.hits.length > 0 && (
        <div>
          {out.hits.map((h, i) => (
            <div key={i} style={{ fontSize: 12, marginBottom: 2 }}>
              <Tag>{h.type}</Tag>
              <Typography.Text style={{ fontSize: 12 }}>{h.content}</Typography.Text>
            </div>
          ))}
        </div>
      )}
      {out.suggestedAction && (
        <div style={{ fontSize: 12 }}>
          <Typography.Text type="secondary" style={{ fontSize: 12, marginRight: 6 }}>
            建议动作
          </Typography.Text>
          <Tag color={SUGGESTED_ACTION_META[out.suggestedAction]?.color ?? 'default'} style={{ marginInlineEnd: 0 }}>
            {SUGGESTED_ACTION_META[out.suggestedAction]?.label ?? out.suggestedAction}
          </Tag>
        </div>
      )}
      {typeof out.confidence === 'number' && (
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          置信度 {(out.confidence * 100).toFixed(0)}%
        </Typography.Text>
      )}
    </Space>
  );
}
