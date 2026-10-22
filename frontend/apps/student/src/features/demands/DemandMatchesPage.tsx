import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import {
  Alert,
  App,
  Button,
  Card,
  Empty,
  Space,
  Tag,
  Typography,
} from 'antd';
import {
  CheckOutlined,
  ExclamationOutlined,
  MessageOutlined,
  RobotOutlined,
  ShoppingOutlined,
} from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import { useSession } from '../../store/session';
import {
  createAiTask,
  createConversation,
  errorCode,
  getAiTask,
  getDemand,
  getDemandMatches,
  getItem,
} from '@educycle/api';
import type { DemandMatchCandidate, ItemDetail } from '@educycle/api';
import { EmptyState, ErrorState, FileImage, LoadingBlock, PageHeader, formatCentsYuan } from '@educycle/shared';
import { OrderQuoteDrawer } from '../orders/OrderQuoteDrawer';

/** AI 重排后的候选（附 AI 分数与理由；未命中 AI 时 undefined）。 */
interface RankedCandidate {
  c: DemandMatchCandidate;
  aiScore?: number;
  aiReason?: string;
}

/**
 * 求租匹配页（09 §3.5）：规则候选（硬条件已过滤）+ AI 智能重排（12 §3.4）；
 * 候选卡片：查看商品 / 咨询（ITEM 会话）/ 去下单（试算抽屉携带 sourceDemandId）。
 */
