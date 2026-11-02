import { useEffect, useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  App,
  Button,
  DatePicker,
  Divider,
  Drawer,
  Input,
  InputNumber,
  Segmented,
  Select,
  Space,
  Typography,
} from 'antd';
import dayjs from 'dayjs';
import { useNavigate } from 'react-router-dom';
import { formatCentsYuan, newId, PlaceInput, placeInputPayload, placeInputValue } from '@educycle/shared';
import {
  editTradeAgreement,
  errorCode,
  getItem,
  listMeetingPlaces,
  listMyItems,
  sendTradeAgreement,
} from '@educycle/api';
import type { ItemDetail, MyItem, TradeAgreementSummary } from '@educycle/api';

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

const toCents = (yuan: number | null): number | null =>
  yuan == null ? null : Math.round(yuan * 100);
const toYuan = (cents: number | string | null | undefined): number | null =>
  cents == null || cents === '' ? null : Math.round((Number(cents) / 100) * 100) / 100;

/**
 * 交易约定抽屉（05 §3.5）：
 * - ITEM 商品会话：买卖任一方发起，商品取会话商品；
 * - DEMAND 求租沟通会话：联系人物主发起，必须在抽屉内选择自己的在租商品，且仅支持租赁。
 * 修改清空双方确认、修订号 +1；金额以元填写（提交转分），线下处理；提交携带幂等键。
 */
