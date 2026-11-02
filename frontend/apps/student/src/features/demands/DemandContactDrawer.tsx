import { useEffect, useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { Alert, App, Button, Drawer, Input, Space, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import { contactDemand, errorCode } from '@educycle/api';
import type { DemandSummary } from '@educycle/api';

/**
 * 求租联系抽屉（08 §4）：任何认证用户都可直接联系求租者，先沟通。
 * 联系人不需要提前发布/选择商品；达成一致后，联系人物主在会话内选择在租商品发起约定。
 */
export function DemandContactDrawer({
  open,
  demand,
  onClose,
}: {
  open: boolean;
  demand: DemandSummary;
  onClose: () => void;
}) {
  const navigate = useNavigate();
  const { message } = App.useApp();
  const [greeting, setGreeting] = useState('');

  useEffect(() => {
    if (!open) return;
    setGreeting('');
  }, [open]);

  const contactMut = useMutation({
    mutationFn: () =>
      contactDemand(demand.id, {
        ...(greeting.trim() ? { message: greeting.trim() } : {}),
      }),
    onSuccess: (res) => {
      message.success('已建立会话，对方会收到通知');
      onClose();
      navigate(`/conversations/${res.conversationId}`);
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'VERIFICATION_REQUIRED') {
        message.warning('完成校园认证后即可联系求租者');
        onClose();
        navigate('/verification');
      } else if (code === 'DEMAND_NOT_ACTIVE') {
        message.warning(err instanceof Error ? err.message : '该求租已结束');
        onClose();
      } else {
        message.error(err instanceof Error ? err.message : '联系失败，请重试');
      }
    },
  });

  return (
    <Drawer
      title={`联系求租者 · ${demand.title}`}
      open={open}
      onClose={onClose}
      width="100%"
      destroyOnClose
      footer={
        <Button
          type="primary"
          block
          size="large"
          loading={contactMut.isPending}
          onClick={() => contactMut.mutate()}
        >
          联系 TA
        </Button>
      }
    >
      <Space direction="vertical" size={14} style={{ width: '100%' }}>
        <Alert
          type="info"
          showIcon
          message="可直接联系求租者沟通；达成一致后，物主在会话内选择在租商品即可发起交易约定。"
        />

        <div>
          <Typography.Text strong>招呼语（选填）</Typography.Text>
          <Input.TextArea
            style={{ marginTop: 6 }}
            rows={4}
            maxLength={500}
            showCount
            placeholder={`你好，我对你的求租「${demand.title}」感兴趣，方便聊聊吗？`}
            value={greeting}
            onChange={(e) => setGreeting(e.target.value)}
          />
        </div>
      </Space>
    </Drawer>
  );
}