export function DemandMatchesPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const { message } = App.useApp();
  const user = useSession((s) => s.user);

  const demandQ = useQuery({
    queryKey: ['demands', 'detail', id],
    queryFn: () => getDemand(id!),
    enabled: !!id,
  });
  const demand = demandQ.data;
  const iAmOwner = !!user && !!demand && user.id === demand.publisher.id;

  const matchesQ = useQuery({
    queryKey: ['demands', 'matches', id],
    queryFn: () => getDemandMatches(id!),
    enabled: !!id && iAmOwner && demand?.status === 'ACTIVE',
  });

  const candidates: RankedCandidate[] = (matchesQ.data?.candidates ?? []).map((c) => ({ c }));

  // —— AI 智能匹配（12 §3.4）：创建任务 → 轮询 → 候选集内按 score 降序重排 ——
  const [aiRanked, setAiRanked] = useState<RankedCandidate[] | null>(null);
  const [aiRunning, setAiRunning] = useState(false);
  const aiTimerRef = useRef<number | null>(null);
  const runAi = async () => {
    if (!id) return;
    setAiRunning(true);
    setAiRanked(null);
    try {
      const { taskId } = await createAiTask('DEMAND_MATCHING', { demandId: id });
      for (let i = 0; i < 20; i++) {
        await new Promise((r) => {
          aiTimerRef.current = window.setTimeout(r, 1500);
        });
        const task = await getAiTask(taskId);
        if (task.status === 'SUCCEEDED') {
          const out = (task.output ?? {}) as {
            candidates?: Array<{ itemId: string; score: number; reason?: string }>;
          };
          const scoreMap = new Map(
            (out.candidates ?? []).map((x) => [x.itemId, { score: x.score, reason: x.reason }]),
          );
          // 仅候选集内重排：AI 打分项按 score 降序，未打分项保持规则序居后
          const ranked: RankedCandidate[] = [];
          for (const { c } of candidates) {
            const s = scoreMap.get(c.itemId);
            ranked.push(s ? { c, aiScore: s.score, aiReason: s.reason } : { c });
          }
          ranked.sort((a, b) => (b.aiScore ?? -1) - (a.aiScore ?? -1));
          setAiRanked(ranked);
          message.success('AI 匹配已完成');
          return;
        }
        if (task.status === 'FAILED' || task.status === 'EXPIRED') {
          throw new Error(task.error ?? 'AI 任务失败');
        }
      }
      throw new Error('AI 任务超时');
    } catch (err) {
      message.error(aiErrorText(err instanceof Error ? err.message : 'AI 任务失败'));
    } finally {
      setAiRunning(false);
    }
  };
  useEffect(
    () => () => {
      if (aiTimerRef.current) window.clearTimeout(aiTimerRef.current);
    },
    [],
  );

  // —— 咨询候选商品物主（ITEM 会话，幂等） ——
  const convMut = useMutation({
    mutationFn: (itemId: string) => createConversation({ kind: 'ITEM', itemId }),
    onSuccess: (conv) => navigate(`/conversations/${conv.id}`),
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'VERIFICATION_REQUIRED') {
        message.warning('完成校园认证后即可咨询');
        navigate('/verification');
      } else {
        message.error(err instanceof Error ? err.message : '发起咨询失败，请重试');
      }
    },
  });

  // —— 去下单：取商品详情后打开试算抽屉（携带 sourceDemandId） ——
  const [quoteItem, setQuoteItem] = useState<ItemDetail | null>(null);
  const [quoteOpen, setQuoteOpen] = useState(false);
  const openQuote = async (itemId: string) => {
    try {
      const item = await getItem(itemId);
      setQuoteItem(item);
      setQuoteOpen(true);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '商品加载失败，可能已下架');
    }
  };

  if (demandQ.isLoading) return <LoadingBlock tip="加载中" />;
  if (demandQ.isError) {
    const code = errorCode(demandQ.error);
    if (code === 'NOT_FOUND') {
      return (
        <div style={{ maxWidth: 840, margin: '0 auto' }}>
          <EmptyState description="求租需求不存在或已下线">
            <Button type="primary" onClick={() => navigate('/demands')}>
              返回求租墙
            </Button>
          </EmptyState>
        </div>
      );
    }
    return <ErrorState message="加载失败" onRetry={() => void demandQ.refetch()} />;
  }
  if (!demand) return null;

  if (!iAmOwner) {
    return (
      <div style={{ maxWidth: 840, margin: '0 auto' }}>
        <EmptyState description="仅需求发布者可查看匹配结果">
          <Button type="primary" onClick={() => navigate(`/demands/${demand.id}`)}>
            返回需求详情
          </Button>
        </EmptyState>
      </div>
    );
  }
  if (demand.status !== 'ACTIVE') {
    return (
      <div style={{ maxWidth: 840, margin: '0 auto' }}>
        <EmptyState description="需求需处于生效中（审核通过且未过期）才能查看匹配">
          <Button type="primary" onClick={() => navigate(`/demands/${demand.id}`)}>
            返回需求详情
          </Button>
        </EmptyState>
      </div>
    );
  }

  const list = aiRanked ?? candidates;

  return (
    <div style={{ maxWidth: 840, margin: '0 auto' }}>
      <PageHeader
        title={`匹配商品 · ${demand.title}`}
        extra={
          <Space wrap>
            <Button onClick={() => navigate(`/demands/${demand.id}`)}>返回详情</Button>
            <Button
              icon={<RobotOutlined />}
              type="primary"
              ghost
              loading={aiRunning}
              disabled={candidates.length === 0}
              onClick={() => void runAi()}
            >
              AI 智能匹配
            </Button>
          </Space>
        }
      />

      <Alert
        type="info"
        showIcon
        message="候选实时变化，下单时以商品当前状态为准。AI 在规则匹配结果内重排，不生成新商品。"
        style={{ marginBottom: 12 }}
      />

      {matchesQ.isLoading ? (
        <LoadingBlock tip="规则匹配中" />
      ) : matchesQ.isError ? (
        <ErrorState message="匹配加载失败" onRetry={() => void matchesQ.refetch()} />
      ) : candidates.length === 0 ? (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={
            <div>
              <div>暂无满足全部硬性条件的商品</div>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                硬性条件：品类开启出租、商品可交易、日租 ≤ 预算、租期在商品允许范围内、必要规格逐项满足；条件不会自动放宽。
              </Typography.Text>
            </div>
          }
        >
          <Button type="primary" onClick={() => navigate(`/demands/${demand.id}`)}>
            去调整需求
          </Button>
        </Empty>
      ) : (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          {list.map(({ c, aiScore, aiReason }) => (
            <MatchCard
              key={c.itemId}
              c={c}
              aiScore={aiScore}
              aiReason={aiReason}
              consulting={convMut.isPending}
              onView={() => navigate(`/items/${c.itemId}`)}
              onConsult={() => convMut.mutate(c.itemId)}
              onOrder={() => void openQuote(c.itemId)}
            />
          ))}
        </div>
      )}

      {quoteItem && (
        <OrderQuoteDrawer
          open={quoteOpen}
          onClose={() => setQuoteOpen(false)}
          item={quoteItem}
          sourceDemandId={demand.id}
        />
      )}
    </div>
  );
}

