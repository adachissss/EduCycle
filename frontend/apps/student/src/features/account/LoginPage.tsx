import { useState } from 'react';
import { App, Alert, Button, Form, Input, Typography } from 'antd';
import { LockOutlined, UserOutlined } from '@ant-design/icons';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { useLocation, useNavigate } from 'react-router-dom';
import { getMe, isApiError, login } from '@educycle/api';
import { errorCode } from '@educycle/api';
import { useRhfInput } from '@educycle/shared';
import { AuthLayout } from './AuthLayout';
import { ADMIN_URL } from '../../config';
import { useSession } from '../../store/session';

const schema = z.object({
  username: z
    .string()
    .min(3, '用户名至少 3 位')
    .max(32, '用户名至多 32 位')
    .regex(/^[a-zA-Z0-9_]+$/, '用户名只能包含字母、数字、下划线'),
  password: z.string().min(8, '密码至少 8 位').max(64, '密码至多 64 位'),
});

type FormValues = z.infer<typeof schema>;

/**
 * 登录（01 §3.1）：
 * 保存令牌 → GET /me → 按 role 分流：STUDENT 回首页（带回跳），后台角色跳 /admin/。
 */
export function LoginPage() {
  const { message } = App.useApp();
  const navigate = useNavigate();
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from;
  const [topError, setTopError] = useState<string | null>(null);

  const {
    control,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema) });
  const username = useRhfInput(control, 'username');
  const password = useRhfInput(control, 'password');

  const onSubmit = async (values: FormValues) => {
    setTopError(null);
    try {
      const res = await login(values.username, values.password);
      useSession.getState().setTokens({
        accessToken: res.accessToken,
        refreshToken: res.refreshToken,
        accessExpiresAt: res.accessExpiresAt,
      });
      const me = await getMe();
      useSession.getState().setUser(me);
      if (me.role !== 'STUDENT') {
        // 管理员账号登录学生端 → 直接进管理端
        window.location.href = ADMIN_URL;
        return;
      }
      navigate(from ?? '/home', { replace: true });
    } catch (err) {
      const code = errorCode(err);
      if (code === 'UNAUTHENTICATED') {
        setTopError('用户名或密码错误');
      } else if (code === 'FORBIDDEN') {
        setTopError('账号已停用，请联系运营人员');
      } else if (code === 'RATE_LIMITED') {
        message.warning(isApiError(err) ? err.message : '登录过于频繁，请稍后再试');
      } else {
        message.error(isApiError(err) ? err.message : '登录失败，请重试');
      }
    }
  };

  return (
    <AuthLayout title="登录">
      {topError && (
        <Alert type="error" showIcon message={topError} style={{ marginBottom: 12 }} />
      )}
      <Alert
        type="info"
        showIcon
        style={{ marginBottom: 16 }}
        message={
          <span style={{ fontSize: 12 }}>
            学生账号登录学生端；后台账号（审核员/管理员）请使用
            <a
              onClick={() => (window.location.href = ADMIN_URL + 'login')}
              style={{ margin: '0 4px' }}
            >
              管理端登录
            </a>
          </span>
        }
      />
      <Form layout="vertical" requiredMark={false} onFinish={(v) => void handleSubmit(onSubmit)(v)}>
        <Form.Item label="用户名" validateStatus={errors.username ? 'error' : undefined} help={errors.username?.message}>
          <Input placeholder="用户名" size="large" prefix={<UserOutlined />} {...username} autoComplete="username" />
        </Form.Item>
        <Form.Item label="密码" validateStatus={errors.password ? 'error' : undefined} help={errors.password?.message}>
          <Input.Password placeholder="密码" size="large" prefix={<LockOutlined />} {...password} autoComplete="current-password" />
        </Form.Item>
        <Button type="primary" htmlType="submit" size="large" block loading={isSubmitting}>
          登录
        </Button>
      </Form>
      <div style={{ marginTop: 16, textAlign: 'center' }}>
        <Typography.Link onClick={() => navigate('/register')}>注册新账号</Typography.Link>
        <Typography.Text type="secondary" style={{ marginLeft: 12 }}>
          收到恢复凭证？
          <Typography.Link onClick={() => navigate('/recovery')}>凭证改密</Typography.Link>
        </Typography.Text>
      </div>
    </AuthLayout>
  );
}
