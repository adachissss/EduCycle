import { Form, Input, InputNumber, Row, Col, Select, DatePicker, Card, Typography } from 'antd';
import dayjs from 'dayjs';
import { useQuery } from '@tanstack/react-query';
import type { Category, Demand, DemandCreateRequest, MeetingPlace } from '@educycle/api';
import { listCategories, listMeetingPlaces } from '@educycle/api';
import { PlaceInput, centsToYuan, placeInputPayload, placeInputValue, yuanToCents } from '@educycle/shared';
import type { FormInstance } from 'antd';

const MAX_RENT_DAYS = 30;

/** 表单值（startDate/returnDate 为 dayjs，金额为元）。 */
export interface DemandFormValues {
  title: string;
  purpose?: string;
  categoryId: string;
  startDate: dayjs.Dayjs;
  returnDate: dayjs.Dayjs;
  maxDailyRentYuan: number;
  depositBudgetYuan?: number | null;
  requiredAttrs?: Record<string, string>;
  /** 面交点偏好输入文本：与平台面交点同名视为选中，否则按自定义地点提交。 */
  meetingPlace?: string;
}

/** 平台面交点 → 地点输入候选。 */
const placeOptions = (places?: MeetingPlace[]) =>
  (places ?? []).filter((p) => p.active).map((p) => ({ id: p.id, name: p.name, area: p.area }));

/** 表单值 → 接口请求（清理 schema 外属性键，元转分）。 */
export function toDemandRequest(
  v: DemandFormValues,
  category: Category | undefined,
  submit: boolean,
  places?: MeetingPlace[],
): DemandCreateRequest {
  const schemaKeys = new Set((category?.attributeSchema ?? []).map((a) => a.key));
  const requiredAttrs: Record<string, string> = {};
  for (const [k, val] of Object.entries(v.requiredAttrs ?? {})) {
    if (val == null) continue; // 未填写的字段不发（避免字面量 "undefined" 提交给后端）
    const s = String(val).trim();
    if (schemaKeys.has(k) && s !== '') requiredAttrs[k] = s;
  }
  return {
    title: String(v.title).trim(),
    purpose: v.purpose?.trim() || undefined,
    categoryId: v.categoryId,
    startDate: v.startDate.format('YYYY-MM-DD'),
    returnDate: v.returnDate.format('YYYY-MM-DD'),
    maxDailyRentCents: yuanToCents(v.maxDailyRentYuan),
    depositBudgetCents: v.depositBudgetYuan != null ? yuanToCents(v.depositBudgetYuan) : undefined,
    requiredAttrs: Object.keys(requiredAttrs).length > 0 ? requiredAttrs : undefined,
    ...placeInputPayload(v.meetingPlace ?? '', placeOptions(places)),
    submit,
  };
}

/** 详情 → 表单回显（平台面交点按 id 回填；自定义地点回显文本）。 */
export function demandToFormValues(d: Demand, places?: MeetingPlace[]): DemandFormValues {
  return {
    title: d.title,
    purpose: d.purpose || undefined,
    categoryId: d.categoryId,
    startDate: dayjs(d.startDate),
    returnDate: dayjs(d.returnDate),
    maxDailyRentYuan: centsToYuan(d.maxDailyRentCents) ?? 0,
    depositBudgetYuan: centsToYuan(d.depositBudgetCents),
    requiredAttrs: { ...d.requiredAttrs },
    meetingPlace: placeInputValue({ id: d.meetingPlaceId, display: d.meetingPlaceName }, placeOptions(places)),
  };
}

/** 品类 → 属性 key/label 映射（卡片摘要、详情展示用；缺省回退 key）。 */
export function attrLabelMap(categories: Category[] | undefined, categoryId: string): Map<string, string> {
  const map = new Map<string, string>();
  const c = categories?.find((x) => x.id === categoryId);
  for (const a of c?.attributeSchema ?? []) map.set(a.key, a.label);
  return map;
}

/**
 * 求租表单（09 §3.2）：基本信息 / 品类与必要规格 / 租期与预算 / 面交点偏好。
 * 发布页与详情页编辑共用；品类切换后必要规格区块按新 schema 重渲染。
 */
