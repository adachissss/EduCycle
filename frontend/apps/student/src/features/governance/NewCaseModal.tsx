import { App, Button, Input, Modal, Select, Space, Typography } from 'antd';
import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { createCase } from '@educycle/api';
import type { CaseCreateRequest } from '@educycle/api';
import {
  CASE_TARGET_TYPE_META,
  FileUpload,
  REASON_TYPE_META,
  useErrorHandler,
} from '@educycle/shared';

export interface NewCasePreset {
  kind: 'DISPUTE' | 'CONTENT_REPORT';
  targetType: 'ORDER' | 'ITEM' | 'MESSAGE' | 'USER' | 'DEMAND';
  targetId: string;
  /** 入口页当前数据提供的目标摘要（商品标题/订单号/消息文本/昵称/求租标题）。 */
  summary?: string;
}

const EVIDENCE_ACCEPT = 'image/*,video/mp4,video/quicktime,video/webm,application/pdf';

/**
 * 举报/纠纷发起公共弹窗（08 §3.1，00 §9）：
 * 预填目标只读展示；理由必填；描述可选；证据图/视频/PDF ≤50MB。
 */
export function NewCaseModal({
  open,
  preset,
  onClose,
  onCreated,
}: {
  open: boolean;
  preset: NewCasePreset | null;
  onClose: () => void;
  /** 创建成功（进入成功页前）回调，如刷新订单争议标记。 */
  onCreated?: (caseId: string) => void;
}) {
  const { message } = App.useApp();
  const navigate = useNavigate();
  const handleApiError = useErrorHandler({ verificationPath: '/verification', sanctionsPath: '/sanctions' });

  const [reasonType, setReasonType] = useState<string | undefined>(undefined);
  const [description, setDescription] = useState('');
  const [fileIds, setFileIds] = useState<string[]>([]);
  const [submitting, setSubmitting] = useState(false);
  const [createdId, setCreatedId] = useState<string | null>(null);

  // 打开时重置表单（保留同一次打开内的草稿）
  useEffect(() => {
    if (open) {
      setReasonType(undefined);
      setDescription('');
      setFileIds([]);
      setCreatedId(null);
    }
  }, [open, preset?.kind, preset?.targetId]);

  if (!preset) return null;

  const title = preset.kind === 'DISPUTE' ? '发起纠纷' : '举报';
  const targetMeta = CASE_TARGET_TYPE_META[preset.targetType] ?? { label: preset.targetType, color: 'default' };

  const submit = async () => {
    if (!reasonType) {
      message.warning('请选择理由');
      return;
    }
    const req: CaseCreateRequest = {
      kind: preset.kind,
      targetType: preset.targetType,
      targetId: preset.targetId,
      reasonType,
      description: description.trim() || undefined,
      evidenceFileIds: fileIds.length > 0 ? fileIds : undefined,
    };
    setSubmitting(true);
    try {
      const res = await createCase(req);
      onCreated?.(res.id);
      setCreatedId(res.id);
    } catch (err) {
      // RATE_LIMITED 等保留草稿（不关弹窗、不清表单）
      handleApiError(err);
    } finally {
      setSubmitting(false);
    }
  };

  if (createdId) {
    return (
      <Modal
        title={title}
        open={open}
        onCancel={onClose}
        footer={[
          <Button key="cases" type="primary" onClick={() => { onClose(); navigate('/cases'); }}>
            查看我的案件
          </Button>,
          <Button key="close" onClick={onClose}>
            关闭
          </Button>,
        ]}
      >
        <Space direction="vertical" size={8}>
          <Typography.Text strong>案件已提交，等待平台处理</Typography.Text>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            案件 #{createdId}。处理进展可在「我的案件」查看；涉及订单的，订单将进入争议状态。
          </Typography.Text>
        </Space>
      </Modal>
    );
  }

  return (
    <Modal
      title={title}
      open={open}
      onCancel={onClose}
      onOk={() => void submit()}
      okText="提交"
      confirmLoading={submitting}
      width={520}
    >
      <Space direction="vertical" size={12} style={{ width: '100%', marginTop: 8 }}>
        {/* 预填目标（只读） */}
        <div style={{ background: '#fafafa', borderRadius: 8, padding: '8px 12px' }}>
          <Space size={8} wrap>
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              对象
            </Typography.Text>
            <Typography.Text strong style={{ fontSize: 13 }}>
              {targetMeta.label}
            </Typography.Text>
            {preset.summary && (
              <Typography.Text ellipsis style={{ fontSize: 13, maxWidth: 280 }}>
                {preset.summary}
              </Typography.Text>
            )}
          </Space>
        </div>

        <div>
          <Typography.Text style={{ fontSize: 13 }}>
            理由 <Typography.Text type="danger">*</Typography.Text>
          </Typography.Text>
          <Select
            value={reasonType}
            onChange={setReasonType}
            placeholder="请选择理由"
            options={Object.entries(REASON_TYPE_META).map(([k, v]) => ({ value: k, label: v.label }))}
            style={{ width: '100%', marginTop: 6 }}
          />
        </div>

        <div>
          <Typography.Text style={{ fontSize: 13 }}>描述（可选，≤500 字）</Typography.Text>
          <Input.TextArea
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            rows={3}
            maxLength={500}
            showCount
            placeholder="补充说明具体情况（可选）"
            style={{ marginTop: 6 }}
          />
        </div>

        <div>
          <Typography.Text style={{ fontSize: 13 }}>证据（可选，图/视频/PDF，单文件 ≤50MB）</Typography.Text>
          <div style={{ marginTop: 6 }}>
            <FileUpload
              purpose="case_evidence"
              value={fileIds}
              onChange={setFileIds}
              maxCount={9}
              maxMB={50}
              accept={EVIDENCE_ACCEPT}
              image={false}
            />
          </div>
        </div>

        {preset.kind === 'DISPUTE' && (
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            提交后订单进入争议状态，自动完成暂停，由平台介入处理。
          </Typography.Text>
        )}
      </Space>
    </Modal>
  );
}
