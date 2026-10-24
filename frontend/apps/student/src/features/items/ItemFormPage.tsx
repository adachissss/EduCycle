import { ReactNode, useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  App,
  Button,
  Card,
  Col,
  Form,
  Input,
  InputNumber,
  Row,
  Select,
  Space,
  Switch,
  Tooltip,
  Typography,
} from 'antd';
import { EyeOutlined, RobotOutlined, SaveOutlined, SendOutlined } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import type { Category, ItemCreateRequest, ItemSummary } from '@educycle/api';
import { createItem, errorCode, getItem, listCategories, updateItem } from '@educycle/api';
import {
  ItemCard,
  LoadingBlock,
  PageHeader,
  centsToYuan,
  yuanToCents,
} from '@educycle/shared';
import { useSession } from '../../store/session';
import { useIsMobile } from '../../layout/AppShell';
import { ItemImagePicker } from './ItemImagePicker';
import { PublishAssistCard } from './PublishAssistCard';
import { DualPricingDrawer } from './DualPricingDrawer';

/**
 * 发布/编辑商品（04 §3.3）：四段式表单（基本信息含品类/商品图片/租售设置/预览提交），
 * 新建时顶部附拍照 AI 生成卡。动态属性按品类 schema 渲染在品类下方；
 * 价格元录入、提交转分；提交分支：保存草稿（DRAFT）/ 提交审核（PENDING）。
 */
