import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Card,
  Collapse,
  Input,
  Modal,
  Radio,
  Select,
  Space,
  Tag,
  Timeline,
  Typography,
  message,
} from 'antd';
import { ArrowLeftOutlined, ExclamationCircleOutlined } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import { abnormalCloseOrder, getAdminOrder, getHandover, listAdminCases, listOrderHandovers } from '@educycle/api';
import type { AbnormalCloseRequest, AdminCaseListItem, HandoverListItem, OrderDetail } from '@educycle/api';
import {
  CHANGE_STATUS_META,
  CHANGE_TYPE_META,
  DUE_CONTEXT_META,
  FileImage,
  HANDOVER_KIND_META,
  HANDOVER_STATUS_META,
  LoadingBlock,
  ErrorState,
  ORDER_EVENT_META,
  ORDER_STAGE_META,
  ORDER_TYPE_META,
  SETTLEMENT_META,
  FUND_TYPE_META,
  PageHeader,
  StatusTag,
  formatCentsYuan,
  formatDateTime,
  orderStageColor,
  orderStageLabel,
  useFileUrl,
} from '@educycle/shared';

const KINDS = ['SALE', 'RENT_OUT', 'RETURN'] as const;

/**
 * 管理端订单详情（06 §3.5）：只读展示阶段/商品/金额/安排/双方 + 变更历史 +
 * 各 kind 全部修订（含附件与确认明细）+ 款项确认明细 + 事件流 + 关联案件 + 异常关单。
 */
