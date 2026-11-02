import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Checkbox,
  Divider,
  Input,
  InputNumber,
  Modal,
  Popconfirm,
  Radio,
  Space,
  Tag,
  Typography,
  message,
} from 'antd';
import { ArrowLeftOutlined, CheckCircleOutlined, FormOutlined, RobotOutlined } from '@ant-design/icons';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import {
  confirmHandover,
  createAiTask,
  errorCode,
  getAiTask,
  getHandover,
  getHandoverTemplate,
  getOrder,
  listOrderHandovers,
  submitHandover,
} from '@educycle/api';
import type { HandoverChecklistItem, HandoverDetail, OrderDetail } from '@educycle/api';
import {
  FileImage,
  FileUpload,
  HANDOVER_KIND_META,
  HANDOVER_STATUS_META,
  LoadingBlock,
  ErrorState,
  PageHeader,
  StatusTag,
  formatCentsYuan,
  formatDateTime,
  useFileUrl,
} from '@educycle/shared';
import { useSession } from '../../store/session';

const KINDS = ['SALE', 'RENT_OUT', 'RETURN'] as const;
type Kind = (typeof KINDS)[number];

const RESULT_OPTIONS = [
  { label: '无异常', value: 'OK' },
  { label: '有异常', value: 'BAD' },
  { label: '不适用', value: 'NA' },
];

interface RowState {
  result: 'OK' | 'BAD' | 'NA' | null;
  note: string;
}

/**
 * 交接单页（07 §3.1）：模板 + AI 补充检查项 + 检查项表单 + 瑕疵/配件/备注 + 物品状态（RETURN 物主）
 * + 照片/视频 + 提交/修订/确认 + 版本列表。提交人自动确认；对方确认或双方确认后冻结只读。
 */