/** 候选卡片：首图/标题/日租/押金 + 满足项（✓）+ 未满足提示（!）+ 操作。 */
function MatchCard({
  c,
  aiScore,
  aiReason,
  consulting,
  onView,
  onConsult,
  onOrder,
}: {
  c: DemandMatchCandidate;
  aiScore?: number;
  aiReason?: string;
  consulting: boolean;
  onView: () => void;
  onConsult: () => void;
  onOrder: () => void;
}) {
  return (
    <Card size="small" styles={{ body: { display: 'flex', gap: 12, alignItems: 'flex-start' } }}>
      <FileImage fileId={c.images[0] ?? null} width={88} height={88} />
      <div style={{ flex: 1, minWidth: 0 }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
          <Typography.Link strong onClick={onView} style={{ fontSize: 14 }}>
            {c.title}
          </Typography.Link>
          {aiScore != null && (
            <Tag color="purple" style={{ marginInlineEnd: 0 }}>
              AI 匹配度 {aiScore}
            </Tag>
          )}
        </div>
        <div style={{ fontSize: 13, color: '#4b5563', margin: '4px 0' }}>
          日租 {formatCentsYuan(c.dailyRentCents)}/天 ·{' '}
          {c.depositCents > 0 ? `押金 ${formatCentsYuan(c.depositCents)}` : '无押金'}
        </div>
        {aiReason && (
          <div style={{ fontSize: 12, color: '#531dab', marginBottom: 4 }}>{aiReason}</div>
        )}
        <div style={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
          {(c.matchReasons ?? []).map((r) => (
            <div key={r} style={{ fontSize: 12, color: '#389e0d', display: 'flex', gap: 4 }}>
              <CheckOutlined /> {r}
            </div>
          ))}
          {(c.unmet ?? []).map((r) => (
            <div key={r} style={{ fontSize: 12, color: '#d48806', display: 'flex', gap: 4 }}>
              <ExclamationOutlined /> {r}
            </div>
          ))}
        </div>
        <Space size={8} style={{ marginTop: 8 }} wrap>
          <Button size="small" onClick={onView}>
            查看商品
          </Button>
          <Button size="small" icon={<MessageOutlined />} loading={consulting} onClick={onConsult}>
            咨询
          </Button>
          <Button size="small" type="primary" icon={<ShoppingOutlined />} onClick={onOrder}>
            去下单
          </Button>
        </Space>
      </div>
    </Card>
  );
}

/** AI 错误码 → 用户文案（12 §3.1；失败不阻塞规则结果）。 */
function aiErrorText(msg: string): string {
  if (msg.includes('AI_NOT_CONFIGURED')) return 'AI 匹配不可用，已展示规则匹配结果';
  if (msg.includes('AI_TASK_LIMIT')) return '今日 AI 次数已用完（20 次/流程），请明天再试';
  if (msg.includes('AI_TIMEOUT') || msg.includes('AI_PROVIDER') || msg.includes('AI_BUSY') || msg.includes('RATE_LIMITED')) {
    return 'AI 服务繁忙，请稍后重试';
  }
  return 'AI 匹配失败，已展示规则匹配结果';
}
