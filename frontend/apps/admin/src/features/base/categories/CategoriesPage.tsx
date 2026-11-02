import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  App,
  Button,
  Card,
  Drawer,
  Input,
  InputNumber,
  Select,
  Space,
  Switch,
  Table,
  Tag,
  Tooltip,
  Typography,
} from 'antd';
import { DeleteOutlined, PlusOutlined, StepBackwardOutlined, StepForwardOutlined } from '@ant-design/icons';
import type { AdminCategory, CategoryAttribute, ReferencePrice } from '@educycle/api';
import { createAdminCategory, listAdminCategories, updateAdminCategory } from '@educycle/api';
import {
  LoadingBlock,
  PageHeader,
  formatCentsYuan,
  useErrorHandler,
} from '@educycle/shared';

/** schema 行编辑器的本地结构（options 用字符串逗号分隔录入）。 */
interface SchemaRow {
  key: string;
  label: string;
  type: 'text' | 'select';
  optionsText: string;
  required: boolean;
}

interface TemplateRow {
  id: number;
  text: string;
}

function toRow(a: CategoryAttribute): SchemaRow {
  return {
    key: a.key,
    label: a.label,
    type: a.type,
    optionsText: (a.options ?? []).join('，'),
    required: !!a.required,
  };
}

class LocalValidationError extends Error {}

/**
 * 品类配置（04 §3.7，ADMIN）：表格 + 编辑 Drawer（租售开关、参考价、
 * 属性 schema 行编辑器、交接模板行编辑器、保存前预览）。
 * 修改只影响后续行为（订单/交接/求租用快照）。
 */