export function AdminOrderDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const qc = useQueryClient();

  const orderQ = useQuery({ queryKey: ['admin', 'orders', 'detail', id], queryFn: () => getAdminOrder(id!), retry: 0 });
  const handoversQ = useQuery({ queryKey: ['orders', 'handovers', id], queryFn: () => listOrderHandovers(id!), retry: 0, enabled: !!id });
  const casesQ = useQuery({ queryKey: ['admin', 'cases', { orderId: id }], queryFn: () => listAdminCases({ page: 0, size: 100 }), retry: 0 });

  const order = orderQ.data;
  const [openHandoverId, setOpenHandoverId] = useState<string | null>(null);
  const openHandoverQ = useQuery({
    queryKey: ['handover-detail', openHandoverId],
    queryFn: () => getHandover(openHandoverId!),
    enabled: !!openHandoverId,
    retry: 0,
  });

  const relatedCases: AdminCaseListItem[] = useMemo(
    () => (casesQ.data?.items ?? []).filter((c) => c.orderId === id),
    [casesQ.data, id],
  );

  const [closeOpen, setCloseOpen] = useState(false);
  const [reason, setReason] = useState('');
  const [whereabouts, setWhereabouts] = useState('');
  const [availability, setAvailability] = useState<'AVAILABLE' | 'OFF_SHELF'>('OFF_SHELF');
  const [fundSummary, setFundSummary] = useState('');
  const [caseIds, setCaseIds] = useState<string[]>([]);

  const closeMut = useMutation({
    mutationFn: (req: AbnormalCloseRequest) => abnormalCloseOrder(id!, req),
    onSuccess: () => {
      message.success('订单已异常关闭');
      setCloseOpen(false);
      void orderQ.refetch();
      void qc.invalidateQueries({ queryKey: ['admin', 'orders'] });
    },
    onError: (err) => message.error(err instanceof Error ? err.message : '关单失败'),
  });

  if (orderQ.isLoading) return <LoadingBlock tip="订单加载中" />;
  if (orderQ.isError)
    return (
      <div>
        <ErrorState message="订单加载失败" onRetry={() => void orderQ.refetch()} />
      </div>
    );
  if (!order) return null;

  const terminal = ['COMPLETED', 'CANCELLED', 'ABNORMAL_CLOSED'].includes(order.stage);
  const nickOf = (userId: string | null) => {
    if (!userId) return '—';
    if (order.buyer.id === userId) return order.buyer.nickname;
    if (order.owner.id === userId) return order.owner.nickname;
    return userId;
  };

  return (
    <div>
      <PageHeader
        title={
          <Space size={8}>
            <Button type="text" icon={<ArrowLeftOutlined />} onClick={() => navigate('/admin/orders')} style={{ padding: '0 4px' }} />
            订单详情
          </Space>
        }
        extra={
          <Space size={6} wrap>
            <StatusTag value={order.orderType} meta={ORDER_TYPE_META} />
            <StatusTag
              value={order.stage}
              meta={{
                ...ORDER_STAGE_META,
                [order.stage]: { label: orderStageLabel(order.stage, order.orderType), color: orderStageColor(order.stage) },
              }}
            />
            {order.disputeFlag && <Tag color="red">争议中</Tag>}
            {!terminal && (
              <Button danger icon={<ExclamationCircleOutlined />} onClick={() => setCloseOpen(true)}>
                异常关单
              </Button>
            )}
          </Space>
        }
      >
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          单号 {order.orderNo} · 买方 {order.buyer.nickname} · 物主 {order.owner.nickname}
        </Typography.Text>
      </PageHeader>

      <Space direction="vertical" size={12} style={{ width: '100%' }}>
        {/* 商品 / 金额 / 安排 */}
        <Card size="small" title={<Typography.Text strong>商品与金额</Typography.Text>}>
          <div style={{ display: 'flex', gap: 12 }}>
            {order.item.image ? <FileImage fileId={order.item.image} width={64} height={64} /> : null}
            <div>
              <Typography.Text strong>{order.item.title}</Typography.Text>
              {order.item.categoryName && (
                <div>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    {order.item.categoryName}
                  </Typography.Text>
                </div>
              )}
            </div>
          </div>
          <div style={{ marginTop: 10, display: 'flex', flexDirection: 'column', gap: 4, fontSize: 13 }}>
            <RowLine
              k={order.orderType === 'RENTAL' ? `约定总租金（${order.amounts.rentDays ?? '—'} 天）` : '售价'}
              v={formatCentsYuan(order.orderType === 'RENTAL' ? order.amounts.baseRentCents : order.amounts.unitPriceCents)}
            />
            {order.orderType === 'RENTAL' && (
              <RowLine k="押金" v={order.amounts.depositCents > 0 ? formatCentsYuan(order.amounts.depositCents) : '无押金'} />
            )}
            {order.amounts.fees.map((f, i) => (
              <RowLine key={i} k={`${FUND_TYPE_META[f.type]?.label ?? f.type}${f.note ? `（${f.note}）` : ''}`} v={formatCentsYuan(f.amountCents)} />
            ))}
            <RowLine k="订单总额" v={formatCentsYuan(order.amounts.totalCents)} strong />
          </div>
          <div style={{ marginTop: 10, display: 'flex', flexDirection: 'column', gap: 4, fontSize: 13 }}>
            {order.orderType === 'RENTAL' && <RowLine k="开始日期" v={order.schedule.startDate ?? '—'} />}
            {order.orderType === 'RENTAL' && <RowLine k="应归还日期" v={order.schedule.returnDueDate ?? '—'} />}
            <RowLine k="面交点" v={order.schedule.meetingPlace ?? '—'} />
            <RowLine k="面交时间" v={formatDateTime(order.schedule.meetingTime, true)} />
            {order.schedule.returnMeetingPlace && <RowLine k="归还面交点" v={order.schedule.returnMeetingPlace} />}
            {order.schedule.returnMeetingTime && <RowLine k="归还时间" v={formatDateTime(order.schedule.returnMeetingTime, true)} />}
          </div>
          <div style={{ marginTop: 10, display: 'flex', gap: 16, flexWrap: 'wrap', fontSize: 13 }}>
            {order.sourceConversationId && (
              <Typography.Link onClick={() => navigate(`/admin/conversations/${order.sourceConversationId}`)}>
                协商会话（来源商品会话）
              </Typography.Link>
            )}
            {order.orderConversationId && (
              <Typography.Link onClick={() => navigate(`/admin/conversations/${order.orderConversationId}`)}>
                订单会话
              </Typography.Link>
            )}
            {!order.sourceConversationId && !order.orderConversationId && (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                无关联会话
              </Typography.Text>
            )}
          </div>
        </Card>

        {/* 变更历史 */}
        <Card size="small" title={<Typography.Text strong>变更历史（{order.changes.length}）</Typography.Text>}>
          {order.changes.length === 0 ? (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              无变更
            </Typography.Text>
          ) : (
            <Space direction="vertical" size={8} style={{ width: '100%' }}>
              {[...order.changes].reverse().map((c) => (
                <div key={c.id} style={{ background: '#fafafa', borderRadius: 8, padding: 8 }}>
                  <Space size={8} wrap>
                    <StatusTag value={c.type} meta={CHANGE_TYPE_META} />
                    <StatusTag value={c.status} meta={CHANGE_STATUS_META} />
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {c.proposedBy} · {formatDateTime(c.createdAt)}
                    </Typography.Text>
                  </Space>
                  {c.responseNote && (
                    <div style={{ marginTop: 4 }}>
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        处理说明：{c.responseNote}
                      </Typography.Text>
                    </div>
                  )}
                </div>
              ))}
            </Space>
          )}
        </Card>

        {/* 交接单（全部修订） */}
        <Card size="small" title={<Typography.Text strong>交接单（全部修订）</Typography.Text>}>
          {(handoversQ.data ?? []).length === 0 ? (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              无交接单
            </Typography.Text>
          ) : (
            <Collapse
              size="small"
              activeKey={openHandoverId ? [openHandoverId] : []}
              onChange={(keys) => setOpenHandoverId(typeof keys === 'string' ? keys : keys[keys.length - 1] ?? null)}
              items={KINDS.flatMap((kind) =>
                (handoversQ.data ?? [])
                  .filter((h) => h.kind === kind)
                  .sort((a, b) => b.revision - a.revision)
                  .map((h) => ({
                    key: h.id,
                    label: (
                      <Space size={8}>
                        <StatusTag value={h.kind} meta={HANDOVER_KIND_META} />
                        <span style={{ fontSize: 13 }}>第 {h.revision} 版</span>
                        <StatusTag value={h.status} meta={HANDOVER_STATUS_META} />
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                          {nickOf(h.submittedBy)} · {formatDateTime(h.createdAt)}
                        </Typography.Text>
                      </Space>
                    ),
                    children: (
                      <HandoverDetailPanel handoverId={h.id} loading={openHandoverQ.isLoading} detail={openHandoverId === h.id ? openHandoverQ.data : undefined} nickOf={nickOf} />
                    ),
                  })),
              )}
            />
          )}
        </Card>

        {/* 款项确认明细 */}
        <Card size="small" title={<Typography.Text strong>款项确认明细</Typography.Text>}>
          {order.funds.length === 0 ? (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              无款项
            </Typography.Text>
          ) : (
            <Space direction="vertical" size={8} style={{ width: '100%' }}>
              {order.funds.map((f) => (
                <div key={f.id} style={{ background: '#fafafa', borderRadius: 8, padding: 8 }}>
                  <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8, flexWrap: 'wrap' }}>
                    <Space size={8}>
                      <Typography.Text strong style={{ fontSize: 13 }}>
                        {FUND_TYPE_META[f.type]?.label ?? f.type} {formatCentsYuan(f.amountCents)}
                      </Typography.Text>
                      {f.disputed && <Tag color="red">存在异议</Tag>}
                      {f.payerDeclared && f.payeeConfirmed && !f.disputed && <Tag color="success">双方已确认</Tag>}
                    </Space>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {SETTLEMENT_META[f.settlement]?.label ?? f.settlement} · {DUE_CONTEXT_META[f.dueContext] ?? f.dueContext}
                    </Typography.Text>
                  </div>
                  <div style={{ marginTop: 4 }}>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      付款方声明：{f.payerDeclared ? '已声明支付' : '未声明'} · 收款方确认：
                      {f.payeeConfirmed ? '已确认收到' : '未确认'}
                    </Typography.Text>
                  </div>
                  {f.note && (
                    <div style={{ marginTop: 2 }}>
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        备注：{f.note}
                      </Typography.Text>
                    </div>
                  )}
                </div>
              ))}
            </Space>
          )}
        </Card>

        {/* 事件流 */}
        <Card size="small" title={<Typography.Text strong>事件流（最近 {order.timeline.length} 条）</Typography.Text>}>
          <Timeline
            items={[...order.timeline]
              .sort((a, b) => (a.at < b.at ? 1 : -1))
              .map((e) => ({
                color: e.type.includes('REJECT') || e.type.includes('DISPUTE') ? 'red' : e.type.includes('CONFIRM') || e.type.includes('ACCEPT') || e.type.includes('COMPLETED') ? 'green' : 'blue',
                children: (
                  <div>
                    <Typography.Text style={{ fontSize: 13 }}>{ORDER_EVENT_META[e.type] ?? e.type}</Typography.Text>
                    <div>
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        {formatDateTime(e.at)} · {e.actorId ? nickOf(e.actorId) : '系统'}
                      </Typography.Text>
                    </div>
                  </div>
                ),
              }))}
          />
        </Card>

        {/* 关联案件 */}
        <Card size="small" title={<Typography.Text strong>关联案件（{relatedCases.length}）</Typography.Text>}>
          {relatedCases.length === 0 ? (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              无关联案件
            </Typography.Text>
          ) : (
            <Space direction="vertical" size={8} style={{ width: '100%' }}>
              {relatedCases.map((c) => (
                <div key={c.id} style={{ background: '#fafafa', borderRadius: 8, padding: 8, display: 'flex', justifyContent: 'space-between', gap: 8, flexWrap: 'wrap' }}>
                  <Space size={8}>
                    <Typography.Link onClick={() => navigate(`/admin/cases/${c.id}`)} strong style={{ fontSize: 13 }}>
                      案件 {c.id}
                    </Typography.Link>
                    <Tag>{c.kind}</Tag>
                    <Tag>{c.status}</Tag>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      举报人 {c.reporterName}
                    </Typography.Text>
                  </Space>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    {formatDateTime(c.createdAt)}
                  </Typography.Text>
                </div>
              ))}
            </Space>
          )}
        </Card>
      </Space>

      {/* 异常关单 Modal */}
      <Modal
        title="异常关单"
        open={closeOpen}
        onCancel={() => setCloseOpen(false)}
        confirmLoading={closeMut.isPending}
        okText="确认关单"
        okButtonProps={{ danger: true }}
        onOk={() => {
          if (!reason.trim() || !whereabouts.trim() || !fundSummary.trim()) {
            message.warning('请填写处置理由、物品去向、资金说明');
            return;
          }
          closeMut.mutate({
            reason: reason.trim(),
            itemWhereabouts: whereabouts.trim(),
            itemAvailability: availability,
            fundSummary: fundSummary.trim(),
            caseIds: caseIds.length > 0 ? caseIds : undefined,
          });
        }}
        width={560}
      >
        <Space direction="vertical" size={10} style={{ width: '100%' }}>
          <Input.TextArea value={reason} onChange={(e) => setReason(e.target.value)} placeholder="处置理由（必填）" rows={2} maxLength={500} />
          <Input.TextArea value={whereabouts} onChange={(e) => setWhereabouts(e.target.value)} placeholder="物品去向（必填：已归还/在物主处/在承租方处/遗失/其他说明）" rows={2} maxLength={500} />
          <Radio.Group value={availability} onChange={(e) => setAvailability(e.target.value)}>
            <Radio value="OFF_SHELF">OFF_SHELF 保持下架</Radio>
            <Radio value="AVAILABLE">AVAILABLE 重新上架</Radio>
          </Radio.Group>
          <Input.TextArea value={fundSummary} onChange={(e) => setFundSummary(e.target.value)} placeholder="双方资金情况说明（必填）" rows={2} maxLength={500} />
          <Select
            mode="multiple"
            value={caseIds}
            onChange={setCaseIds}
            placeholder="关联案件（可选）"
            style={{ width: '100%' }}
            options={relatedCases.map((c) => ({ value: c.id, label: `案件 ${c.id}（${c.kind}/${c.status}）` }))}
          />
          <Alert
            type="info"
            showIcon
            message="将释放商品占用并关闭订单；不改变任何未结款项的确认状态，不视为替任何一方确认到账或承认责任。"
          />
        </Space>
      </Modal>
    </div>
  );
}

