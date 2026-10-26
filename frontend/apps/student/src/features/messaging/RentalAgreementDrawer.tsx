import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  Button,
  DatePicker,
  Divider,
  Drawer,
  Input,
  InputNumber,
  Select,
  Space,
  Spin,
  Typography,
  App,
} from 'antd';
import dayjs from 'dayjs';
import {
  FUND_TYPE_META,
  formatCentsYuan,
  newId,
} from '@educycle/shared';
import {
  errorCode,
  getItem,
  listMeetingPlaces,
  quoteRentalAgreement,
  submitRentalAgreement,
} from '@educycle/api';
import type { ItemDetail, OrderQuoteResponse } from '@educycle/api';

const QUOTE_DEBOUNCE_MS = 500;

function AmountRow({ label, value, strong }: { label: string; value: string; strong?: boolean }) {
  return (
    <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12 }}>
      <span style={{ fontSize: 13, color: '#6b7280' }}>{label}</span>
      <Typography.Text strong={strong} style={{ color: strong ? '#d4380d' : '#1f2937', fontSize: strong ? 14 : 13 }}>
        {value}
      </Typography.Text>
    </div>
  );
}

/**
 * 发起租赁约定抽屉（05 §3.5）：商品会话内由租客填写约定条件。
 * - 总租金/押金/租期/起租日期/交接安排 + 说明；金额以元填写（提交转分）；
 * - 表单合法后防抖自动试算；提交携带 expectedTotals 与幂等键（打开期间复用，重试不换键）；
 * - 提交成功不锁定商品，等待物主确认；金额不一致（QUOTE_CHANGED）重新试算再确认。
 */