export function HandoverPage() {
  const { id, kind } = useParams<{ id: string; kind: string }>();
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();
  const qc = useQueryClient();
  const myId = useSession((s) => s.user?.id);
  const k: Kind = KINDS.includes(kind as Kind) ? (kind as Kind) : 'SALE';

  const orderQ = useQuery({
    queryKey: ['orders', 'detail', id],
    queryFn: () => getOrder(id!),
    retry: 0,
  });
  const templateQ = useQuery({
    queryKey: ['handover-template', id, k],
    queryFn: () => getHandoverTemplate(id!, k),
    retry: 0,
  });
  const listQ = useQuery({
    queryKey: ['orders', 'handovers', id],
    queryFn: () => listOrderHandovers(id!),
    retry: 0,
  });
  const latest = (listQ.data ?? [])
    .filter((h) => h.kind === k)
    .sort((a, b) => b.revision - a.revision)[0];
  const detailQ = useQuery({
    queryKey: ['handover-detail', latest?.id],
    queryFn: () => getHandover(latest!.id),
    enabled: !!latest,
    retry: 0,
  });

  const order: OrderDetail | undefined = orderQ.data;
  const detail = detailQ.data;
  const iAmOwner = !!order && myId != null && order.owner.id === myId;
  const canSubmit = !!order && (order.allowedActions ?? []).includes('submitHandover');
  const stageMismatch =
    !!order &&
    !(
      (k === 'SALE' || k === 'RENT_OUT') &&
        (order.stage === 'AWAITING_HANDOVER') ||
      (k === 'RETURN' && (order.stage === 'RENTING' || order.stage === 'AWAITING_RETURN'))
    );

  // —— 表单状态 ——
  const [editing, setEditing] = useState(false);
  const [rows, setRows] = useState<Record<string, RowState>>({});
  const [flaws, setFlaws] = useState('');
  const [accs, setAccs] = useState<string[]>([]);
  const [note, setNote] = useState('');
  const [itemState, setItemState] = useState<'AVAILABLE' | 'OFF_SHELF' | null>(null);
  const [photos, setPhotos] = useState<string[]>([]);
  const [videos, setVideos] = useState<string[]>([]);
  const [hintsDismissed, setHintsDismissed] = useState(false);
  const [aiRunning, setAiRunning] = useState(false);
  // 线下结算声明（RETURN 且押金>0 时填押金退还/扣减）
  const [offlineSettled, setOfflineSettled] = useState(false);
  const [refundYuan, setRefundYuan] = useState<number | null>(null);
  const [deductYuan, setDeductYuan] = useState<number | null>(0);
  const [deductReason, setDeductReason] = useState('');
  const [showValidation, setShowValidation] = useState(false);
  const settlementRef = useRef<HTMLDivElement>(null);
  const actionBarRef = useRef<HTMLDivElement>(null);
  const aiTimerRef = useRef<number | null>(null);
  const focusConfirm = searchParams.get('focus') === 'confirm';

  /** RETURN 且押金>0：需填写押金处理明细。 */
  const depositCents = k === 'RETURN' && iAmOwner ? (order?.amounts.depositCents ?? 0) : 0;
  const needsDeposit = depositCents > 0;

  const template = templateQ.data;

  // 模板加载后初始化行（仅新建态）
  useEffect(() => {
    if (!template || !order) return;
    setRows((prev) => {
      if (Object.keys(prev).length > 0) return prev;
      const init: Record<string, RowState> = {};
      for (const label of [...template.baseChecklist, ...template.aiExtraItems]) {
        init[label] = { result: null, note: '' };
      }
      return init;
    });
    setAccs((prev) => (prev.length > 0 ? prev : [...template.accessories]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [template, order?.id]);

  // 修订回填：进入编辑且存在当前修订
  useEffect(() => {
    if (!editing || !detail) return;
    const init: Record<string, RowState> = {};
    for (const label of [...(template?.baseChecklist ?? []), ...(template?.aiExtraItems ?? [])]) {
      const found = detail.checklist.find((c) => c.label === label);
      init[label] = { result: found?.result ?? null, note: found?.note ?? '' };
    }
    setRows(init);
    setFlaws(detail.flaws ?? '');
    setAccs(detail.accessories ?? []);
    setNote(detail.note ?? '');
    setItemState((detail.itemState as 'AVAILABLE' | 'OFF_SHELF') ?? null);
    setPhotos(detail.photoFileIds ?? []);
    setVideos(detail.videoFileIds ?? []);
    const s = detail.settlementSummary as
      | {
          offlineSettled?: boolean;
          depositRefundCents?: number | string;
          depositDeductionCents?: number | string;
          deductionReason?: string;
        }
      | null;
    setOfflineSettled(!!s?.offlineSettled);
    setRefundYuan(s?.depositRefundCents != null ? Number(s.depositRefundCents) / 100 : null);
    setDeductYuan(s?.depositDeductionCents != null ? Number(s.depositDeductionCents) / 100 : 0);
    setDeductReason(s?.deductionReason ?? '');
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [editing, detail?.id]);

  // —— 刷新 ——
  const refresh = () => {
    void orderQ.refetch();
    void listQ.refetch();
    void templateQ.refetch();
    if (latest?.id) void detailQ.refetch();
    qc.invalidateQueries({ queryKey: ['orders', 'list'] });
  };

  // —— AI 补充检查项：创建任务 → 轮询 → 成功后重取模板 ——
  const runAi = async () => {
    if (!order) return;
    setAiRunning(true);
    try {
      const { taskId } = await createAiTask('HANDOVER_CHECKLIST', {
        itemId: order.item.id,
        handoverKind: k,
      });
      // 轮询（1.5s × 最多 20 次）
      for (let i = 0; i < 20; i++) {
        await new Promise((r) => {
          aiTimerRef.current = window.setTimeout(r, 1500);
        });
        const task = await getAiTask(taskId);
        if (task.status === 'SUCCEEDED') {
          await templateQ.refetch();
          message.success('AI 补充检查项已生成');
          // 新 AI 项并入表单（未选结果）
          setRows((prev) => {
            const next = { ...prev };
            for (const label of templateQ.data?.aiExtraItems ?? []) {
              if (!next[label]) next[label] = { result: null, note: '' };
            }
            return next;
          });
          return;
        }
        if (task.status === 'FAILED' || task.status === 'EXPIRED') {
          throw new Error(task.error ?? 'AI 任务失败');
        }
      }
      throw new Error('AI 任务超时');
    } catch (err) {
      message.error(err instanceof Error ? err.message : 'AI 补充检查项生成失败，可重试');
    } finally {
      setAiRunning(false);
    }
  };
  useEffect(() => () => {
    if (aiTimerRef.current) window.clearTimeout(aiTimerRef.current);
  }, []);

  // —— 提交 / 修订 ——
  const buildSettlement = (): {
    offlineSettled: boolean;
    depositRefundCents?: number;
    depositDeductionCents?: number;
    deductionReason?: string;
  } => {
    const base = { offlineSettled };
    if (!needsDeposit) return base;
    return {
      ...base,
      depositRefundCents: Math.round((refundYuan ?? 0) * 100),
      depositDeductionCents: Math.round((deductYuan ?? 0) * 100),
      ...(deductYuan && deductYuan > 0 ? { deductionReason: deductReason.trim() } : {}),
    };
  };
  const settlementValid =
    offlineSettled &&
    (!needsDeposit ||
      (refundYuan != null &&
        deductYuan != null &&
        Math.abs((refundYuan + deductYuan) * 100 - depositCents) < 1 &&
        (!deductYuan || deductYuan === 0 || deductReason.trim().length > 0)));

  const submitMut = useMutation({
    mutationFn: () =>
      submitHandover(id!, {
        kind: k,
        checklist: checklistForSubmit(),
        flaws: flaws || undefined,
        accessories: accs,
        fileIds: [...photos, ...videos],
        note: note || undefined,
        itemState: k === 'RETURN' && iAmOwner ? itemState ?? undefined : undefined,
        settlementSummary: buildSettlement(),
      }),
    onSuccess: () => {
      message.success('交接单已提交，已自动确认');
      setEditing(false);
      setShowValidation(false);
      refresh();
    },
    onError: (err) => {
      message.error(err instanceof Error ? err.message : '提交失败，请重试');
    },
  });

  // —— 确认 ——
  const confirmMut = useMutation({
    mutationFn: () => confirmHandover(latest!.id),
    onSuccess: () => {
      message.success('已确认交接单');
      refresh();
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'HANDOVER_REVISION_CHANGED') {
        message.warning('交接单已被修订，请确认最新版本');
        refresh();
      } else if (code === 'HANDOVER_STAGE_MISMATCH') {
        message.warning('当前订单阶段不允许该交接');
        void orderQ.refetch();
      } else {
        message.error(err instanceof Error ? err.message : '确认失败');
      }
    },
  });

  // 从订单详情“确认交接单”进入：自动滚动到确认操作栏
  useEffect(() => {
    if (!focusConfirm || !detail) return;
    const confirmedByMe = (detail.confirmedBy ?? []).includes(myId ?? '');
    const bothConfirmed =
      detail.status === 'CONFIRMED' || (detail.confirmedBy ?? []).length >= 2;
    if (detail.submittedBy === myId || confirmedByMe || bothConfirmed) return;
    const timer = window.setTimeout(() => {
      actionBarRef.current?.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }, 200);
    return () => window.clearTimeout(timer);
  }, [focusConfirm, detail, myId]);

  if (orderQ.isLoading || templateQ.isLoading || (listQ.data && detailQ.isLoading))
    return <LoadingBlock tip="交接单加载中" />;
  if (orderQ.isError || templateQ.isError)
    return (
      <div style={{ maxWidth: 880, margin: '0 auto' }}>
        <ErrorState message="交接单加载失败" onRetry={() => {
          void orderQ.refetch();
          void templateQ.refetch();
        }} />
      </div>
    );
  if (!order || !template) return null;

  const fixedItems = template.baseChecklist;
  const aiItems = template.aiExtraItems;
  const allItems: { label: string; ai: boolean }[] = [
    ...fixedItems.map((label) => ({ label, ai: false })),
    ...aiItems.map((label) => ({ label, ai: true })),
  ];
  const iAmSubmitter = detail ? detail.submittedBy === myId : false;
  const iConfirmed = detail ? (detail.confirmedBy ?? []).includes(myId ?? '') : false;
  const bothConfirmed =
    detail != null &&
    ((detail.status === 'CONFIRMED') ||
      (detail.confirmedBy ?? []).length >= 2);
  const readOnly = detail != null && !editing;
  const canSubmitNow = !readOnly && canSubmit && !stageMismatch;
  const canEditRevision = !!detail && iAmSubmitter && !bothConfirmed && !editing && !stageMismatch;
  const canConfirmNow = !!detail && !iAmSubmitter && !iConfirmed && !bothConfirmed && !stageMismatch;
  const showActionBar = canSubmitNow || canEditRevision || canConfirmNow;

  const checklistForSubmit = (): HandoverChecklistItem[] =>
    allItems
      .filter((i) => rows[i.label]?.result != null)
      .map((i) => ({
        label: i.label,
        result: rows[i.label].result as 'OK' | 'BAD' | 'NA',
        note: rows[i.label].note?.trim() || undefined,
      }));

  const doSubmit = () => {
    setShowValidation(true);
    if (k === 'RETURN' && iAmOwner && !itemState) {
      message.warning({ key: 'handover-validation', content: '请选择归还后物品状态' });
      return;
    }
    if (!settlementValid) {
      settlementRef.current?.scrollIntoView({ behavior: 'smooth', block: 'center' });
      return;
    }
    submitMut.mutate();
  };

  return (
    <div style={{ maxWidth: 880, margin: '0 auto' }}>
      <PageHeader
        title={
          <Space size={8} wrap>
            <Button
              type="text"
              icon={<ArrowLeftOutlined />}
              onClick={() => navigate(`/orders/${order.id}`)}
              style={{ padding: '0 4px' }}
            />
            {HANDOVER_KIND_META[k]?.label ?? '交接单'}
            <StatusTag value={k} meta={HANDOVER_KIND_META} />
          </Space>
        }
        extra={detail ? (
          <Space size={6}>
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              第 {detail.revision} 版
            </Typography.Text>
            <StatusTag value={detail.status} meta={HANDOVER_STATUS_META} />
          </Space>
        ) : undefined}
      >
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          {order.item.title} · {formatDateTime(order.schedule.meetingTime)} 面交
        </Typography.Text>
      </PageHeader>

      {stageMismatch && (
        <Alert
          type="warning"
          showIcon
          message="当前订单阶段不允许该交接"
          description={
            <Button size="small" type="link" onClick={() => navigate(`/orders/${order.id}`)}>
              返回订单详情
            </Button>
          }
          style={{ marginBottom: 12 }}
        />
      )}
      {bothConfirmed && (
        <Alert
          type="success"
          showIcon
          message="双方已确认，交接内容冻结"
          description="发现新问题可通过订单纠纷或款项异议处理。"
          style={{ marginBottom: 12 }}
        />
      )}
      {detail && iAmSubmitter && !bothConfirmed && (
        <Alert
          type="info"
          showIcon
          message="等待对方确认"
          description={editing ? '修订后生成新版本，对方需重新确认。' : undefined}
          style={{ marginBottom: 12 }}
        />
      )}
      {detail && !iAmSubmitter && !iConfirmed && !bothConfirmed && (
        <Alert
          type="warning"
          showIcon
          message="对方已提交交接单，等待你确认"
          description="核对检查项、附件与线下款项声明后确认；确认后内容冻结。"
          style={{ marginBottom: 12 }}
        />
      )}
      {!hintsDismissed && template.shootHints.length > 0 && (
        <Alert
          type="info"
          showIcon
          closable
          message="拍摄提示"
          description={
            <ul style={{ margin: 0, paddingLeft: 18 }}>
              {template.shootHints.map((h, i) => (
                <li key={i}>{h}</li>
              ))}
            </ul>
          }
          onClose={() => setHintsDismissed(true)}
          style={{ marginBottom: 12 }}
        />
      )}

      <Space direction="vertical" size={12} style={{ width: '100%' }}>
        {/* 检查项 */}
        <div style={{ background: '#fff', borderRadius: 12, padding: 16 }}>
          <Space style={{ width: '100%', justifyContent: 'space-between', marginBottom: 10 }}>
            <Typography.Text strong>检查项（选填）</Typography.Text>
            {!readOnly && canSubmit && (
              <Button
                size="small"
                icon={<RobotOutlined />}
                loading={aiRunning}
                onClick={runAi}
              >
                AI 补充检查项
              </Button>
            )}
          </Space>
          {!readOnly && (
            <Typography.Paragraph type="secondary" style={{ fontSize: 12, marginBottom: 12 }}>
              按实际情况记录，未选择的项目表示未检查，不影响提交。
            </Typography.Paragraph>
          )}
          <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            {allItems.map((item) => {
              // 只读态直接取已提交内容（detail.checklist），编辑/新建态取表单状态
              const row =
                !editing && detail
                  ? (() => {
                      const c = detail.checklist.find((x) => x.label === item.label);
                      return c ? { result: c.result as RowState['result'], note: c.note ?? '' } : { result: null, note: '' };
                    })()
                  : rows[item.label] ?? { result: null, note: '' };
              return (
                <div key={item.label}>
                  <div
                    style={{
                      display: 'flex',
                      justifyContent: 'space-between',
                      alignItems: 'center',
                      gap: 10,
                      flexWrap: 'wrap',
                    }}
                  >
                    <Space size={6}>
                      <span style={{ fontSize: 13 }}>{item.label}</span>
                      {item.ai && <span style={{ color: '#722ed1', fontSize: 12 }}>AI 建议</span>}
                      {!readOnly && row.result == null && (
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>未检查</Typography.Text>
                      )}
                    </Space>
                    {!readOnly && (
                      <div
                        role="radiogroup"
                        aria-label={item.label}
                        style={{ display: 'flex', alignItems: 'center', gap: 4, flexWrap: 'wrap' }}
                      >
                        <Radio.Group
                          size="small"
                          optionType="button"
                          buttonStyle="solid"
                          options={RESULT_OPTIONS}
                          value={row.result}
                          onChange={(e) =>
                            setRows((p) => ({ ...p, [item.label]: { ...row, result: e.target.value } }))
                          }
                        />
                        {row.result != null && (
                          <Button
                            type="text"
                            size="small"
                            aria-label={`清除${item.label}的结果`}
                            onClick={() => setRows((p) => ({ ...p, [item.label]: { ...row, result: null } }))}
                          >
                            清除
                          </Button>
                        )}
                      </div>
                    )}
                    {readOnly && (
                      <span style={{ fontSize: 12, color: row.result == null ? '#8c8c8c' : row.result === 'BAD' ? '#cf1322' : '#389e0d' }}>
                        {row.result == null ? '未检查' : { OK: '无异常', BAD: '有异常', NA: '不适用' }[row.result]}
                      </span>
                    )}
                  </div>
                  {row.result === 'BAD' && (
                    <div style={{ marginTop: 6 }}>
                      {readOnly ? (
                        row.note ? (
                          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                            {row.note}
                          </Typography.Text>
                        ) : null
                      ) : (
                        <Input
                          value={row.note}
                          onChange={(e) =>
                            setRows((p) => ({ ...p, [item.label]: { ...row, note: e.target.value } }))
                          }
                          placeholder="异常说明（≤200 字）"
                          maxLength={200}
                          size="small"
                        />
                      )}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        </div>

        {/* 瑕疵 / 配件 / 备注 / 物品状态 */}
        <div style={{ background: '#fff', borderRadius: 12, padding: 16 }}>
          <Space direction="vertical" size={12} style={{ width: '100%' }}>
            <div>
              <Typography.Text strong style={{ fontSize: 13 }}>
                物品瑕疵
              </Typography.Text>
              {!readOnly ? (
                <Input.TextArea
                  value={flaws}
                  onChange={(e) => setFlaws(e.target.value)}
                  placeholder="本次交接发现的瑕疵（≤500 字）"
                  rows={3}
                  maxLength={500}
                  style={{ marginTop: 6 }}
                />
              ) : (
                detail?.flaws && (
                  <Typography.Text style={{ fontSize: 13, display: 'block', marginTop: 6 }}>
                    {detail.flaws}
                  </Typography.Text>
                )
              )}
              {!readOnly && template.defects.length > 0 && (
                <Typography.Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 4 }}>
                  发布瑕疵参考：{template.defects.join('；')}
                </Typography.Text>
              )}
            </div>
            {template.accessories.length > 0 && (
              <div>
                <Typography.Text strong style={{ fontSize: 13 }}>
                  配件核对
                </Typography.Text>
                <div style={{ marginTop: 6 }}>
                  <Checkbox.Group
                    value={accs}
                    onChange={(v) => setAccs(v as string[])}
                    options={template.accessories}
                    disabled={readOnly}
                  />
                </div>
              </div>
            )}
            {k === 'RETURN' && iAmOwner && (
              <div>
                <Typography.Text strong style={{ fontSize: 13 }}>
                  归还后物品状态（必填）
                </Typography.Text>
                <div style={{ marginTop: 6 }}>
                  <Radio.Group
                    value={(readOnly ? detail?.itemState : itemState) as 'AVAILABLE' | 'OFF_SHELF' | undefined}
                    onChange={(e) => setItemState(e.target.value)}
                    disabled={readOnly}
                  >
                    <Radio value="AVAILABLE">归还后可再次出租</Radio>
                    <Radio value="OFF_SHELF">待清洁或维修</Radio>
                  </Radio.Group>
                </div>
              </div>
            )}
            <div ref={settlementRef}>
              <Typography.Text strong style={{ fontSize: 13 }}>
                线下款项处理（必填）
              </Typography.Text>
              {!readOnly ? (
                <div style={{ marginTop: 6, display: 'flex', flexDirection: 'column', gap: 8 }}>
                  <Checkbox checked={offlineSettled} onChange={(e) => setOfflineSettled(e.target.checked)}>
                    确认款项已线下处理
                  </Checkbox>
                  {showValidation && !settlementValid && (
                    <Alert
                      type="warning"
                      showIcon
                      message={!offlineSettled
                        ? '请勾选“确认款项已线下处理”'
                        : '请核对押金明细：退还与扣减之和须等于押金，扣减时需填写原因'}
                    />
                  )}
                  {needsDeposit && offlineSettled && (
                    <>
                      <Space size={8} wrap>
                        <span style={{ fontSize: 13, color: '#6b7280' }}>退还押金（元）</span>
                        <InputNumber
                          min={0}
                          max={depositCents / 100}
                          step={1}
                          precision={2}
                          value={refundYuan}
                          onChange={setRefundYuan}
                          style={{ width: 130 }}
                        />
                        <span style={{ fontSize: 13, color: '#6b7280' }}>扣减押金（元）</span>
                        <InputNumber
                          min={0}
                          max={Math.max(0, depositCents / 100 - (refundYuan ?? 0))}
                          step={1}
                          precision={2}
                          value={deductYuan}
                          onChange={setDeductYuan}
                          style={{ width: 130 }}
                        />
                      </Space>
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        押金合计 {formatCentsYuan(depositCents)}，退还+扣减需与之一致。
                      </Typography.Text>
                      {(deductYuan ?? 0) > 0 && (
                        <Input
                          value={deductReason}
                          onChange={(e) => setDeductReason(e.target.value)}
                          placeholder="扣减原因（必填，≤200 字）"
                          maxLength={200}
                          size="small"
                        />
                      )}
                    </>
                  )}
                </div>
              ) : detail?.settlementSummary ? (
                <div style={{ marginTop: 6 }}>{settlementReadout(detail.settlementSummary)}</div>
              ) : null}
            </div>
            <div>
              <Typography.Text strong style={{ fontSize: 13 }}>
                备注
              </Typography.Text>
              {!readOnly ? (
                <Input.TextArea
                  value={note}
                  onChange={(e) => setNote(e.target.value)}
                  placeholder="其他需要说明的内容（≤500 字）"
                  rows={2}
                  maxLength={500}
                  style={{ marginTop: 6 }}
                />
              ) : (
                detail?.note && (
                  <Typography.Text style={{ fontSize: 13, display: 'block', marginTop: 6 }}>
                    {detail.note}
                  </Typography.Text>
                )
              )}
            </div>
          </Space>
        </div>

        {/* 照片 / 视频 */}
        <div style={{ background: '#fff', borderRadius: 12, padding: 16 }}>
          <Space direction="vertical" size={12} style={{ width: '100%' }}>
            <div>
              <Typography.Text strong style={{ fontSize: 13 }}>
                照片（选填，≤9 张，单张 ≤5MB）
              </Typography.Text>
              <div style={{ marginTop: 8 }}>
                {!readOnly ? (
                  <FileUpload
                    purpose="handover_photo"
                    value={photos}
                    onChange={setPhotos}
                    maxCount={9}
                    maxMB={5}
                    image
                    tip="可不上传，不影响提交。"
                  />
                ) : (
                  <PhotoGrid fileIds={detail?.photoFileIds ?? []} />
                )}
              </div>
            </div>
            <Divider style={{ margin: 0 }} />
            <div>
              <Typography.Text strong style={{ fontSize: 13 }}>
                视频（选填，≤2 个，单个 ≤50MB，mp4/mov/webm）
              </Typography.Text>
              <div style={{ marginTop: 8 }}>
                {!readOnly ? (
                  <FileUpload
                    purpose="handover_video"
                    value={videos}
                    onChange={setVideos}
                    maxCount={2}
                    maxMB={50}
                    accept="video/mp4,video/quicktime,video/webm"
                    image={false}
                    tip="可不上传，不影响提交。"
                  />
                ) : (
                  <VideoList fileIds={detail?.videoFileIds ?? []} />
                )}
              </div>
            </div>
          </Space>
        </div>

        {/* 版本列表 */}
        {(listQ.data ?? []).filter((h) => h.kind === k).length > 1 && (
          <div style={{ background: '#fff', borderRadius: 12, padding: 16 }}>
            <Typography.Text strong style={{ fontSize: 13 }}>
              历史版本
            </Typography.Text>
            <div style={{ marginTop: 8, display: 'flex', flexDirection: 'column', gap: 6 }}>
              {[...((listQ.data ?? []).filter((h) => h.kind === k))]
                .sort((a, b) => b.revision - a.revision)
                .map((h) => (
                  <div
                    key={h.id}
                    style={{
                      display: 'flex',
                      justifyContent: 'space-between',
                      gap: 8,
                      flexWrap: 'wrap',
                      padding: '6px 8px',
                      borderRadius: 8,
                      background: h.id === detail?.id ? '#f0f6ff' : '#fafafa',
                    }}
                  >
                    <Space size={8}>
                      <span style={{ fontSize: 13 }}>第 {h.revision} 版</span>
                      <StatusTag value={h.status} meta={HANDOVER_STATUS_META} />
                    </Space>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {h.submittedBy === myId ? '我' : '对方'} · {formatDateTime(h.createdAt)}
                    </Typography.Text>
                  </div>
                ))}
            </div>
          </div>
        )}
      </Space>

      {/* 底部固定操作栏：提交/修订/确认始终在手机首屏可达 */}
      {showActionBar && (
        <div
          ref={actionBarRef}
          style={{
            position: 'sticky',
            bottom: 0,
            zIndex: 10,
            marginTop: 12,
            padding: '10px 14px',
            background: 'rgba(255,255,255,0.98)',
            border: '1px solid #f0f0f0',
            borderRadius: 12,
            boxShadow: '0 -4px 12px rgba(0,0,0,0.06)',
            display: 'flex',
            gap: 10,
            justifyContent: 'flex-end',
            flexWrap: 'wrap',
          }}
        >
          {canSubmitNow && detail && iAmSubmitter && (
            <Button onClick={() => setEditing(false)}>取消修订</Button>
          )}
          {canEditRevision && (
            <Button onClick={() => setEditing(true)}>修订交接单</Button>
          )}
          {canSubmitNow && (
            <Button type="primary" size="large" icon={<FormOutlined />} loading={submitMut.isPending} onClick={doSubmit}>
              {detail && iAmSubmitter ? '提交修订（新版本）' : '提交交接单'}
            </Button>
          )}
          {canConfirmNow && (
            <Popconfirm
              title="确认交接单？"
              description="确认后交接内容冻结，双方不可再修订。"
              onConfirm={() => confirmMut.mutate()}
            >
              <Button type="primary" size="large" icon={<CheckCircleOutlined />} loading={confirmMut.isPending}>
                确认交接单
              </Button>
            </Popconfirm>
          )}
        </div>
      )}
    </div>
  );
}

function PhotoGrid({ fileIds }: { fileIds: string[] }) {
  const [preview, setPreview] = useState<string | null>(null);
  if (fileIds.length === 0)
    return <Typography.Text type="secondary" style={{ fontSize: 13 }}>未上传照片</Typography.Text>;
  return (
    <>
      <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8 }}>
        {fileIds.map((fid) => (
          <div key={fid} onClick={() => setPreview(fid)} style={{ cursor: 'pointer' }}>
            <FileImage fileId={fid} width={72} height={72} />
          </div>
        ))}
      </div>
      <Modal open={preview != null} footer={null} onCancel={() => setPreview(null)} width={640}>
        {preview ? (
          <FileImage fileId={preview} width={600} height={600} />
        ) : null}
      </Modal>
    </>
  );
}

function VideoList({ fileIds }: { fileIds: string[] }) {
  if (fileIds.length === 0)
    return <Typography.Text type="secondary" style={{ fontSize: 13 }}>未上传视频</Typography.Text>;
  return (
    <Space direction="vertical" size={10} style={{ width: '100%' }}>
      {fileIds.map((fid) => (
        <HandoverVideo key={fid} fileId={fid} />
      ))}
    </Space>
  );
}

function HandoverVideo({ fileId }: { fileId: string }) {
  const { url, error } = useFileUrl(fileId);
  const [retry, setRetry] = useState(0);
  if (error)
    return (
      <Space size={8}>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          视频加载失败
        </Typography.Text>
        <Button size="small" onClick={() => setRetry((r) => r + 1)}>
          重试
        </Button>
      </Space>
    );
  if (!url) return <Typography.Text type="secondary" style={{ fontSize: 12 }}>加载中…</Typography.Text>;
  return <video key={retry} src={url} controls style={{ width: '100%', maxHeight: 260, borderRadius: 8 }} />;
}

/** 只读态线下结算展示（押金退还/扣减明细）。 */
function settlementReadout(s: Record<string, unknown>) {
  const refund = Number(s.depositRefundCents ?? 0);
  const deduct = Number(s.depositDeductionCents ?? 0);
  return (
    <Space size={8} wrap>
      <Tag color="success">款项已线下处理</Tag>
      {refund > 0 && (
        <Typography.Text style={{ fontSize: 13 }}>退还押金 {formatCentsYuan(refund)}</Typography.Text>
      )}
      {deduct > 0 && (
        <Typography.Text style={{ fontSize: 13 }}>
          扣减押金 {formatCentsYuan(deduct)}
          {s.deductionReason ? `（${String(s.deductionReason)}）` : ''}
        </Typography.Text>
      )}
    </Space>
  );
}
