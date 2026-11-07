import { useState } from 'react';
import { App, Button, Drawer, FloatButton, Form, Input, Radio, Space, Typography } from 'antd';
import { MessageOutlined } from '@ant-design/icons';
import { submitFeedback, type FeedbackCategory } from '@educycle/api';
import { FEEDBACK_CATEGORY_META } from '../domain';
import { useErrorHandler } from '../hooks/useErrorHandler';

interface FeedbackForm {
  category: FeedbackCategory;
  content: string;
}

/**
 * 快捷匿名反馈气泡：右下角常驻入口，抽屉内填写「类型 + 内容」。
 * 请求仍要求登录，但服务端不保存提交者身份，隐私说明随表单展示。
 */
export function FeedbackBubble() {
  const { message } = App.useApp();
  const handleError = useErrorHandler({});
  const [open, setOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [form] = Form.useForm<FeedbackForm>();

  const close = () => {
    if (!submitting) setOpen(false);
  };

  const submit = async () => {
    let values: FeedbackForm;
    try {
      values = await form.validateFields();
    } catch {
      return;
    }
    setSubmitting(true);
    try {
      await submitFeedback(values);
      message.success('反馈已提交，感谢你的建议');
      form.resetFields();
      setOpen(false);
    } catch (err) {
      handleError(err);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <>
      <FloatButton
        type="primary"
        icon={<MessageOutlined />}
        tooltip="意见反馈"
        aria-label="意见反馈"
        onClick={() => setOpen(true)}
        style={{ insetInlineEnd: 24, insetBlockEnd: 24 }}
      />
      <Drawer
        title="意见反馈"
        open={open}
        onClose={close}
        width="min(380px, 100vw)"
        maskClosable={!submitting}
        footer={
          <Space style={{ display: 'flex', justifyContent: 'flex-end', width: '100%' }}>
            <Button onClick={close} disabled={submitting}>
              取消
            </Button>
            <Button type="primary" loading={submitting} onClick={() => void submit()}>
              提交
            </Button>
          </Space>
        }
      >
        <Typography.Paragraph type="secondary" style={{ marginTop: 0 }}>
          反馈不会记录你的账号信息，管理员看到的内容不含提交者。
        </Typography.Paragraph>
        <Form form={form} layout="vertical" initialValues={{ category: 'BUG' }}>
          <Form.Item name="category" label="类型" rules={[{ required: true }]}>
            <Radio.Group
              optionType="button"
              buttonStyle="solid"
              options={(Object.keys(FEEDBACK_CATEGORY_META) as FeedbackCategory[]).map((value) => ({
                value,
                label: FEEDBACK_CATEGORY_META[value].label,
              }))}
            />
          </Form.Item>
          <Form.Item
            name="content"
            label="内容"
            rules={[
              { required: true, whitespace: true, message: '请填写反馈内容' },
              { max: 1000, message: '最多 1000 字' },
            ]}
          >
            <Input.TextArea rows={6} maxLength={1000} showCount placeholder="描述遇到的问题或你的建议…" />
          </Form.Item>
        </Form>
      </Drawer>
    </>
  );
}