export function RentalAgreementDrawer({
  open,
  onClose,
  item,
  sourceDemandId,
  onChanged,
}: {
  open: boolean;
  onClose: () => void;
  /** 会话关联商品（id + 标题）；抽屉内取详情补全租期约束与参考价。 */
  item: { id: string; title: string };
  /** 从求租需求匹配进入时携带的来源需求。 */
  sourceDemandId?: string;
  /** 提交成功后回调（页面刷新约定列表/订单/商品/通知）。 */
  onChanged: () => void;
}) {
  const { message } = App.useApp();
  const qc = useQueryClient();

  // 打开期间生成一次幂等键（网络重试复用）
  const idempotencyRef = useRef('');
  useEffect(() => {
    if (open) idempotencyRef.current = newId();
  }, [open]);

  const itemQ = useQuery({
    queryKey: ['items', 'detail', item.id],
    queryFn: () => getItem(item.id),
    enabled: open,
  });
  const detail: ItemDetail | undefined = itemQ.data;
  const minDays = detail?.minRentDays ?? 1;
  const maxDays = detail?.maxRentDays ?? 30;

  const [startDate, setStartDate] = useState<dayjs.Dayjs | null>(null);
  const [rentDays, setRentDays] = useState<number | null>(null);
  const [rentYuan, setRentYuan] = useState<number | null>(null);
  const [depositYuan, setDepositYuan] = useState<number | null>(null);
  const [meetingPlaceId, setMeetingPlaceId] = useState<string | undefined>(undefined);
  const [meetingTime, setMeetingTime] = useState<dayjs.Dayjs | null>(null);
  const [note, setNote] = useState('');
  const [quote, setQuote] = useState<OrderQuoteResponse | null>(null);
  const [quoting, setQuoting] = useState(false);
  const [quoteStale, setQuoteStale] = useState(false);

  // 打开时重置；以商品参考日租×最短租期预填约定租金（可改）
  useEffect(() => {
    if (!open) return;
    setStartDate(null);
    setRentDays(null);
    setRentYuan(detail ? Math.round(((detail.dailyRentCents ?? 0) * (detail.minRentDays ?? 1)) / 100) : null);
    setDepositYuan(detail ? Math.round((detail.depositCents ?? 0) / 100) : 0);
    setMeetingPlaceId(undefined);
    setMeetingTime(null);
    setNote('');
    setQuote(null);
    setQuoteStale(false);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, item.id]);

  const placesQ = useQuery({
    queryKey: ['meeting-places'],
    queryFn: listMeetingPlaces,
    enabled: open,
    staleTime: 10 * 60_000,
  });

  const rentCents = rentYuan != null ? Math.round(rentYuan * 100) : null;
  const depositCents = depositYuan != null ? Math.round(depositYuan * 100) : null;
  const valid =
    Boolean(startDate) &&
    rentDays != null &&
    rentDays >= minDays &&
    rentDays <= maxDays &&
    rentCents != null &&
    rentCents > 0 &&
    depositCents != null &&
    Boolean(meetingPlaceId) &&
    Boolean(meetingTime);

  // 表单合法后防抖试算
  useEffect(() => {
    if (!open || !valid || !startDate || rentDays == null || rentCents == null || depositCents == null) {
      if (!valid) setQuote(null);
      setQuoteStale(false);
      return;
    }
    const t = setTimeout(() => {
      setQuoting(true);
      setQuoteStale(false);
      quoteRentalAgreement(item.id, {
        startDate: startDate.format('YYYY-MM-DD'),
        rentDays,
        baseRentCents: rentCents,
        depositCents,
        meetingPlaceId: meetingPlaceId!,
        meetingTime: meetingTime!.toISOString(),
        agreementNote: note.trim() || undefined,
        sourceDemandId,
      })
        .then((q) => setQuote(q))
        .catch((e) => {
          setQuote(null);
          const code = errorCode(e);
          if (code === 'ITEM_OCCUPIED' || code === 'ITEM_NOT_AVAILABLE') {
            message.error('商品当前不可交易');
          } else if (code !== 'VALIDATION_ERROR') {
            message.error(e instanceof Error ? e.message : '试算失败，请重试');
          }
        })
        .finally(() => setQuoting(false));
    }, QUOTE_DEBOUNCE_MS);
    return () => clearTimeout(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, startDate, rentDays, rentCents, depositCents, meetingPlaceId, meetingTime, note, valid, item.id]);

  const submitMut = useMutation({
    mutationFn: () =>
      submitRentalAgreement(item.id, {
        startDate: startDate!.format('YYYY-MM-DD'),
        rentDays: rentDays!,
        baseRentCents: rentCents!,
        depositCents: depositCents!,
        meetingPlaceId: meetingPlaceId!,
        meetingTime: meetingTime!.toISOString(),
        agreementNote: note.trim() || undefined,
        sourceDemandId,
        expectedTotals: {
          dueAtHandoverCents: quote!.dueAtHandoverCents,
          dueAtReturnCents: quote!.dueAtReturnCents,
          depositCents: quote!.depositCents,
        },
        idempotencyKey: idempotencyRef.current,
      }),
    onSuccess: (res) => {
      message.success(res.created ? '已提交，等待物主确认，商品尚未锁定' : '约定已提交，请勿重复提交');
      qc.invalidateQueries({ queryKey: ['orders'] });
      qc.invalidateQueries({ queryKey: ['items'] });
      qc.invalidateQueries({ queryKey: ['my-items'] });
      qc.invalidateQueries({ queryKey: ['notifications'] });
      onChanged();
      onClose();
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'QUOTE_CHANGED') {
        setQuoteStale(true);
        setQuote(null);
        setMeetingTime((t) => (t ? t.clone() : t));
      } else if (code === 'AGREEMENT_EXISTS') {
        message.warning('已存在待确认的租赁约定，撤回后可重新提交');
        onChanged();
      } else if (code === 'PENDING_ORDER_LIMIT') {
        message.warning('待响应订单已达 3 单上限，请先处理');
      } else if (code === 'ITEM_OCCUPIED' || code === 'ITEM_NOT_AVAILABLE') {
        message.error('商品当前不可交易');
        qc.invalidateQueries({ queryKey: ['items'] });
      } else if (code === 'VERIFICATION_REQUIRED') {
        message.warning('完成校园认证后即可发起约定');
      } else if (code === 'RATE_LIMITED') {
        message.warning(err instanceof Error ? err.message : '操作过于频繁，请稍后再试');
      } else {
        message.error(err instanceof Error ? err.message : '提交失败，请重试');
      }
    },
  });

  return (
    <Drawer
      title="发起租赁约定"
      open={open}
      onClose={onClose}
      width="100%"
      destroyOnClose
      footer={
        <Button
          type="primary"
          block
          size="large"
          disabled={!quote || submitMut.isPending}
          loading={submitMut.isPending}
          onClick={() => submitMut.mutate()}
        >
          确认以上金额并提交约定
        </Button>
      }
    >
      <Space direction="vertical" size={12} style={{ width: '100%' }}>
        {/* 商品信息 */}
        <div style={{ display: 'flex', gap: 12 }}>
          <div style={{ minWidth: 0 }}>
            <Typography.Text strong ellipsis style={{ display: 'block', maxWidth: '100%' }}>
              {item.title}
            </Typography.Text>
            {itemQ.isLoading ? (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                商品加载中…
              </Typography.Text>
            ) : detail?.forRent ? (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                参考日租 {formatCentsYuan(detail.dailyRentCents)} · 押金 {formatCentsYuan(detail.depositCents)}
              </Typography.Text>
            ) : (
              <Alert type="warning" showIcon message="该商品未开启出租" style={{ marginTop: 4 }} />
            )}
          </div>
        </div>

        {/* 表单 */}
        <div style={{ background: '#fff', borderRadius: 12, padding: 16 }}>
          <Space direction="vertical" size={10} style={{ width: '100%' }}>
            <DatePicker
              value={startDate}
              onChange={setStartDate}
              disabledDate={(d) => d.isBefore(dayjs().startOf('day'))}
              placeholder="起租日期（≥ 今天）"
              allowClear={false}
              style={{ width: '100%' }}
            />
            <Space size={8} wrap>
              <span style={{ fontSize: 13, color: '#6b7280' }}>租期（天）</span>
              <InputNumber
                min={minDays}
                max={maxDays}
                value={rentDays}
                onChange={setRentDays}
                style={{ width: 100 }}
              />
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                商品允许 {minDays}–{maxDays} 天
              </Typography.Text>
            </Space>
            <Space size={8} wrap>
              <span style={{ fontSize: 13, color: '#6b7280' }}>约定总租金（元）</span>
              <InputNumber min={0.01} step={1} precision={2} value={rentYuan} onChange={setRentYuan} style={{ width: 140 }} />
            </Space>
            <Space size={8} wrap>
              <span style={{ fontSize: 13, color: '#6b7280' }}>押金（元，0=无押金）</span>
              <InputNumber min={0} step={1} precision={2} value={depositYuan} onChange={setDepositYuan} style={{ width: 140 }} />
            </Space>
            <Select
              placeholder="选择面交点"
              style={{ width: '100%' }}
              value={meetingPlaceId}
              onChange={setMeetingPlaceId}
              options={(placesQ.data ?? []).map((p) => ({ value: p.id, label: p.area ? `${p.name}（${p.area}）` : p.name }))}
              notFoundContent={placesQ.isLoading ? '加载中…' : '暂无可用面交点'}
            />
            <DatePicker
              showTime
              value={meetingTime}
              onChange={setMeetingTime}
              disabledDate={(d) => d.isBefore(dayjs().startOf('day'))}
              placeholder="面交时间"
              allowClear={false}
              style={{ width: '100%' }}
            />
            <Input.TextArea
              rows={2}
              maxLength={200}
              showCount
              placeholder="补充约定说明（选填），如物品使用要求、归还方式"
              value={note}
              onChange={(e) => setNote(e.target.value)}
            />
          </Space>
        </div>

        {/* 试算结果 */}
        {quoteStale && <Alert type="warning" showIcon message="商品条件已变化，请重新确认金额" />}
        {quoting && !quote && (
          <div style={{ textAlign: 'center', padding: 24 }}>
            <Spin tip="试算中" />
          </div>
        )}
        {quote && (
          <div style={{ background: '#fff', borderRadius: 12, padding: 16 }}>
            <Divider style={{ margin: '8px 0' }} />
            <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
              <AmountRow label={`约定租金（${quote.rentDays ?? '—'} 天）`} value={formatCentsYuan(quote.baseRentCents ?? 0)} />
              <AmountRow label="押金" value={quote.depositCents > 0 ? formatCentsYuan(quote.depositCents) : '无押金'} />
              {quote.fees.map((f, i) => (
                <AmountRow
                  key={i}
                  label={`${FUND_TYPE_META[f.type]?.label ?? f.type}${f.note ? `（${f.note}）` : ''}·归还时付`}
                  value={formatCentsYuan(f.amountCents)}
                />
              ))}
              <Divider style={{ margin: '6px 0' }} />
              <AmountRow label="面交时应付（租金+押金）" value={formatCentsYuan(quote.dueAtHandoverCents)} strong />
              {quote.dueAtReturnCents > 0 && (
                <AmountRow label="归还时应付" value={formatCentsYuan(quote.dueAtReturnCents)} strong />
              )}
              {quote.returnDueDate && (
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  应归还日期：{quote.returnDueDate}
                </Typography.Text>
              )}
            </div>
            <Typography.Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 8 }}>
              提交后等待物主确认；确认后商品锁定并进入交接流程。
            </Typography.Text>
          </div>
        )}
      </Space>
    </Drawer>
  );
}