export function TradeAgreementDrawer({
  open,
  onClose,
  conversationId,
  conversationKind = 'ITEM',
  item,
  editing,
  sourceDemandId,
  onChanged,
}: {
  open: boolean;
  onClose: () => void;
  conversationId: string;
  /** ITEM：商品会话；DEMAND：求租沟通会话（需选商品）。 */
  conversationKind?: 'ITEM' | 'DEMAND';
  /** ITEM 会话关联商品；DEMAND 新约定时为空。 */
  item?: { id: string; title: string } | null;
  /** 非空 = 修改当前修订（预填其 terms）。 */
  editing: TradeAgreementSummary | null;
  /** 来源求租（固化到会话；提交时仍带上）。 */
  sourceDemandId?: string;
  /** 提交成功后回调（页面刷新约定/订单/商品/通知）。 */
  onChanged: () => void;
}) {
  const { message } = App.useApp();
  const qc = useQueryClient();
  const navigate = useNavigate();
  const isDemand = conversationKind === 'DEMAND';
  const [selectedItemId, setSelectedItemId] = useState<string | undefined>(item?.id);
  const initializedItemRef = useRef<string | null>(null);

  const myItemsQ = useQuery({
    queryKey: ['my-items', 'all', 100],
    queryFn: () => listMyItems('all', 0, 100),
    enabled: open && isDemand && !editing,
  });
  const eligibleItems: MyItem[] = useMemo(
    () =>
      (myItemsQ.data?.items ?? []).filter(
        (i) => i.forRent && i.reviewStatus === 'APPROVED' && i.availability === 'AVAILABLE',
      ),
    [myItemsQ.data],
  );

  const itemQ = useQuery({
    queryKey: ['items', 'detail', selectedItemId],
    queryFn: () => getItem(selectedItemId!),
    enabled: open && !!selectedItemId,
  });
  const detail: ItemDetail | undefined = itemQ.data;

  // 类型：修改时固定；否则按商品可售/可租决定（租售商品可选）
  const [orderType, setOrderType] = useState<'SALE' | 'RENTAL'>(isDemand ? 'RENTAL' : 'SALE');
  const [finalYuan, setFinalYuan] = useState<number | null>(null);
  const [startDate, setStartDate] = useState<dayjs.Dayjs | null>(null);
  const [rentDays, setRentDays] = useState<number | null>(null);
  const [rentYuan, setRentYuan] = useState<number | null>(null);
  const [depositYuan, setDepositYuan] = useState<number | null>(0);
  // 面交点输入（文本）：与平台面交点名称一致视为选中，否则按自定义地点提交
  const [meetingPlace, setMeetingPlace] = useState('');
  const [meetingTime, setMeetingTime] = useState<dayjs.Dayjs | null>(null);
  const [returnPlace, setReturnPlace] = useState('');
  const [returnTime, setReturnTime] = useState<dayjs.Dayjs | null>(null);
  const [note, setNote] = useState('');

  const idempotencyRef = useRef('');

  // 打开/切换编辑目标：重置幂等键与商品选择；编辑时商品固定
  useEffect(() => {
    if (!open) return;
    idempotencyRef.current = newId();
    initializedItemRef.current = null;
    if (editing) {
      setSelectedItemId(editing.itemId ?? item?.id);
      const t = editing.terms;
      setOrderType(editing.orderType);
      setFinalYuan(toYuan(t.finalPriceCents));
      setStartDate(t.startDate ? dayjs(t.startDate) : null);
      setRentDays(t.rentDays);
      setRentYuan(toYuan(t.baseRentCents));
      setDepositYuan(toYuan(t.depositCents) ?? 0);
      setMeetingPlace(placeInputValue({ id: t.meetingPlaceId, display: t.meetingPlace }, placeOptions()));
      setMeetingTime(t.meetingTime ? dayjs(t.meetingTime) : null);
      setReturnPlace(placeInputValue({ id: t.returnMeetingPlaceId, display: t.returnMeetingPlace }, placeOptions()));
      setReturnTime(t.returnMeetingTime ? dayjs(t.returnMeetingTime) : null);
      setNote(t.agreementNote ?? '');
    } else {
      setSelectedItemId(item?.id);
      if (isDemand) setOrderType('RENTAL');
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, editing?.id, item?.id, isDemand]);

  // 选定商品后按商品默认值初始化（每个商品只初始化一次，避免覆盖用户已填内容）
  useEffect(() => {
    if (!open || editing || !detail) return;
    if (initializedItemRef.current === detail.id) return;
    initializedItemRef.current = detail.id;
    const type: 'SALE' | 'RENTAL' = isDemand ? 'RENTAL' : detail.forSale ? 'SALE' : 'RENTAL';
    setOrderType(type);
    setFinalYuan(toYuan(detail.salePriceCents));
    setStartDate(null);
    setRentDays(detail.minRentDays ?? null);
    setRentYuan(
      type === 'RENTAL' ? toYuan((detail.dailyRentCents ?? 0) * (detail.minRentDays ?? 1)) : null,
    );
    setDepositYuan(toYuan(detail.depositCents) ?? 0);
    setMeetingPlace('');
    setMeetingTime(null);
    setReturnPlace('');
    setReturnTime(null);
    setNote('');
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, editing, detail, isDemand]);

  const placesQ = useQuery({
    queryKey: ['meeting-places'],
    queryFn: listMeetingPlaces,
    enabled: open,
    staleTime: 10 * 60_000,
  });
  /** 平台面交点候选（下拉建议，可自由输入覆盖）。 */
  const placeOptions = () =>
    (placesQ.data ?? []).filter((p) => p.active).map((p) => ({ id: p.id, name: p.name, area: p.area }));

  const sale = orderType === 'SALE';
  const minDays = detail?.minRentDays ?? 1;
  const maxDays = detail?.maxRentDays ?? 30;

  // 归还时间缺省 = 面交时刻 + 租期天数（编辑时用户未显式修改）
  useEffect(() => {
    if (sale || !meetingTime || rentDays == null) return;
    setReturnTime((prev) => prev ?? meetingTime.add(rentDays, 'day'));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [meetingTime, rentDays, sale]);

  const finalCents = toCents(finalYuan);
  const rentCents = toCents(rentYuan);
  const depositCents = toCents(depositYuan);
  const valid =
    (!isDemand || !!selectedItemId) &&
    meetingPlace.trim().length > 0 &&
    Boolean(meetingTime) &&
    (sale
      ? finalCents != null && finalCents > 0
      : Boolean(startDate) && rentDays != null && rentDays >= minDays && rentDays <= maxDays &&
        rentCents != null && rentCents > 0 && depositCents != null);

  const dueAtHandover = sale
    ? (finalCents ?? 0)
    : ((rentCents ?? 0) + (depositCents ?? 0));
  const returnDueDate = useMemo(
    () => (!sale && startDate && rentDays != null ? startDate.add(rentDays, 'day').format('YYYY-MM-DD') : null),
    [sale, startDate, rentDays],
  );

  const invalidateTrade = () => {
    qc.invalidateQueries({ queryKey: ['conversations'] });
    qc.invalidateQueries({ queryKey: ['orders'] });
    qc.invalidateQueries({ queryKey: ['my-items'] });
    qc.invalidateQueries({ queryKey: ['items'] });
    qc.invalidateQueries({ queryKey: ['notifications'] });
  };

  const submitMut = useMutation({
    mutationFn: async () => {
      // 面交点：选中平台面交点传 id，自定义文本传 text（后端二选一，id 优先）
      const base = {
        ...placeInputPayload(meetingPlace, placeOptions()),
        meetingTime: meetingTime!.toISOString(),
        agreementNote: note.trim() || undefined,
      };
      const returnPlaceFields = (() => {
        const p = placeInputPayload(returnPlace, placeOptions());
        return {
          ...(p.meetingPlaceId ? { returnMeetingPlaceId: p.meetingPlaceId } : {}),
          ...(p.meetingPlaceText ? { returnMeetingPlaceText: p.meetingPlaceText } : {}),
        };
      })();
      if (editing) {
        return editTradeAgreement(conversationId, editing.id, {
          revision: editing.agreementRevision,
          ...(sale
            ? { finalPriceCents: finalCents! }
            : {
                baseRentCents: rentCents!,
                depositCents: depositCents!,
                rentDays: rentDays!,
                startDate: startDate!.format('YYYY-MM-DD'),
                ...returnPlaceFields,
                ...(returnTime ? { returnMeetingTime: returnTime.toISOString() } : {}),
              }),
          ...base,
        });
      }
      return sendTradeAgreement(conversationId, {
        orderType: isDemand ? 'RENTAL' : orderType,
        ...(isDemand && selectedItemId ? { itemId: selectedItemId } : {}),
        ...(sale
          ? { finalPriceCents: finalCents! }
          : {
              baseRentCents: rentCents!,
              depositCents: depositCents!,
              rentDays: rentDays!,
              startDate: startDate!.format('YYYY-MM-DD'),
              ...returnPlaceFields,
              ...(returnTime ? { returnMeetingTime: returnTime.toISOString() } : {}),
            }),
        ...base,
        ...(sourceDemandId ? { sourceDemandId } : {}),
        idempotencyKey: idempotencyRef.current,
      });
    },
    onSuccess: () => {
      message.success(editing ? '约定已修改，双方需重新确认' : '约定已发送，等待双方确认');
      invalidateTrade();
      onChanged();
      onClose();
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'QUOTE_CHANGED') {
        message.warning('约定已被修改，请刷新后按最新内容操作');
        invalidateTrade();
      } else if (code === 'AGREEMENT_EXISTS') {
        message.warning('该会话已存在待确认约定，请撤回后重新发起');
        invalidateTrade();
        onChanged();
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

  const title = editing
    ? `修改${editing.orderType === 'SALE' ? '出售' : '租赁'}约定（第 ${editing.agreementRevision} 版）`
    : isDemand
      ? '发起求租租赁约定'
      : '发送交易约定';

  return (
    <Drawer
      title={title}
      open={open}
      onClose={onClose}
      width="100%"
      destroyOnClose
      footer={
        <Button
          type="primary"
          block
          size="large"
          disabled={!valid || submitMut.isPending}
          loading={submitMut.isPending}
          onClick={() => submitMut.mutate()}
        >
          {editing ? '确认修改（修订号 +1，清空双方确认）' : '发送约定'}
        </Button>
      }
    >
      <Space direction="vertical" size={12} style={{ width: '100%' }}>
        {/* 商品选择 / 商品信息 */}
        {isDemand && !editing ? (
          <div>
            <Typography.Text strong>约定商品</Typography.Text>
            <Select
              style={{ width: '100%', marginTop: 6 }}
              placeholder="选择一件你在租的商品"
              value={selectedItemId}
              onChange={setSelectedItemId}
              loading={myItemsQ.isLoading}
              options={eligibleItems.map((i) => ({
                value: i.id,
                label: `${i.title} · ${formatCentsYuan(i.dailyRentCents ?? 0)}/天`,
              }))}
              notFoundContent={myItemsQ.isLoading ? '加载中…' : '暂无可出租商品'}
            />
            {!myItemsQ.isLoading && eligibleItems.length === 0 && (
              <Alert
                type="warning"
                showIcon
                style={{ marginTop: 8 }}
                message="你还没有可出租商品"
                description="需审核通过、启用出租且当前可租；也可以先关闭抽屉继续聊天。"
                action={
                  <Button size="small" onClick={() => navigate('/my/items')}>
                    去我的商品
                  </Button>
                }
              />
            )}
          </div>
        ) : (
          <div>
            {(!isDemand || editing) && (
              <Typography.Text strong ellipsis style={{ display: 'block' }}>
                {detail?.title ?? editing?.itemTitle ?? item?.title ?? '商品'}
              </Typography.Text>
            )}
            {itemQ.isLoading ? (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                商品加载中…
              </Typography.Text>
            ) : detail ? (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                {detail.forSale && `出售 ${formatCentsYuan(detail.salePriceCents ?? 0)}`}
                {detail.forSale && detail.forRent && ' · '}
                {detail.forRent &&
                  `日租 ${formatCentsYuan(detail.dailyRentCents ?? 0)} · 押金 ${formatCentsYuan(detail.depositCents)}`}
              </Typography.Text>
            ) : null}
          </div>
        )}

        {isDemand && detail && (
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            求租沟通仅支持租赁；双方确认同一修订后锁定商品。
          </Typography.Text>
        )}

        <Alert
          type="info"
          showIcon
          message="金额与押金在面交时线下处理，平台不经手；双方确认同一修订后商品锁定。"
        />

        {/* 类型（仅 ITEM 会话可选；求租沟通固定租赁） */}
        {!editing && !isDemand && detail?.forSale && detail?.forRent && (
          <Segmented
            block
            value={orderType}
            onChange={(v) => setOrderType(v as 'SALE' | 'RENTAL')}
            options={[
              { label: '出售', value: 'SALE' },
              { label: '出租', value: 'RENTAL' },
            ]}
          />
        )}

        {/* 表单 */}
        <div style={{ background: '#fff', borderRadius: 12, padding: 16 }}>
          <Space direction="vertical" size={12} style={{ width: '100%' }}>
            {sale ? (
              <Space size={8} wrap>
                <span style={{ fontSize: 13, color: '#6b7280' }}>最终价（元）</span>
                <InputNumber
                  min={0.01}
                  step={1}
                  precision={2}
                  value={finalYuan}
                  onChange={setFinalYuan}
                  style={{ width: 140 }}
                />
                {detail?.salePriceCents != null && (
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    商品标价 {formatCentsYuan(detail.salePriceCents)}
                  </Typography.Text>
                )}
              </Space>
            ) : (
              <>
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
                  <span style={{ fontSize: 13, color: '#6b7280' }}>总租金（元）</span>
                  <InputNumber min={0.01} step={1} precision={2} value={rentYuan} onChange={setRentYuan} style={{ width: 140 }} />
                </Space>
                <Space size={8} wrap>
                  <span style={{ fontSize: 13, color: '#6b7280' }}>押金（元，0=无押金）</span>
                  <InputNumber min={0} step={1} precision={2} value={depositYuan} onChange={setDepositYuan} style={{ width: 140 }} />
                </Space>
              </>
            )}

            <div>
              <PlaceInput
                value={meetingPlace}
                onChange={setMeetingPlace}
                options={placeOptions()}
                loading={placesQ.isLoading}
                placeholder="输入或选择面交点"
              />
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                可直接输入自定义地点，或从平台面交点中选择
              </Typography.Text>
            </div>
            <DatePicker
              showTime
              value={meetingTime}
              onChange={setMeetingTime}
              disabledDate={(d) => d.isBefore(dayjs().startOf('day'))}
              placeholder="面交时间"
              allowClear={false}
              style={{ width: '100%' }}
            />

            {!sale && (
              <>
                <PlaceInput
                  value={returnPlace}
                  onChange={setReturnPlace}
                  options={placeOptions()}
                  loading={placesQ.isLoading}
                  placeholder="归还地点（留空=同面交点）"
                />
                <DatePicker
                  showTime
                  value={returnTime}
                  onChange={setReturnTime}
                  placeholder="归还时间（缺省=面交时刻+租期）"
                  allowClear
                  style={{ width: '100%' }}
                />
              </>
            )}

            <Input.TextArea
              rows={2}
              maxLength={200}
              showCount
              placeholder="补充约定说明（选填），如物品使用要求、面交注意事项"
              value={note}
              onChange={(e) => setNote(e.target.value)}
            />
          </Space>
        </div>

        {/* 金额汇总（本地计算，与后端同一口径：SALE=最终价；RENTAL=总租金+押金） */}
        {valid && (
          <div style={{ background: '#fff', borderRadius: 12, padding: 16 }}>
            <Divider style={{ margin: '8px 0' }} />
            <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
              {sale ? (
                <AmountRow label="最终价" value={formatCentsYuan(finalCents!)} />
              ) : (
                <>
                  <AmountRow label={`总租金（${rentDays} 天）`} value={formatCentsYuan(rentCents!)} />
                  <AmountRow label="押金" value={depositCents! > 0 ? formatCentsYuan(depositCents!) : '无押金'} />
                </>
              )}
              <Divider style={{ margin: '6px 0' }} />
              <AmountRow
                label={sale ? '面交时支付' : '面交时支付（租金+押金）'}
                value={formatCentsYuan(dueAtHandover)}
                strong
              />
              {!sale && returnDueDate && (
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  应归还日期：{returnDueDate}
                </Typography.Text>
              )}
            </div>
            <Typography.Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 8 }}>
              {editing
                ? '修改后修订号 +1，双方需重新确认最新版本。'
                : '发送后等待双方确认同一修订；锁定后进入交接流程。'}
            </Typography.Text>
          </div>
        )}
      </Space>
    </Drawer>
  );
}