export function ItemFormPage() {
  const { id } = useParams<{ id: string }>();
  const isEdit = !!id;
  const navigate = useNavigate();
  const { message } = App.useApp();
  const queryClient = useQueryClient();
  const user = useSession((s) => s.user);
  const isMobile = useIsMobile();
  const [form] = Form.useForm();
  const [pricingOpen, setPricingOpen] = useState(false);

  const itemQ = useQuery({
    queryKey: ['items', 'detail', id],
    queryFn: () => getItem(id!),
    enabled: isEdit,
  });
  const categoriesQ = useQuery({ queryKey: ['categories'], queryFn: listCategories });

  const categoryId = Form.useWatch('categoryId', form);
  const forSale = Form.useWatch('forSale', form) ?? false;
  const forRent = Form.useWatch('forRent', form) ?? false;
  const salePriceYuan = Form.useWatch('salePriceYuan', form);
  const dailyRentYuan = Form.useWatch('dailyRentYuan', form);
  const previewTitle = Form.useWatch('title', form);
  const condWatch = Form.useWatch('conditionGrade', form);
  const imageWatch = Form.useWatch('imageFileIds', form);
  const category = categoriesQ.data?.find((c) => c.id === categoryId);

  // 编辑回显
  useEffect(() => {
    const it = itemQ.data;
    if (!it) return;
    form.setFieldsValue({
      categoryId: it.categoryId,
      title: it.title,
      description: it.description,
      conditionGrade: it.conditionGrade,
      flaws: it.flaws,
      accessories: it.accessories,
      imageFileIds: it.images,
      attrs: it.attrs,
      forSale: it.forSale,
      salePriceYuan: centsToYuan(it.salePriceCents),
      forRent: it.forRent,
      dailyRentYuan: centsToYuan(it.dailyRentCents),
      depositYuan: centsToYuan(it.depositCents),
      minRentDays: it.minRentDays,
      maxRentDays: it.maxRentDays,
      serviceFeeYuan: centsToYuan(it.serviceFeeCents),
      serviceFeeNote: it.serviceFeeNote,
    });
  }, [itemQ.data, form]);

  const submitMut = useMutation({
    mutationFn: async (submit: boolean) => {
      // 表单校验失败不视为网络错误（字段错误已在表内提示）
      const v = await form.validateFields().catch((e) => {
        // 定位到第一个未填项（validateFields 不触发 Form 的自动滚动）
        const first = (e as { errorFields?: { name: (string | number)[] }[] })?.errorFields?.[0];
        if (first?.name?.length) form.scrollToField(first.name, { block: 'center' });
        throw new Error('FORM_VALIDATION');
      });
      // 只保留当前品类 schema 内的属性键（切换品类后清理残留）
      const schemaKeys = new Set(category?.attributeSchema.map((a) => a.key) ?? []);
      const attrs: Record<string, string> = {};
      for (const [k, val] of Object.entries(v.attrs ?? {})) {
        if (val == null) continue; // 未填写的字段不发（否则 String(undefined) 会把字面量 "undefined" 提交给后端）
        const s = String(val).trim();
        if (schemaKeys.has(k) && s !== '') attrs[k] = s;
      }
      const base = {
        categoryId: v.categoryId,
        title: String(v.title).trim(),
        description: v.description?.trim() ?? '',
        flaws: v.flaws?.trim() ?? '',
        accessories: v.accessories ?? [],
        imageFileIds: v.imageFileIds ?? [],
        attrs,
        // 品类未开放的租售方式强制关闭（开关禁用时可能残留旧值）
        forSale: v.forSale && (category ? category.saleEnabled : true),
        salePriceCents: v.forSale && (category ? category.saleEnabled : true)
          ? yuanToCents(v.salePriceYuan)
          : undefined,
        forRent: v.forRent && (category ? category.rentalEnabled : true),
        dailyRentCents: v.forRent && (category ? category.rentalEnabled : true)
          ? yuanToCents(v.dailyRentYuan)
          : undefined,
        depositCents:
          v.forRent && (category ? category.rentalEnabled : true)
            ? yuanToCents(v.depositYuan ?? 0)
            : undefined,
        minRentDays:
          v.forRent && (category ? category.rentalEnabled : true) ? v.minRentDays ?? undefined : undefined,
        maxRentDays:
          v.forRent && (category ? category.rentalEnabled : true) ? v.maxRentDays ?? undefined : undefined,
        serviceFeeCents:
          v.forRent && (category ? category.rentalEnabled : true)
            ? yuanToCents(v.serviceFeeYuan ?? 0)
            : undefined,
        serviceFeeNote:
          v.forRent && (category ? category.rentalEnabled : true)
            ? v.serviceFeeNote?.trim()
            : undefined,
      };
      // 编辑不可改 conditionGrade（EditRequest 无此字段）
      if (isEdit) return updateItem(id!, base);
      return createItem({ ...base, conditionGrade: v.conditionGrade, submit });
    },
    onSuccess: (res, submit) => {
      void queryClient.invalidateQueries({ queryKey: ['items'] });
      message.success(res.reviewStatus === 'PENDING' ? '已提交审核' : '已保存草稿');
      navigate('/my/items', { state: { tab: res.reviewStatus === 'PENDING' ? 'pending' : 'draft' } });
    },
    onError: (err) => {
      if (err instanceof Error && err.message === 'FORM_VALIDATION') {
        // 字段错误已内联标红并自动滚动到首个错误项；补一句原因说明
        message.warning('表单还有未填写的必填项，请检查标红处');
        return;
      }
      const code = errorCode(err);
      if (code === 'VERIFICATION_REQUIRED') {
        message.warning('完成校园认证后即可发布商品');
        navigate('/verification');
      } else if (code === 'SANCTION_BLOCKED') {
        message.warning('当前处于发布限制期，无法发布/提交');
        navigate('/sanctions');
      } else if (code === 'CONFLICT') {
        message.warning('商品状态已变化，请刷新后重试');
        if (isEdit) void itemQ.refetch();
      } else {
        message.error(err instanceof Error ? err.message : '保存失败，请重试');
      }
    },
  });

  if (isEdit && itemQ.isLoading) return <LoadingBlock tip="商品加载中" />;
  if (isEdit && itemQ.isError) {
    return (
      <div style={{ maxWidth: 840, margin: '0 auto' }}>
        <Alert type="error" showIcon message="商品加载失败" description="请返回我的商品重试" />
        <div style={{ marginTop: 12 }}>
          <Button onClick={() => navigate('/my/items')}>返回我的商品</Button>
        </div>
      </div>
    );
  }

  const locked = isEdit && !!itemQ.data && ['OCCUPIED', 'RENTING_OUT', 'SOLD'].includes(itemQ.data.availability);

  const preview: ItemSummary | null = user
    ? {
        id: 'preview',
        title: previewTitle || '（未填写标题）',
        images: imageWatch ?? [],
        categoryId: categoryId ?? '',
        categoryName: category?.name ?? '',
        conditionGrade: condWatch ?? '',
        forSale,
        salePriceCents: forSale ? yuanToCents(salePriceYuan ?? 0) : null,
        forRent,
        dailyRentCents: forRent ? yuanToCents(dailyRentYuan ?? 0) : null,
        availability: 'AVAILABLE',
        owner: { id: user.id, nickname: user.nickname, avatarFileId: user.avatarFileId ?? '', rating: null },
      }
    : null;

  return (
    <div style={{ maxWidth: 840, margin: '0 auto' }}>
      {/* 移动端顶部栏已显示页标题，正文大标题仅在桌面保留 */}
      {!isMobile && <PageHeader title={isEdit ? '编辑商品' : '发布商品'} />}

      {!isEdit && (
        <PublishAssistCard form={form} categories={categoriesQ.data} />
      )}

      {isEdit && (
        <Alert
          type={locked ? 'warning' : 'info'}
          showIcon
          style={{ marginBottom: 16 }}
          message={
            locked
              ? '当前状态不可编辑（已预约/租出中/已售出）'
              : '修改标题、描述、图片、品类、瑕疵、属性或配件将重新进入审核；仅改价格类设置不触发。'
          }
        />
      )}

      <Form form={form} layout="vertical" disabled={locked} requiredMark="optional" scrollToFirstError>
        {/* ① 基本信息（含品类；动态属性显示在品类下方） */}
        <Card size="small" title="基本信息" style={{ marginBottom: 16 }} styles={{ body: { padding: 16 } }}>
          <Form.Item
            name="title"
            label="标题"
            rules={[
              { required: true, message: '请输入标题' },
              { max: 80, message: '标题不超过 80 字' },
            ]}
          >
            <Input maxLength={80} showCount placeholder="例：九成新山地自行车，适合通勤" />
          </Form.Item>
          <Form.Item name="description" label="描述">
            <Input.TextArea rows={4} maxLength={2000} showCount placeholder="物品情况、入手渠道、使用感受…" />
          </Form.Item>
          <Row gutter={16}>
            <Col xs={24} sm={12}>
              <Form.Item
                name="categoryId"
                label="品类"
                rules={[{ required: true, message: '请选择品类' }]}
              >
                <Select
                  placeholder="选择品类"
                  options={categoriesQ.data?.map((c) => ({
                    label: c.name,
                    value: c.id,
                    disabled: !c.saleEnabled && !c.rentalEnabled,
                  }))}
                  notFoundContent={categoriesQ.isLoading ? '加载中…' : '暂无品类'}
                />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12}>
              <Form.Item
                name="conditionGrade"
                label={
                  isEdit ? (
                    <Space>
                      成色
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        不可修改
                      </Typography.Text>
                    </Space>
                  ) : (
                    '成色'
                  )
                }
                rules={[{ required: true, message: '请选择成色' }]}
              >
                <Select
                  disabled={isEdit}
                  placeholder="选择成色"
                  options={[
                    { label: '几乎全新', value: 'LIKE_NEW' },
                    { label: '九成新', value: 'VERY_GOOD' },
                    { label: '七成新', value: 'GOOD' },
                    { label: '五成新及以下', value: 'FAIR' },
                  ]}
                />
              </Form.Item>
            </Col>
          </Row>
          {category && <CategoryAttrs category={category} form={form} />}
          <Row gutter={16}>
            <Col xs={24} sm={12}>
              <Form.Item
                name="accessories"
                label="配件"
                rules={[{ type: 'array', max: 20, message: '最多 20 个配件' }]}
              >
                <Select
                  mode="tags"
                  placeholder="回车添加，如：充电器、说明书"
                  tokenSeparators={[',', '，']}
                  maxTagCount="responsive"
                />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12}>
              <Form.Item name="flaws" label="瑕疵说明">
                <Input.TextArea rows={2} maxLength={500} showCount placeholder="如实描述影响，降低纠纷" />
              </Form.Item>
            </Col>
          </Row>
        </Card>

        {/* ③ 商品图片（展示用；与上方 AI 识别图区分） */}
        <Card size="small" title="商品图片" style={{ marginBottom: 16 }} styles={{ body: { padding: 16 } }}>
          <Form.Item name="imageFileIds" valuePropName="value" initialValue={[]}>
            <ItemImagePicker />
          </Form.Item>
        </Card>

        {/* ④ 租售设置 */}
        <Card
          size="small"
          title="租售设置"
          style={{ marginBottom: 16 }}
          styles={{ body: { padding: 16 } }}
          extra={
            !locked && categoryId && (forSale || forRent) ? (
              <Button size="small" icon={<RobotOutlined />} onClick={() => setPricingOpen(true)}>
                AI 价格建议
              </Button>
            ) : undefined
          }
        >
          <SaleRentSection form={form} category={category} forSale={forSale} forRent={forRent} />
        </Card>

        {/* ⑤ 预览（移动端紧凑尺寸，成色未选时中性占位） */}
        <Card size="small" title="预览" style={{ marginBottom: 16 }} styles={{ body: { padding: 16 } }}>
          {preview ? (
            <div style={{ maxWidth: isMobile ? undefined : 320 }}>
              <ItemCard item={preview} compact={isMobile} />
            </div>
          ) : (
            <Typography.Text type="secondary">登录信息加载中…</Typography.Text>
          )}
        </Card>

        {!locked && (
          <div>
            <div style={{ display: 'flex', justifyContent: 'flex-end', marginBottom: 6 }}>
              <Button
                type="link"
                size="small"
                icon={<EyeOutlined />}
                style={{ padding: 0 }}
                onClick={() => form.validateFields().catch(() => undefined)}
              >
                校验表单
              </Button>
            </div>
            <div style={{ display: 'flex', gap: 12 }}>
              <Button icon={<SaveOutlined />} loading={submitMut.isPending} onClick={() => submitMut.mutate(false)}>
                保存草稿
              </Button>
              <Button
                type="primary"
                icon={<SendOutlined />}
                loading={submitMut.isPending}
                onClick={() => submitMut.mutate(true)}
                style={isMobile ? { flex: 1 } : undefined}
              >
                提交审核
              </Button>
            </div>
          </div>
        )}
        {locked && (
          <Button onClick={() => navigate(`/items/${id}`)}>返回商品详情</Button>
        )}
      </Form>

      <DualPricingDrawer
        open={pricingOpen}
        onClose={() => setPricingOpen(false)}
        isEdit={isEdit}
        itemId={id}
        categoryId={categoryId}
        forSale={forSale && (category ? category.saleEnabled : true)}
        forRent={forRent && (category ? category.rentalEnabled : true)}
        form={form}
      />
    </div>
  );
}

