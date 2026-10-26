import { useState } from 'react';
import { App, Alert, Button, Card, Form, Input, Typography } from 'antd';
import { LockOutlined, ShopOutlined, UserOutlined } from '@ant-design/icons';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { useLocation, useNavigate } from 'react-router-dom';
import { errorCode, getMe, isApiError, login } from '@educycle/api';
import { CaptchaField, useRhfInput } from '@educycle/shared';
import { APP_TITLE, STUDENT_URL } from '../../config';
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
 * 管理端登录（01 §3.1 同构 + 02 §3.2）：
 * STUDENT 账号 → toast 提示并留在登录页；后台角色进入 /admin。
 */
export function AdminLoginPage() {
  const { message } = App.useApp();
  const navigate = useNavigate();
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from;
  const reason = (location.state as { reason?: string } | null)?.reason;
  const [topError, setTopError] = useState<string | null>(null);
  // 验证码（08 §8）：连续失败达阈值后由服务端 details.captchaRequired 触发
  const [captchaRequired, setCaptchaRequired] = useState(false);
  const [captchaValue, setCaptchaValue] = useState('');
  const [captchaId, setCaptchaId] = useState<string | null>(null);
  const [captchaSignal, setCaptchaSignal] = useState(0);

  const {
    control,
    handleSubmit,
    watch,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema) });
  const username = useRhfInput(control, 'username');
  const password = useRhfInput(control, 'password');
  const usernameValue = watch('username');

  const onSubmit = async (values: FormValues) => {
    setTopError(null);
    try {
      const res = await login(values.username, values.password,
        captchaRequired && captchaId ? { captchaId, captchaAnswer: captchaValue } : undefined);
      useSession.getState().setTokens({
        accessToken: res.accessToken,
        refreshToken: res.refreshToken,
        accessExpiresAt: res.accessExpiresAt,
      });
      const me = await getMe();
      useSession.getState().setUser(me);
      if (me.role === 'STUDENT') {
        // 学生账号登录管理端：提示并留在登录页
        message.warning('当前为学生账号，请使用学生端');
        return;
      }
      navigate(from ?? '/admin', { replace: true });
    } catch (err) {
      const code = errorCode(err);
      if (code === 'UNAUTHENTICATED') {
        if (isApiError(err) && err.details?.captchaRequired === true) {
          setCaptchaRequired(true);
        }
        setTopError('用户名或密码错误');
      } else if (code === 'FORBIDDEN') {
        setTopError('账号已停用，请联系运营人员');
      } else if (code === 'RATE_LIMITED') {
        message.warning(isApiError(err) ? err.message : '登录过于频繁，请稍后再试');
      } else if (code === 'CAPTCHA_REQUIRED' || code === 'CAPTCHA_INVALID' || code === 'CAPTCHA_EXPIRED') {
        if (code === 'CAPTCHA_REQUIRED') {
          setCaptchaRequired(true);
        }
        // 换图重填，保留其他表单输入（08 §8.3）
        setCaptchaSignal((s) => s + 1);
        setTopError(isApiError(err) ? err.message : '请输入验证码');
      } else {
        message.error(isApiError(err) ? err.message : '登录失败，请重试');
      }
    }
  };

  return (
    <div
      style={{
        minHeight: '100vh',
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        justifyContent: 'center',
        background: '#f5f5f5',
        padding: 16,
      }}
    >
      <div style={{ display: 'flex', alignItems: 'center', gap: 10, marginBottom: 20 }}>
        <ShopOutlined style={{ fontSize: 28, color: '#1677ff' }} />
        <span style={{ fontSize: 22, fontWeight: 600 }}>{APP_TITLE}</span>
      </div>
      <Card style={{ width: '100%', maxWidth: 380 }} styles={{ body: { padding: 24 } }}>
        <div style={{ fontSize: 17, fontWeight: 600, marginBottom: 16, textAlign: 'center' }}>管理端登录</div>
        {reason === 'student' && (
          <Alert type="info" showIcon message="当前登录的是学生账号，请使用后台账号登录" style={{ marginBottom: 16 }} />
        )}
        {topError && <Alert type="error" showIcon message={topError} style={{ marginBottom: 16 }} />}
        <Form layout="vertical" requiredMark={false} onFinish={(v) => void handleSubmit(onSubmit)(v)}>
          <Form.Item label="用户名" validateStatus={errors.username ? 'error' : undefined} help={errors.username?.message}>
            <Input placeholder="后台账号" size="large" prefix={<UserOutlined />} {...username} autoComplete="username" />
          </Form.Item>
          <Form.Item label="密码" validateStatus={errors.password ? 'error' : undefined} help={errors.password?.message}>
            <Input.Password placeholder="密码" size="large" prefix={<LockOutlined />} {...password} autoComplete="current-password" />
          </Form.Item>
          {captchaRequired && (
            <Form.Item label="验证码">
              <CaptchaField
                scene="LOGIN"
                username={usernameValue || undefined}
                value={captchaValue}
                onChange={setCaptchaValue}
                onCaptchaIdChange={setCaptchaId}
                refreshSignal={captchaSignal}
              />
            </Form.Item>
          )}
          <Button type="primary" htmlType="submit" size="large" block loading={isSubmitting}>
            登录
          </Button>
        </Form>
        <div style={{ marginTop: 16, textAlign: 'center' }}>
          <Typography.Link onClick={() => (window.location.href = STUDENT_URL)}>返回学生端</Typography.Link>
        </div>
      </Card>
    </div>
  );
}
