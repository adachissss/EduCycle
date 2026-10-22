import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  Button,
  DatePicker,
  Divider,
  Drawer,
  InputNumber,
  Modal,
  Radio,
  Select,
  Space,
  Spin,
  Typography,
  message,
} from 'antd';
import dayjs from 'dayjs';
import { useNavigate } from 'react-router-dom';
import {
  CONDITION_GRADE_META,
  FUND_TYPE_META,
  FileImage,
  StatusTag,
  formatCentsYuan,
  formatDateTime,
} from '@educycle/shared';
import { createOrder, errorCode, listMeetingPlaces, quoteOrder } from '@educycle/api';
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
 * 订单试算抽屉（06 §3.1）：商品详情“立即下单/立即租”触发。
 * 表单合法后防抖 500ms 自动试算；确认时回传 expectedTotals + idempotencyKey（抽屉存活期间复用，重试不换键）。
 */
export function OrderQuoteDrawer({
  open,
  onClose,
  item,
  sourceDemandId,
}: {
  open: boolean;
  onClose: () => void;
  item: ItemDetail;
  sourceDemandId?: string;
}) {
  const navigate = useNavigate();
  const qc = useQueryClient();
  const isRental = item.forRent;
  const both = item.forSale && item.forRent;

  // 抽屉打开期间生成一次幂等键
  const idempotencyRef = useRef('');
  useEffect(() => {
    if (open) idempotencyRef.current = crypto.randomUUID();
  }, [open]);

  const [orderType, setOrderType] = useState<'SALE' | 'RENTAL'>(item.forSale ? 'SALE' : 'RENTAL');
  const [startDate, setStartDate] = useState<dayjs.Dayjs | null>(null);
  const [rentDays, setRentDays] = useState<number | null>(null);
  const [meetingPlaceId, setMeetingPlaceId] = useState<string | undefined>(undefined);
  const [meetingTime, setMeetingTime] = useState<dayjs.Dayjs | null>(null);
  const [quote, setQuote] = useState<OrderQuoteResponse | null>(null);
  const [quoting, setQuoting] = useState(false);
  const [quoteStale, setQuoteStale] = useState(false);
  const [noticeOpen, setNoticeOpen] = useState(false);

  // 切换商品时重置表单与试算
  useEffect(() => {
    setOrderType(item.forSale ? 'SALE' : 'RENTAL');
    setStartDate(null);
    setRentDays(null);
    setMeetingPlaceId(undefined);
    setMeetingTime(null);
    setQuote(null);
    setQuoteStale(false);
  }, [item.id]);

  const placesQ = useQuery({
    queryKey: ['meeting-places'],
    queryFn: listMeetingPlaces,
    enabled: open,
    staleTime: 10 * 60_000,
  });

  const rental = orderType === 'RENTAL';
  const valid =
    Boolean(meetingPlaceId) &&
    Boolean(meetingTime) &&
    (!rental || (Boolean(startDate) && rentDays != null && rentDays >= 1 && rentDays <= 30));

  // 表单合法后防抖试算
  useEffect(() => {
    if (!open || !valid || !meetingTime || !meetingPlaceId) {
      setQuoteStale(false);
      if (!valid) setQuote(null);
      return;
    }
    const t = setTimeout(() => {
      setQuoting(true);
      setQuoteStale(false);
      quoteOrder({
        itemId: item.id,
        orderType,
        startDate: rental ? startDate!.format('YYYY-MM-DD') : undefined,
        rentDays: rental ? rentDays ?? undefined : undefined,
        meetingPlaceId,
        meetingTime: meetingTime.toISOString(),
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
  }, [open, orderType, startDate, rentDays, meetingPlaceId, meetingTime, valid, item.id]);

  const createMut = useMutation({
    mutationFn: () =>
      createOrder({
        itemId: item.id,
        orderType,
        startDate: rental ? startDate!.format('YYYY-MM-DD') : undefined,
        rentDays: rental ? rentDays ?? undefined : undefined,
        meetingPlaceId: meetingPlaceId!,
        meetingTime: meetingTime!.toISOString(),
        expectedTotals: {
          dueAtHandoverCents: quote!.dueAtHandoverCents,
          dueAtReturnCents: quote!.dueAtReturnCents,
          depositCents: quote!.depositCents,
        },
        idempotencyKey: idempotencyRef.current,
        sourceDemandId,
      }),
    onSuccess: (res) => {
      message.success(res.created ? '订单已创建，等待物主响应' : '订单已提交，请勿重复下单');
      qc.invalidateQueries({ queryKey: ['items'] });
      qc.invalidateQueries({ queryKey: ['my-items'] });
      onClose();
      navigate(`/orders/${res.id}`);
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'QUOTE_CHANGED') {
        setQuoteStale(true);
        setQuote(null);
        // 触发重新试算（quoteStale 变化后由表单依赖重新计算）
        setMeetingTime((t) => (t ? t.clone() : t));
      } else if (code === 'DUPLICATE_CLIENT_KEY') {
        message.warning('订单已提交，请勿重复下单');
        onClose();
        navigate('/orders');
      } else if (code === 'ITEM_OCCUPIED' || code === 'ITEM_NOT_AVAILABLE') {
        message.error('商品当前不可交易');
        qc.invalidateQueries({ queryKey: ['items'] });
        onClose();
      } else if (code === 'PENDING_ORDER_LIMIT') {
        message.warning('待响应订单已达 3 单上限，请先处理');
      } else if (code === 'VERIFICATION_REQUIRED') {
        message.warning('完成校园认证后即可下单');
      } else {
        message.error(err instanceof Error ? err.message : '下单失败，请重试');
      }
    },
  });

  return (
    <Drawer
      title="确认下单"
      open={open}
      onClose={onClose}
      width="100%"
      destroyOnClose
      footer={
        <Button
          type="primary"
          block
          size="large"
          disabled={!quote || createMut.isPending}
          loading={createMut.isPending}
          onClick={() => createMut.mutate()}
        >
          确认以上金额并下单
        </Button>
      }
    >
      <Space direction="vertical" size={12} style={{ width: '100%' }}>
        {/* 商品信息 */}
        <div style={{ display: 'flex', gap: 12 }}>
          {item.images[0] ? <FileImage fileId={item.images[0]} width={64} height={64} /> : null}
          <div style={{ minWidth: 0 }}>
            <Typography.Text strong ellipsis style={{ display: 'block', maxWidth: '100%' }}>
              {item.title}
            </Typography.Text>
            <Space size={8} wrap>
              <StatusTag value={item.conditionGrade} meta={CONDITION_GRADE_META} />
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                物主：{item.owner.nickname}
              </Typography.Text>
            </Space>
          </div>
        </div>

        {/* 表单 */}
        <div style={{ background: '#fff', borderRadius: 12, padding: 16 }}>
          {both && (
            <Radio.Group
              value={orderType}
              onChange={(e) => setOrderType(e.target.value)}
              style={{ marginBottom: 12 }}
            >
              <Radio.Button value="SALE">出售</Radio.Button>
              <Radio.Button value="RENTAL">租赁</Radio.Button>
            </Radio.Group>
          )}
          <Space direction="vertical" size={10} style={{ width: '100%' }}>
            {rental && (
              <>
                <DatePicker
                  value={startDate}
                  onChange={setStartDate}
                  disabledDate={(d) => d.isBefore(dayjs().startOf('day'))}
                  placeholder="开始日期（≥ 今天）"
                  allowClear={false}
                  style={{ width: '100%' }}
                />
                <Space size={8} wrap>
                  <span style={{ fontSize: 13, color: '#6b7280' }}>租期（天）</span>
                  <InputNumber
                    min={1}
                    max={30}
                    value={rentDays}
                    onChange={setRentDays}
                    style={{ width: 100 }}
                  />
                  {item.minRentDays != null || item.maxRentDays != null ? (
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      商品允许 {item.minRentDays ?? 1}–{item.maxRentDays ?? 30} 天
                    </Typography.Text>
                  ) : null}
                </Space>
              </>
            )}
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
          </Space>
        </div>

        {/* 试算结果 */}
        {quoteStale && (
          <Alert type="warning" showIcon message="商品条件已变化，请重新确认金额" />
        )}
        {quoting && !quote && (
          <div style={{ textAlign: 'center', padding: 24 }}>
            <Spin tip="试算中" />
          </div>
        )}
        {quote && (
          <div style={{ background: '#fff', borderRadius: 12, padding: 16 }}>
            <Divider style={{ margin: '8px 0' }} />
            <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
              <AmountRow
                label={rental ? `日租 ${formatCentsYuan(quote.unitPriceCents)} × ${quote.rentDays ?? '—'} 天` : '售价'}
                value={formatCentsYuan(rental ? quote.baseRentCents : quote.unitPriceCents)}
              />
              {rental && (
                <AmountRow
                  label="押金"
                  value={quote.depositCents > 0 ? formatCentsYuan(quote.depositCents) : '无押金'}
                />
              )}
              {quote.fees.map((f, i) => (
                <AmountRow
                  key={i}
                  label={`${FUND_TYPE_META[f.type]?.label ?? f.type}${f.note ? `（${f.note}）` : ''}`}
                  value={formatCentsYuan(f.amountCents)}
                />
              ))}
              <Divider style={{ margin: '6px 0' }} />
              <AmountRow label="面交时应付" value={formatCentsYuan(quote.dueAtHandoverCents)} strong />
              {rental && (
                <AmountRow label="归还时应付" value={formatCentsYuan(quote.dueAtReturnCents)} strong />
              )}
              {rental && quote.returnDueDate && (
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  应归还日期：{quote.returnDueDate}
                </Typography.Text>
              )}
            </div>
          </div>
        )}

        {/* 下单须知 */}
        {quote?.notice && (
          <div
            style={{ background: '#f0f6ff', borderRadius: 10, padding: '8px 12px', cursor: 'pointer' }}
            onClick={() => setNoticeOpen(true)}
          >
            <Space size={8}>
              <Typography.Text style={{ fontSize: 13 }}>{quote.notice.title}</Typography.Text>
              <Typography.Link style={{ fontSize: 13 }}>查看全文</Typography.Link>
            </Space>
          </div>
        )}
      </Space>

      <Modal title={quote?.notice?.title} open={noticeOpen} onCancel={() => setNoticeOpen(false)} footer={null}>
        <div style={{ whiteSpace: 'pre-wrap', marginBottom: 12 }}>{quote?.notice?.content}</div>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          发布时间：{formatDateTime(quote?.notice?.publishedAt)}
        </Typography.Text>
      </Modal>
    </Drawer>
  );
}