/** 动态属性：按品类 attributeSchema 渲染 text/select，required 校验。 */
function CategoryAttrs({ category, form }: { category: Category; form: ReturnType<typeof Form.useForm>[0] }) {
  const schema = category.attributeSchema ?? [];
  if (schema.length === 0) {
    return <Typography.Text type="secondary">该品类无自定义属性。</Typography.Text>;
  }
  return (
    <Row gutter={16}>
      {schema.map((attr) => (
        <Col xs={24} sm={12} key={attr.key}>
          <Form.Item
            name={['attrs', attr.key]}
            label={attr.label}
            rules={attr.required ? [{ required: true, message: `请填写${attr.label}` }] : undefined}
          >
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

/**
 * 租售设置：名称左 / 开关右，开启后下方显示对应价格字段。
 * 「至少一项」规则挂在出售字段上（出租变更触发复校验），只产生一条错误提示；
 * 组级普通说明常驻，替代原先重复的「可选」与底部警告。
 */
function SaleRentSection({
  form,
  category,
  forSale,
  forRent,
}: {
  form: ReturnType<typeof Form.useForm>[0];
  category?: Category;
  forSale: boolean;
  forRent: boolean;
}) {
  const serviceFeeYuan = Form.useWatch('serviceFeeYuan', form);
  const saleEnabled = category ? category.saleEnabled : true;
  const rentEnabled = category ? category.rentalEnabled : true;
  const atLeastOne = forSale || forRent;
  // 「至少一项」错误文案自绘在标题行下方（固定位置）；
  // 若用 Form.Item 内联 help，错误文本会撑宽标题行右侧的开关容器，导致开关随错误出现/消失左右漂移
  const [touched, setTouched] = useState(false);

  // 名称左、开关右同一行（开关容器宽度恒定，位置不随子内容变化）
  const optionHeader = (name: string, enabled: boolean, switchItem: ReactNode) => (
    <div style={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: 8 }}>
      <div style={{ paddingTop: 4 }}>
        <Typography.Text strong style={{ fontSize: 14 }}>
          {name}
        </Typography.Text>
        {!enabled && (
          <Tooltip title={`该品类未开放${name}`}>
            <Typography.Text type="secondary" style={{ fontSize: 12, marginLeft: 6 }}>
              品类未开放
            </Typography.Text>
          </Tooltip>
        )}
      </div>
      {switchItem}
    </div>
  );

  return (
    <div>
      <Typography.Text type="secondary" style={{ fontSize: 12, display: 'block', marginBottom: 12 }}>
        出售、出租至少开启一项，可同时开启。
      </Typography.Text>
      <Row gutter={[16, 16]} align="top">
        <Col xs={24} sm={12}>
          {optionHeader(
            '出售',
            saleEnabled,
            <Form.Item
              noStyle
              name="forSale"
              valuePropName="checked"
              initialValue={false}
              dependencies={['forRent']}
              rules={[
                {
                  validator: () =>
                    atLeastOne ? Promise.resolve() : Promise.reject(new Error('至少开启出售或出租其中一项')),
                },
              ]}
            >
              <Switch disabled={!saleEnabled} onChange={() => setTouched(true)} />
            </Form.Item>,
          )}
          {touched && !atLeastOne && (
            <Typography.Text type="danger" style={{ fontSize: 12, display: 'block', marginTop: 4 }}>
              至少开启出售或出租其中一项
            </Typography.Text>
          )}
          {forSale && saleEnabled && (
            <div style={{ marginTop: 12 }}>
              <Form.Item
                name="salePriceYuan"
                label="售价（元）"
                rules={[{ required: true, message: '请输入售价' }]}
              >
                <InputNumber min={0.01} step={1} precision={2} style={{ width: '100%' }} placeholder="0.00" />
              </Form.Item>
            </div>
          )}
        </Col>
        <Col xs={24} sm={12}>
          {optionHeader(
            '出租',
            rentEnabled,
            <Form.Item name="forRent" valuePropName="checked" initialValue={false} style={{ marginBottom: 0 }}>
              <Switch disabled={!rentEnabled} onChange={() => setTouched(true)} />
            </Form.Item>,
          )}
          {forRent && rentEnabled && (
            <div style={{ marginTop: 12 }}>
              <Form.Item
                name="dailyRentYuan"
                label="日租（元）"
                rules={[{ required: true, message: '请输入日租' }]}
              >
                <InputNumber min={0.01} step={1} precision={2} style={{ width: '100%' }} placeholder="0.00" />
              </Form.Item>
              <Row gutter={16}>
                <Col xs={24} md={8}>
                  <Form.Item name="depositYuan" label="押金（元）">
                    <InputNumber min={0} step={10} style={{ width: '100%' }} />
                  </Form.Item>
                </Col>
                <Col xs={24} md={8}>
                  <Form.Item name="minRentDays" label="最短租期（天）">
                    <InputNumber min={1} style={{ width: '100%' }} />
                  </Form.Item>
                </Col>
                <Col xs={24} md={8}>
                  <Form.Item
                    name="maxRentDays"
                    label="最长租期（天）"
                    dependencies={['minRentDays']}
                    rules={[
                      ({ getFieldValue }) => ({
                        validator: (_, v) => {
                          const minV = getFieldValue('minRentDays');
                          if (v != null && minV != null && v < minV) return Promise.reject(new Error('不能短于最短租期'));
                          return Promise.resolve();
                        },
                      }),
                    ]}
                  >
                    <InputNumber min={1} style={{ width: '100%' }} />
                  </Form.Item>
                </Col>
              </Row>
              <Form.Item
                name="serviceFeeYuan"
                label="一次性服务费（元）"
                rules={[{ required: false }]}
              >
                <InputNumber min={0} step={1} precision={2} style={{ width: '100%' }} />
              </Form.Item>
              {(serviceFeeYuan ?? 0) > 0 && (
                <Form.Item
                  name="serviceFeeNote"
                  label="服务费说明"
                  rules={[{ required: true, message: '填写了服务费请说明用途' }]}
                >
                  <Input maxLength={128} showCount placeholder="例：含清洁与消毒" />
                </Form.Item>
              )}
            </div>
          )}
        </Col>
      </Row>
    </div>
  );
}
