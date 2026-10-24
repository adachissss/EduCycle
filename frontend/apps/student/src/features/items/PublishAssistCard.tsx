import { useEffect, useRef, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Form,
  Input,
  Select,
  Space,
  Spin,
  Tag,
  Typography,
} from 'antd';
import { BulbOutlined, DownOutlined, RobotOutlined, UpOutlined } from '@ant-design/icons';
import type { Category } from '@educycle/api';
import { FileUpload, useAiTask } from '@educycle/shared';

interface PublishAssistOutput {
  title?: string;
  description?: string;
  categoryCode?: string;
  conditionGrade?: string;
  conditionClues?: string[];
  unknownFields?: string[];
  questions?: string[];
}

/**
 * 拍照 AI 生成（PUBLISH_ASSIST，12 §3.2）：选 1–3 张图 → 创建任务 → 轮询；
 * 成功后标题/描述/成色/品类写入表单（已选不同品类时给「采用」提示），
 * 展示判断依据/无法判断项/建议确认；失败不阻塞手工发布。
 */
export function PublishAssistCard({
  form,
  categories,
}: {
  form: ReturnType<typeof Form.useForm>[0];
  categories: Category[] | undefined;
}) {
  const [imageFileIds, setImageFileIds] = useState<string[]>([]);
  const [categoryHint, setCategoryHint] = useState<string | undefined>(undefined);
  const [supplement, setSupplement] = useState('');
  const ai = useAiTask();
  const appliedTaskRef = useRef<string | null>(null);
  const [applied, setApplied] = useState(false);
  /** 补充识别信息（品类提示/补充说明）默认收起，降低首屏占用。 */
  const [extraOpen, setExtraOpen] = useState(false);

  const running = ai.phase === 'running';
  const out: PublishAssistOutput | null =
    ai.phase === 'succeeded' ? (ai.task?.output as unknown as PublishAssistOutput) : null;
  const suggestedCat = out?.categoryCode
    ? categories?.find((c) => c.code === out.categoryCode)
    : undefined;
  const currentCatId = Form.useWatch('categoryId', form);
  const catDiffers =
    !!suggestedCat && currentCatId != null && currentCatId !== suggestedCat.id;

  // 成功：结果写入表单（每个任务仅一次；不覆盖用户已改的值需用户手动再改）
  useEffect(() => {
    if (ai.phase !== 'succeeded' || !ai.task?.output) return;
    if (appliedTaskRef.current === ai.task.id) return;
    appliedTaskRef.current = ai.task.id;
    const o = ai.task.output as unknown as PublishAssistOutput;
    const patch: Record<string, unknown> = {};
    if (o.title) patch.title = o.title;
    if (o.description) patch.description = o.description;
    if (o.conditionGrade) patch.conditionGrade = o.conditionGrade;
    const cat = o.categoryCode ? categories?.find((c) => c.code === o.categoryCode) : undefined;
    if (cat) {
      const current = form.getFieldValue('categoryId');
      if (!current || current === cat.id) patch.categoryId = cat.id;
      // 图片可保留为商品图：表单尚无图片时回填
      const images = form.getFieldValue('imageFileIds');
      if ((!images || images.length === 0) && imageFileIds.length > 0) {
        patch.imageFileIds = imageFileIds;
      }
    }
    if (Object.keys(patch).length > 0) form.setFieldsValue(patch);
    setApplied(true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [ai.phase, ai.task]);

  const trigger = () => {
    if (imageFileIds.length === 0) return;
    ai.start('PUBLISH_ASSIST', {
      imageFileIds,
      ...(categoryHint ? { categoryHint } : {}),
      ...(supplement.trim() ? { supplement: supplement.trim() } : {}),
    });
  };

  return (
    <Card
      size="small"
      style={{ marginBottom: 16 }}
      styles={{ body: { padding: 16 } }}
      title={
        <Space size={8}>
          <RobotOutlined />
          拍照 AI 生成
        </Space>
      }
      extra={<Tag color="purple">AI 建议</Tag>}
    >
      <Typography.Text type="secondary" style={{ fontSize: 12, display: 'block', marginBottom: 10 }}>
        拍 1–3 张图，AI 辅助识别品类成色、生成标题描述（仅用于识别，不计入商品图）。
      </Typography.Text>

      <FileUpload
        purpose="item_image"
        value={imageFileIds}
        onChange={setImageFileIds}
        maxCount={3}
        maxMB={5}
        image
        compress
      />

      <div style={{ marginTop: 10, display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
        <Button
          type="primary"
          icon={<BulbOutlined />}
          disabled={imageFileIds.length === 0}
          loading={running}
          onClick={trigger}
        >
          AI 生成标题描述
        </Button>
        <Button type="link" size="small" style={{ padding: 0 }} onClick={() => setExtraOpen((v) => !v)}>
          补充识别信息（可选） {extraOpen ? <UpOutlined /> : <DownOutlined />}
        </Button>
      </div>

      {extraOpen && (
        <div style={{ marginTop: 8, display: 'flex', gap: 12, flexWrap: 'wrap' }}>
          <Select
            value={categoryHint}
            onChange={setCategoryHint}
            allowClear
            placeholder="品类提示（可选）"
            options={categories?.map((c) => ({ label: c.name, value: c.code })) ?? []}
            style={{ width: '100%', minWidth: 160, maxWidth: 280 }}
          />
          <Input.TextArea
            value={supplement}
            onChange={(e) => setSupplement(e.target.value)}
            rows={2}
            maxLength={500}
            showCount
            placeholder="补充说明（可选，≤500 字）"
            style={{ flex: 1, minWidth: 200 }}
          />
        </div>
      )}

      {running && (
        <Space size={8} style={{ marginTop: 12 }}>
          <Spin size="small" />
          <Typography.Text style={{ fontSize: 13 }}>AI 识别中…</Typography.Text>
        </Space>
      )}

      {ai.phase === 'failed' && ai.error && (
        <Space size={8} wrap style={{ marginTop: 12 }}>
          <Typography.Text type="danger" style={{ fontSize: 13 }}>
            {aiErrorLine(ai.error)}
          </Typography.Text>
          {aiErrorRetryableLine(ai.error) && (
            <Button size="small" onClick={trigger}>
              重试
            </Button>
          )}
        </Space>
      )}

      {applied && out && (
        <div style={{ marginTop: 12 }}>
          <Alert
            type="success"
            showIcon
            message="AI 草稿已生成，请核对后提交"
            description={
              catDiffers && suggestedCat ? (
                <Space size={8} wrap>
                  <Typography.Text style={{ fontSize: 13 }}>
                    AI 建议品类：{suggestedCat.name}
                  </Typography.Text>
                  <Button
                    size="small"
                    type="link"
                    style={{ padding: 0 }}
                    onClick={() => form.setFieldsValue({ categoryId: suggestedCat.id })}
                  >
                    点击采用
                  </Button>
                </Space>
              ) : undefined
            }
          />
          <div style={{ marginTop: 10, background: '#fafafa', borderRadius: 8, padding: 10 }}>
            <Space direction="vertical" size={8} style={{ width: '100%' }}>
              {out.conditionClues && out.conditionClues.length > 0 && (
                <div>
                  <Typography.Text strong style={{ fontSize: 12 }}>
                    AI 判断依据
                  </Typography.Text>
                  <ul style={{ margin: '4px 0 0', paddingLeft: 18, fontSize: 12, color: '#5b6b7f' }}>
                    {out.conditionClues.map((c) => (
                      <li key={c}>{c}</li>
                    ))}
                  </ul>
                </div>
              )}
              {out.unknownFields && out.unknownFields.length > 0 && (
                <div>
                  <Typography.Text type="warning" style={{ fontSize: 12 }}>
                    以下内容图片无法判断，请手工补充
                  </Typography.Text>
                  <ul style={{ margin: '4px 0 0', paddingLeft: 18, fontSize: 12, color: '#d48806' }}>
                    {out.unknownFields.map((c) => (
                      <li key={c}>{c}</li>
                    ))}
                  </ul>
                </div>
              )}
              {out.questions && out.questions.length > 0 && (
                <div>
                  <Typography.Text strong style={{ fontSize: 12 }}>
                    建议确认
                  </Typography.Text>
                  <ul style={{ margin: '4px 0 0', paddingLeft: 18, fontSize: 12, color: '#5b6b7f' }}>
                    {out.questions.map((c) => (
                      <li key={c}>{c}</li>
                    ))}
                  </ul>
                </div>
              )}
            </Space>
          </div>
        </div>
      )}
    </Card>
  );
}

/** AI 错误码 → 卡片内文案（12 §3.1；手工发布始终可用）。 */
function aiErrorLine(code: string): string {
  if (code === 'AI_NOT_CONFIGURED') return 'AI 未配置，请手工填写';
  if (code === 'AI_TASK_LIMIT') return '今日 AI 次数已用完（20 次/流程），请明天再试';
  if (
    code === 'AI_TIMEOUT' ||
    code === 'AI_PROVIDER_UNAVAILABLE' ||
    code === 'AI_BUSY' ||
    code === 'AI_PROVIDER_RATE_LIMITED' ||
    code === 'RATE_LIMITED'
  ) {
    return 'AI 服务繁忙，请稍后重试';
  }
  if (code === 'AI_INVALID_OUTPUT') return 'AI 识别结果异常，请重试';
  if (code.startsWith('AI_PROVIDER')) return 'AI 服务异常，请重试或联系管理员';
  return 'AI 生成失败，可重试或手工填写';
}

function aiErrorRetryableLine(code: string): boolean {
  return code !== 'AI_NOT_CONFIGURED' && code !== 'AI_TASK_LIMIT';
}
