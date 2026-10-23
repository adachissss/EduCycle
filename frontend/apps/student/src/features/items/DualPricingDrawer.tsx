import { useState } from 'react';
import { Alert, Button, Drawer, Space, Tag, Typography } from 'antd';
import type { FormInstance } from 'antd';
import { AiTaskPanel, formatCentsYuan } from '@educycle/shared';

interface DualPricingOutput {
  saleRange?: [number, number];
  dailyRentRange?: [number, number];
  basis?: string;
  sampleCount?: number;
  caveats?: string[];
}

/**
 * AI 价格建议（DUAL_PRICING，12 §3.3）：
 * 新建页传 categoryId/attrs/conditionGrade/title，编辑页传 itemId（须物主）。
 * 结果区间按分传输、元展示；「一键填入」取区间中位（四舍五入到元）写入表单，
 * 填入后按钮置灰，用户可手动改价。
 */
export function DualPricingDrawer({
  open,
  onClose,
  isEdit,
  itemId,
  categoryId,
  forSale,
  forRent,
  form,
}: {
  open: boolean;
  onClose: () => void;
  isEdit: boolean;
  itemId?: string;
  categoryId?: string;
  forSale: boolean;
  forRent: boolean;
  form: FormInstance;
}) {
  const [filled, setFilled] = useState(false);

  // 每次打开重建 input（表单当前值）；Drawer destroyOnClose 使任务不跨打开恢复
  const attrsRaw = form.getFieldValue('attrs') as Record<string, string> | undefined;
  const attrs: Record<string, string> = {};
  if (attrsRaw) {
    for (const [k, v] of Object.entries(attrsRaw)) {
      const s = String(v).trim();
      if (s !== '') attrs[k] = s;
    }
  }
  const title = String(form.getFieldValue('title') ?? '').trim();
  const conditionGrade = form.getFieldValue('conditionGrade') as string | undefined;

  const input: Record<string, unknown> = isEdit && itemId
    ? { itemId: Number(itemId) }
    : {
        categoryId: Number(categoryId),
        ...(Object.keys(attrs).length > 0 ? { attrs } : {}),
        ...(conditionGrade ? { conditionGrade } : {}),
        ...(title ? { title } : {}),
      };

  const apply = (out: DualPricingOutput) => {
    const patch: Record<string, unknown> = {};
    if (forSale && out.saleRange) {
      patch.salePriceYuan = Math.round((out.saleRange[0] + out.saleRange[1]) / 2) / 100;
    }
    if (forRent && out.dailyRentRange) {
      patch.dailyRentYuan = Math.round((out.dailyRentRange[0] + out.dailyRentRange[1]) / 2) / 100;
    }
    if (Object.keys(patch).length > 0) {
      form.setFieldsValue(patch);
      setFilled(true);
    }
  };

  return (
    <Drawer title="AI 价格建议" open={open} onClose={onClose} width={480} destroyOnClose>
      <Alert
        type="info"
        showIcon
        style={{ marginBottom: 12 }}
        message="AI 为参考建议，最终价格由你决定；展示的是站内同品类参考，不是实时市场价。"
      />
      <AiTaskPanel
        flowType="DUAL_PRICING"
        input={input}
        buttonLabel="获取价格建议"
        outputNote="参考建议，价格由你决定"
        fallbackText="AI 价格建议不可用，请手工填写价格"
        renderOutput={(output) => {
          const out = output as unknown as DualPricingOutput;
          return (
            <Space direction="vertical" size={10} style={{ width: '100%' }}>
              <Space size={16} wrap>
                {out.saleRange && (
                  <div>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      出售价参考
                    </Typography.Text>
                    <div style={{ fontSize: 15, fontWeight: 600 }}>
                      {formatCentsYuan(out.saleRange[0])} – {formatCentsYuan(out.saleRange[1])}
                    </div>
                  </div>
                )}
                {out.dailyRentRange && (
                  <div>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      日租参考
                    </Typography.Text>
                    <div style={{ fontSize: 15, fontWeight: 600 }}>
                      {formatCentsYuan(out.dailyRentRange[0])} – {formatCentsYuan(out.dailyRentRange[1])}
                      /天
                    </div>
                  </div>
                )}
              </Space>
              {out.basis && (
                <div>
                  <Typography.Text strong style={{ fontSize: 12 }}>
                    依据
                  </Typography.Text>
                  <Typography.Text style={{ fontSize: 12, display: 'block', marginTop: 2 }}>
                    {out.basis}
                  </Typography.Text>
                </div>
              )}
              <div>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  站内样本 {out.sampleCount ?? 0} 条
                </Typography.Text>
                {(out.sampleCount ?? 0) < 5 && (
                  <Tag color="warning" style={{ marginLeft: 8 }}>
                    站内样本有限，建议仅作参考
                  </Tag>
                )}
              </div>
              {out.caveats && out.caveats.length > 0 && (
                <div>
                  <Typography.Text strong style={{ fontSize: 12 }}>
                    注意事项
                  </Typography.Text>
                  <ul style={{ margin: '4px 0 0', paddingLeft: 18, fontSize: 12, color: '#5b6b7f' }}>
                    {out.caveats.map((c) => (
                      <li key={c}>{c}</li>
                    ))}
                  </ul>
                </div>
              )}
              <Button
                type="primary"
                disabled={filled}
                onClick={() => apply(out)}
              >
                {filled ? '已填入（可手动调整）' : '一键填入中位价'}
              </Button>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                填入后回到表单核对，价格字段可随时手动调整。
              </Typography.Text>
            </Space>
          );
        }}
      />
    </Drawer>
  );
}