function RowLine({ k, v, strong }: { k: string; v: string; strong?: boolean }) {
  return (
    <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12 }}>
      <span style={{ color: '#6b7280' }}>{k}</span>
      <Typography.Text strong={strong} style={{ color: strong ? '#d4380d' : '#1f2937' }}>
        {v}
      </Typography.Text>
    </div>
  );
}

function HandoverDetailPanel({
  handoverId,
  loading,
  detail,
  nickOf,
}: {
  handoverId: string;
  loading: boolean;
  detail: import('@educycle/api').HandoverDetail | undefined;
  nickOf: (id: string | null) => string;
}) {
  if (loading) return <LoadingBlock tip="加载交接单" />;
  if (!detail || detail.id !== handoverId)
    return <Typography.Text type="secondary" style={{ fontSize: 12 }}>点击加载…</Typography.Text>;
  return (
    <Space direction="vertical" size={10} style={{ width: '100%' }}>
      <div>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          提交人 {nickOf(detail.submittedBy)} · 确认方 {detail.confirmedBy.map(nickOf).join('、') || '—'}
          {detail.itemState ? ` · 物品状态 ${detail.itemState}` : ''}
        </Typography.Text>
      </div>
      <div>
        <Typography.Text strong style={{ fontSize: 13 }}>
          检查项
        </Typography.Text>
        <div style={{ marginTop: 4, display: 'flex', flexDirection: 'column', gap: 4 }}>
          {detail.checklist.map((c, i) => (
            <div key={i} style={{ display: 'flex', justifyContent: 'space-between', gap: 8 }}>
              <span style={{ fontSize: 13 }}>{c.label}</span>
              <span style={{ fontSize: 12, color: c.result === 'BAD' ? '#cf1322' : '#389e0d' }}>
                {{ OK: '无异常', BAD: '有异常', NA: '不适用' }[c.result]}
                {c.note ? `（${c.note}）` : ''}
              </span>
            </div>
          ))}
        </div>
      </div>
      {detail.flaws && (
        <div>
          <Typography.Text strong style={{ fontSize: 13 }}>
            物品瑕疵
          </Typography.Text>
          <div style={{ marginTop: 2 }}>
            <Typography.Text style={{ fontSize: 13 }}>{detail.flaws}</Typography.Text>
          </div>
        </div>
      )}
      {detail.accessories.length > 0 && (
        <div>
          <Typography.Text strong style={{ fontSize: 13 }}>
            配件核对
          </Typography.Text>
          <div style={{ marginTop: 2 }}>
            <Typography.Text style={{ fontSize: 13 }}>{detail.accessories.join('、')}</Typography.Text>
          </div>
        </div>
      )}
      {detail.note && (
        <div>
          <Typography.Text strong style={{ fontSize: 13 }}>
            备注
          </Typography.Text>
          <div style={{ marginTop: 2 }}>
            <Typography.Text style={{ fontSize: 13 }}>{detail.note}</Typography.Text>
          </div>
        </div>
      )}
      {detail.photoFileIds.length > 0 && (
        <div>
          <Typography.Text strong style={{ fontSize: 13 }}>
            照片
          </Typography.Text>
          <div style={{ marginTop: 6, display: 'flex', flexWrap: 'wrap', gap: 6 }}>
            {detail.photoFileIds.map((fid) => (
              <FileImage key={fid} fileId={fid} width={64} height={64} />
            ))}
          </div>
        </div>
      )}
      {detail.videoFileIds.length > 0 && (
        <div>
          <Typography.Text strong style={{ fontSize: 13 }}>
            视频
          </Typography.Text>
          <div style={{ marginTop: 6 }}>
            {detail.videoFileIds.map((fid) => (
              <AdminHandoverVideo key={fid} fileId={fid} />
            ))}
          </div>
        </div>
      )}
    </Space>
  );
}

function AdminHandoverVideo({ fileId }: { fileId: string }) {
  const { url } = useFileUrl(fileId);
  if (!url) return <Typography.Text type="secondary" style={{ fontSize: 12 }}>加载中…</Typography.Text>;
  return <video src={url} controls style={{ width: '100%', maxHeight: 240, borderRadius: 8, marginTop: 6 }} />;
}