export function CategoriesPage() {
  const queryClient = useQueryClient();
  const { message } = App.useApp();
  const handleApiError = useErrorHandler({});
  const [editing, setEditing] = useState<AdminCategory | null>(null);
  const [creating, setCreating] = useState(false);
  const [saving, setSaving] = useState(false);
  const [code, setCode] = useState('');
  const [name, setName] = useState('');

  // —— 抽屉表单状态（非 antd Form：含自定义行编辑器） ——
  const [saleEnabled, setSaleEnabled] = useState(true);
  const [rentalEnabled, setRentalEnabled] = useState(true);
  const [sort, setSort] = useState(0);
  const [saleMin, setSaleMin] = useState<number | undefined>(undefined);
  const [saleMax, setSaleMax] = useState<number | undefined>(undefined);
  const [rentMin, setRentMin] = useState<number | undefined>(undefined);
  const [rentMax, setRentMax] = useState<number | undefined>(undefined);
  const [rows, setRows] = useState<SchemaRow[]>([]);
  const [template, setTemplate] = useState<TemplateRow[]>([]);
  const [nextTemplateId, setNextTemplateId] = useState(1);

  const categoriesQ = useQuery({ queryKey: ['admin', 'categories'], queryFn: listAdminCategories });

  useEffect(() => {
    if (!editing) return;
    setSaleEnabled(editing.saleEnabled);
    setRentalEnabled(editing.rentalEnabled);
    setSort(editing.sort);
    const rp = editing.referencePrice;
    setSaleMin(rp?.saleRange ? Math.round(rp.saleRange[0]) / 100 : undefined);
    setSaleMax(rp?.saleRange ? Math.round(rp.saleRange[1]) / 100 : undefined);
    setRentMin(rp?.dailyRentRange ? Math.round(rp.dailyRentRange[0]) / 100 : undefined);
    setRentMax(rp?.dailyRentRange ? Math.round(rp.dailyRentRange[1]) / 100 : undefined);
    setRows((editing.attributeSchema ?? []).map(toRow));
    setTemplate((editing.handoverTemplate ?? []).map((text, i) => ({ id: i + 1, text })));
    setNextTemplateId((editing.handoverTemplate?.length ?? 0) + 1);
  }, [editing]);

  const openCreate = () => {
    setEditing(null);
    setCreating(true);
    setCode('');
    setName('');
    setSaleEnabled(true);
    setRentalEnabled(true);
    setSort(0);
    setSaleMin(undefined);
    setSaleMax(undefined);
    setRentMin(undefined);
    setRentMax(undefined);
    setRows([]);
    setTemplate([]);
    setNextTemplateId(1);
  };

  const buildPayload = () => {
    // schema 组装 + 校验
      const seen = new Set<string>();
      const schema: CategoryAttribute[] = [];
      for (const r of rows) {
        const key = r.key.trim();
        const label = r.label.trim();
        if (!key || !label) throw new LocalValidationError('属性行的 key 与文案不能为空');
        if (!/^[a-zA-Z][a-zA-Z0-9_]*$/.test(key)) throw new LocalValidationError(`属性 key「${key}」需为英文标识（字母开头）`);
        if (seen.has(key)) throw new LocalValidationError(`属性 key「${key}」重复`);
        seen.add(key);
        const attr: CategoryAttribute = { key, label, type: r.type };
        if (r.type === 'select') {
          const options = r.optionsText
            .split(/[,，]/)
            .map((s) => s.trim())
            .filter(Boolean);
          if (options.length < 2) throw new LocalValidationError(`「${label}」为选择类型，至少 2 个选项`);
          attr.options = options;
        }
        if (r.required) attr.required = true;
        schema.push(attr);
      }
      // 参考价（元 → 分）；全空传 {} 清空
      const referencePrice: ReferencePrice = {};
      if (saleMin != null && saleMax != null) referencePrice.saleRange = [Math.round(saleMin * 100), Math.round(saleMax * 100)];
      if (rentMin != null && rentMax != null) referencePrice.dailyRentRange = [Math.round(rentMin * 100), Math.round(rentMax * 100)];
      if (saleMin != null && saleMax == null) throw new LocalValidationError('参考售价区间需填写上下限');
      if (rentMin != null && rentMax == null) throw new LocalValidationError('参考日租区间需填写上下限');
      if ((saleMin != null || saleMax != null) && saleMin == null) throw new LocalValidationError('参考售价区间需填写上下限');
      if ((rentMin != null || rentMax != null) && rentMin == null) throw new LocalValidationError('参考日租区间需填写上下限');

    return {
      saleEnabled,
      rentalEnabled,
      sort,
      referencePrice,
      attributeSchema: schema,
      handoverTemplate: template.map((t) => t.text.trim()).filter(Boolean),
    };
  };

  const saveMut = useMutation({
    mutationFn: () => {
      const payload = buildPayload();
      if (creating) {
        const c = code.trim().toUpperCase();
        if (!/^[A-Z][A-Z0-9_]{1,31}$/.test(c)) {
          throw new LocalValidationError('code 需为大写英文/数字/下划线，字母开头，2–32 位');
        }
        const n = name.trim();
        if (!n) throw new LocalValidationError('品类名称必填');
        return createAdminCategory({ ...payload, code: c, name: n });
      }
      if (!editing) throw new Error('no category');
      return updateAdminCategory(editing.id, payload);
    },
    onSuccess: () => {
      message.success(creating ? '品类已新增，学生端发布表单将出现该品类' : '已保存，仅影响后续发布与求租');
      setEditing(null);
      setCreating(false);
      void queryClient.invalidateQueries({ queryKey: ['admin', 'categories'] });
    },
    onError: (err) => {
      if (err instanceof LocalValidationError) {
        message.warning(err.message);
      } else {
        handleApiError(err);
      }
    },
  });

  const moveRow = (i: number, dir: -1 | 1) => {
    const j = i + dir;
    if (j < 0 || j >= rows.length) return;
    const next = [...rows];
    [next[i], next[j]] = [next[j], next[i]];
    setRows(next);
  };
  const moveTpl = (i: number, dir: -1 | 1) => {
    const j = i + dir;
    if (j < 0 || j >= template.length) return;
    const next = [...template];
    [next[i], next[j]] = [next[j], next[i]];
    setTemplate(next);
  };

  const columns = [
    { title: '名称', dataIndex: 'name', width: 140 },
    {
      title: 'code',
      dataIndex: 'code',
      width: 140,
      render: (v: string) => <Typography.Text type="secondary">{v}</Typography.Text>,
    },
    { title: '排序', dataIndex: 'sort', width: 72 },
    {
      title: '出售',
      dataIndex: 'saleEnabled',
      width: 80,
      render: (v: boolean) => (v ? <Tag color="success">开放</Tag> : <Tag>关闭</Tag>),
    },
    {
      title: '出租',
      dataIndex: 'rentalEnabled',
      width: 80,
      render: (v: boolean) => (v ? <Tag color="success">开放</Tag> : <Tag>关闭</Tag>),
    },
    {
      title: '参考售价（元）',
      key: 'refSale',
      width: 140,
      render: (_: unknown, c: AdminCategory) =>
        c.referencePrice?.saleRange ? `${formatCentsYuan(c.referencePrice.saleRange[0])} ~ ${formatCentsYuan(c.referencePrice.saleRange[1])}` : '—',
    },
    {
      title: '参考日租（元）',
      key: 'refRent',
      width: 140,
      render: (_: unknown, c: AdminCategory) =>
        c.referencePrice?.dailyRentRange ? `${formatCentsYuan(c.referencePrice.dailyRentRange[0])} ~ ${formatCentsYuan(c.referencePrice.dailyRentRange[1])}` : '—',
    },
    {
      title: '操作',
      key: 'ops',
      width: 90,
      render: (_: unknown, c: AdminCategory) => (
        <Button size="small" onClick={() => setEditing(c)}>
          编辑
        </Button>
      ),
    },
  ];

  return (
    <div>
      <PageHeader
        title="品类配置"
        extra={
          <Button type="primary" icon={<PlusOutlined />} onClick={openCreate}>
            新增品类
          </Button>
        }
      />
      <Alert
        type="info"
        showIcon
        style={{ marginBottom: 12 }}
        message="品类修改只影响后续行为；已生成订单、交接单与求租使用快照，不受影响。"
      />
      <Card size="small">
        {categoriesQ.isLoading ? (
          <LoadingBlock />
        ) : (
          <Table
            rowKey="id"
            size="small"
            columns={columns}
            dataSource={categoriesQ.data ?? []}
            pagination={false}
            scroll={{ x: 900 }}
          />
        )}
      </Card>

      <Drawer
        title={creating ? '新增品类' : editing ? `编辑品类：${editing.name}` : '品类配置'}
        open={creating || !!editing}
        width={720}
        onClose={() => {
          setCreating(false);
          setEditing(null);
        }}
        footer={
          <Space>
            <Button
              type="primary"
              loading={saving || saveMut.isPending}
              onClick={() => {
                setSaving(true);
                saveMut.mutate(undefined, {
                  onSettled: () => setSaving(false),
                });
              }}
            >
              保存
            </Button>
            <Button
              onClick={() => {
                setCreating(false);
                setEditing(null);
              }}
            >
              取消
            </Button>
          </Space>
        }
      >
        <Space direction="vertical" size={16} style={{ width: '100%' }}>
          {creating ? (
            <Space size={16} wrap>
              <div>
                <Typography.Text strong>品类名称</Typography.Text>
                <Input
                  style={{ width: 220, display: 'block', marginTop: 4 }}
                  placeholder="如：运动器材"
                  maxLength={64}
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                />
              </div>
              <div>
                <Typography.Text strong>code</Typography.Text>
                <Input
                  style={{ width: 180, display: 'block', marginTop: 4 }}
                  placeholder="如：SPORTS"
                  maxLength={32}
                  value={code}
                  onChange={(e) => setCode(e.target.value.toUpperCase())}
                />
              </div>
            </Space>
          ) : (
            <Typography.Text type="secondary">品类名称与 code 不可修改。</Typography.Text>
          )}
          <Space size={24} wrap>
            <label style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              开放出售
              <Switch checked={saleEnabled} onChange={setSaleEnabled} />
            </label>
            <label style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              开放出租
              <Switch checked={rentalEnabled} onChange={setRentalEnabled} />
            </label>
            <label style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              排序
              <InputNumber min={0} value={sort} onChange={(v) => setSort(v ?? 0)} style={{ width: 80 }} />
            </label>
          </Space>

          <div>
            <Typography.Text strong>参考价（元，可留空）</Typography.Text>
            <Space wrap style={{ marginTop: 8 }} size={12}>
              <Space size={4}>
                <span>参考售价</span>
                <InputNumber min={0} placeholder="下限" value={saleMin} onChange={(v) => setSaleMin(v ?? undefined)} style={{ width: 100 }} />
                <span>~</span>
                <InputNumber min={0} placeholder="上限" value={saleMax} onChange={(v) => setSaleMax(v ?? undefined)} style={{ width: 100 }} />
              </Space>
              <Space size={4}>
                <span>参考日租</span>
                <InputNumber min={0} placeholder="下限" value={rentMin} onChange={(v) => setRentMin(v ?? undefined)} style={{ width: 100 }} />
                <span>~</span>
                <InputNumber min={0} placeholder="上限" value={rentMax} onChange={(v) => setRentMax(v ?? undefined)} style={{ width: 100 }} />
              </Space>
            </Space>
          </div>

          {/* 属性 schema 行编辑器 */}
          <div>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
              <Typography.Text strong>属性定义</Typography.Text>
              <Button
                size="small"
                icon={<PlusOutlined />}
                onClick={() => setRows([...rows, { key: '', label: '', type: 'text', optionsText: '', required: false }])}
              >
                添加属性
              </Button>
            </div>
            {rows.length === 0 && (
              <Typography.Text type="secondary">无自定义属性。</Typography.Text>
            )}
            <Space direction="vertical" size={8} style={{ width: '100%' }}>
              {rows.map((r, i) => (
                <div
                  key={i}
                  style={{ display: 'flex', gap: 8, alignItems: 'center', border: '1px solid #f0f0f0', borderRadius: 6, padding: 8 }}
                >
                  <Input
                    placeholder="key（英文）"
                    value={r.key}
                    style={{ width: 130 }}
                    onChange={(e) => setRows(rows.map((x, xi) => (xi === i ? { ...x, key: e.target.value } : x)))}
                  />
                  <Input
                    placeholder="文案"
                    value={r.label}
                    style={{ width: 110 }}
                    onChange={(e) => setRows(rows.map((x, xi) => (xi === i ? { ...x, label: e.target.value } : x)))}
                  />
                  <Select
                    value={r.type}
                    style={{ width: 90 }}
                    onChange={(v) => setRows(rows.map((x, xi) => (xi === i ? { ...x, type: v } : x)))}
                    options={[
                      { label: '文本', value: 'text' },
                      { label: '选择', value: 'select' },
                    ]}
                  />
                  {r.type === 'select' && (
                    <Input
                      placeholder="选项，逗号分隔"
                      value={r.optionsText}
                      style={{ flex: 1 }}
                      onChange={(e) => setRows(rows.map((x, xi) => (xi === i ? { ...x, optionsText: e.target.value } : x)))}
                    />
                  )}
                  <label style={{ display: 'flex', alignItems: 'center', gap: 4, whiteSpace: 'nowrap' }}>
                    必填
                    <Switch
                      size="small"
                      checked={r.required}
                      onChange={(v) => setRows(rows.map((x, xi) => (xi === i ? { ...x, required: v } : x)))}
                    />
                  </label>
                  <Space size={0}>
                    <Tooltip title="上移">
                      <Button type="text" size="small" icon={<StepBackwardOutlined />} disabled={i === 0} onClick={() => moveRow(i, -1)} />
                    </Tooltip>
                    <Tooltip title="下移">
                      <Button type="text" size="small" icon={<StepForwardOutlined />} disabled={i === rows.length - 1} onClick={() => moveRow(i, 1)} />
                    </Tooltip>
                    <Tooltip title="删除">
                      <Button type="text" size="small" danger icon={<DeleteOutlined />} onClick={() => setRows(rows.filter((_, xi) => xi !== i))} />
                    </Tooltip>
                  </Space>
                </div>
              ))}
            </Space>
          </div>

          {/* 交接模板 */}
          <div>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
              <Typography.Text strong>交接检查模板</Typography.Text>
              <Button
                size="small"
                icon={<PlusOutlined />}
                onClick={() => {
                  const id = nextTemplateId;
                  setNextTemplateId(id + 1);
                  setTemplate([...template, { id, text: '' }]);
                }}
              >
                添加检查项
              </Button>
            </div>
            {template.length === 0 && (
              <Typography.Text type="secondary">无检查项。</Typography.Text>
            )}
            <Space direction="vertical" size={6} style={{ width: '100%' }}>
              {template.map((t, i) => (
                <div key={t.id} style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
                  <Input
                    placeholder="检查项文案"
                    value={t.text}
                    onChange={(e) => setTemplate(template.map((x) => (x.id === t.id ? { ...x, text: e.target.value } : x)))}
                  />
                  <Space size={0}>
                    <Tooltip title="上移">
                      <Button type="text" size="small" icon={<StepBackwardOutlined />} disabled={i === 0} onClick={() => moveTpl(i, -1)} />
                    </Tooltip>
                    <Tooltip title="下移">
                      <Button type="text" size="small" icon={<StepForwardOutlined />} disabled={i === template.length - 1} onClick={() => moveTpl(i, 1)} />
                    </Tooltip>
                    <Tooltip title="删除">
                      <Button type="text" size="small" danger icon={<DeleteOutlined />} onClick={() => setTemplate(template.filter((x) => x.id !== t.id))} />
                    </Tooltip>
                  </Space>
                </div>
              ))}
            </Space>
          </div>

          {/* 保存前预览 */}
          {rows.length > 0 && (
            <div>
              <Typography.Text strong style={{ display: 'block', marginBottom: 8 }}>
                发布表单属性区预览
              </Typography.Text>
              <div style={{ border: '1px dashed #d9d9d9', borderRadius: 6, padding: 12, display: 'flex', flexDirection: 'column', gap: 8 }}>
                {rows.map((r, i) => (
                  <div key={i} style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
                    <Typography.Text style={{ width: 120, flexShrink: 0 }}>
                      {r.label || '（未填文案）'}
                      {r.required ? ' *' : ''}
                    </Typography.Text>
                    {r.type === 'select' ? (
                      <Select
                        placeholder="预览"
                        style={{ flex: 1 }}
                        options={r.optionsText.split(/[,，]/).map((s) => s.trim()).filter(Boolean).map((o) => ({ label: o, value: o }))}
                      />
                    ) : (
                      <Input placeholder="预览" />
                    )}
                  </div>
                ))}
              </div>
            </div>
          )}
        </Space>
      </Drawer>
    </div>
  );
}
