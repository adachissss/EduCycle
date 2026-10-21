import { App, Button, Form, Input, Typography } from 'antd';
import { LockOutlined, SafetyCertificateOutlined } from '@ant-design/icons';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { useNavigate } from 'react-router-dom';
import { applyRecovery, errorCode } from '@educycle/api';
import { useRhfInput } from '@educycle/shared';
import { AuthLayout } from './AuthLayout';
import { useSession } from '../../store/session';
import { queryClient } from '../../query';

const schema = z
  .object({
    credential: z.string().min(16, '请输入完整的恢复凭证').max(128, '凭证过长'),
    newPassword: z.string().min(8, '密码至少 8 位').max(64, '密码至多 64 位'),
    confirmPassword: z.string().min(8, '密码至少 8 位'),
  })
  .refine((v) => v.newPassword === v.confirmPassword, {
    path: ['confirmPassword'],
    message: '两次输入的密码不一致',
  });

type FormValues = z.infer<typeof schema>;

/**
 * 凭证改密（01 §3.3）：后台签发的一次性凭证（24h 有效、单次使用）。
 * 成功后清除本端会话 → 回登录页；凭证不持久化、不回填。
 */
export function RecoveryPage() {
  const { message } = App.useApp();
  const navigate = useNavigate();

  const {
    control,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema) });
  const credential = useRhfInput(control, 'credential');
  const newPassword = useRhfInput(control, 'newPassword');
  const confirmPassword = useRhfInput(control, 'confirmPassword');

  const onSubmit = async (values: FormValues) => {
    try {
      await applyRecovery(values.credential, values.newPassword);
      queryClient.clear();
      useSession.getState().reset();
      message.success('密码已修改，请使用新密码登录');
      navigate('/login', { replace: true });
    } catch (err) {
      if (errorCode(err) === 'REFRESH_TOKEN_INVALID') {
        message.error('凭证无效、已过期或已使用');
      } else if (errorCode(err) === 'RATE_LIMITED') {
        message.warning('尝试过于频繁，请稍后再试');
      } else {
        message.error('改密失败，请检查凭证与密码后重试');
      }
    }
  };

  return (
    <AuthLayout title="凭证改密">
      <Form layout="vertical" requiredMark={false} onFinish={(v) => void handleSubmit(onSubmit)(v)}>
        <Form.Item
          label="恢复凭证"
          validateStatus={errors.credential ? 'error' : undefined}
          help={errors.credential?.message ?? '由运营人员在后台签发，24 小时有效、单次使用'}
        >
          <Input.TextArea rows={2} placeholder="粘贴恢复凭证" {...credential} />
        </Form.Item>
        <Form.Item label="新密码" validateStatus={errors.newPassword ? 'error' : undefined} help={errors.newPassword?.message}>
          <Input.Password placeholder="8–64 位" size="large" prefix={<LockOutlined />} {...newPassword} autoComplete="new-password" />
        </Form.Item>
        <Form.Item label="确认新密码" validateStatus={errors.confirmPassword ? 'error' : undefined} help={errors.confirmPassword?.message}>
          <Input.Password placeholder="再次输入新密码" size="large" prefix={<LockOutlined />} {...confirmPassword} autoComplete="new-password" />
        </Form.Item>
        <Button type="primary" htmlType="submit" size="large" block icon={<SafetyCertificateOutlined />} loading={isSubmitting}>
          确认修改
        </Button>
      </Form>
      <div style={{ marginTop: 16, textAlign: 'center' }}>
        <Typography.Link onClick={() => navigate('/login')}>返回登录</Typography.Link>
      </div>
    </AuthLayout>
  );
}