export function DemandFormFields({ form }: { form: FormInstance }) {
  const categoriesQ = useQuery({ queryKey: ['categories'], queryFn: listCategories });
  const placesQ = useQuery({ queryKey: ['meeting-places'], queryFn: listMeetingPlaces });
  const categoryId = Form.useWatch('categoryId', form);
  const category = categoriesQ.data?.find((c) => c.id === categoryId);
  const startDateVal = (Form.useWatch('startDate', form) ?? undefined) as dayjs.Dayjs | undefined;

  return (
    <Form form={form} layout="vertical" requiredMark="optional" scrollToFirstError>
      <Card size="small" title="基本信息" style={{ marginBottom: 16 }}>
        <Form.Item
          name="title"
          label="标题"
          rules={[
            { required: true, message: '请输入标题' },
            { max: 80, message: '标题不超过 80 字' },
          ]}
        >
          <Input maxLength={80} showCount placeholder="例：秋招面试租 2 天西装，九成新" />
        </Form.Item>
        <Form.Item name="purpose" label="用途说明">
          <Input.TextArea rows={3} maxLength={500} showCount placeholder="如：秋招面试 2 天，需要正装一套" />
        </Form.Item>
      </Card>

      <Card size="small" title="品类与必要规格" style={{ marginBottom: 16 }}>
        <Form.Item
          name="categoryId"
          label="品类"
          rules={[{ required: true, message: '请选择品类' }]}
        >
          <Select
            placeholder="选择品类（需开启出租）"
            options={categoriesQ.data?.map((c) => ({
              label: c.name,
              value: c.id,
              disabled: !c.rentalEnabled,
            }))}
            notFoundContent={categoriesQ.isLoading ? '加载中…' : '暂无品类'}
          />
        </Form.Item>
        {category ? (
          <DemandAttrs category={category} form={form} />
        ) : (
          <Typography.Text type="secondary">
            选择品类后填写必要规格；未填项不参与匹配要求。
          </Typography.Text>
        )}
      </Card>

      <Card size="small" title="租期与预算" style={{ marginBottom: 16 }}>
        <Row gutter={16}>
          <Col xs={24} sm={12}>
            <Form.Item
              name="startDate"
              label="开始日期"
              rules={[
                { required: true, message: '请选择开始日期' },
                ({ getFieldValue }) => ({
                  validator: (_, v) => {
                    if (!v) return Promise.resolve();
                    if (v.isBefore(dayjs().startOf('day'))) return Promise.reject(new Error('开始日期不能早于今天'));
                    return Promise.resolve();
                  },
                }),
              ]}
            >
              <DatePicker
                style={{ width: '100%' }}
                disabledDate={(d) => d.isBefore(dayjs().startOf('day'))}
              />
            </Form.Item>
          </Col>
          <Col xs={24} sm={12}>
            <Form.Item
              name="returnDate"
              label="归还日期"
              dependencies={['startDate']}
              rules={[
                { required: true, message: '请选择归还日期' },
                ({ getFieldValue }) => ({
                  validator: (_, v) => {
                    if (!v) return Promise.resolve();
                    const start = getFieldValue('startDate') as dayjs.Dayjs | undefined;
                    // isSameOrBefore 是 dayjs 插件（未加载），用核心方法 isAfter 等价判定
                    if (start && !v.isAfter(start)) return Promise.reject(new Error('归还日期须晚于开始日期'));
                    if (start && v.diff(start, 'day') > MAX_RENT_DAYS) {
                      return Promise.reject(new Error(`租期不能超过 ${MAX_RENT_DAYS} 天`));
                    }
                    return Promise.resolve();
                  },
                }),
              ]}
            >
              <DatePicker
                style={{ width: '100%' }}
                disabledDate={(d) => {
                  if (!startDateVal) return false;
                  return d.isBefore(startDateVal) || d.isAfter(startDateVal.add(MAX_RENT_DAYS, 'day'));
                }}
              />
            </Form.Item>
          </Col>
        </Row>
        <Row gutter={16}>
          <Col xs={24} sm={12}>
            <Form.Item
              name="maxDailyRentYuan"
              label="最高日租（元）"
              rules={[{ required: true, message: '请输入最高日租' }]}
            >
              <InputNumber min={0.01} step={1} precision={2} style={{ width: '100%' }} placeholder="0.00" />
            </Form.Item>
          </Col>
          <Col xs={24} sm={12}>
            <Form.Item name="depositBudgetYuan" label="押金预算（元）">
              <InputNumber min={0} step={10} precision={2} style={{ width: '100%' }} placeholder="选填，超预算仅提示不拦截" />
            </Form.Item>
          </Col>
        </Row>
      </Card>

      <Card size="small" title="面交点偏好">
        <Form.Item
          name="meetingPlace"
          label="偏好面交点"
          extra="可直接输入自定义地点，或从平台面交点中选择"
        >
          <PlaceInput
            placeholder="选填：不一致仅提示，不拦截"
            options={placeOptions(placesQ.data)}
            loading={placesQ.isLoading}
          />
        </Form.Item>
      </Card>
    </Form>
  );
}

/** 必要规格：按品类 attributeSchema 动态渲染（text→Input，select→Select），均选填。 */
function DemandAttrs({ category, form }: { category: Category; form: FormInstance }) {
  const schema = category.attributeSchema ?? [];
  if (schema.length === 0) {
    return <Typography.Text type="secondary">该品类无自定义属性。</Typography.Text>;
  }
  return (
    <Row gutter={16}>
      {schema.map((attr) => (
        <Col xs={24} sm={12} key={attr.key}>
          <Form.Item name={['requiredAttrs', attr.key]} label={`${attr.label}（选填）`}>
            {attr.type === 'select' ? (
              <Select
                allowClear
                placeholder={`选择${attr.label}`}
                options={(attr.options ?? []).map((o) => ({ label: o, value: o }))}
              />
            ) : (
              <Input placeholder={`输入${attr.label}`} />
            )}
          </Form.Item>
        </Col>
      ))}
    </Row>
  );
}
