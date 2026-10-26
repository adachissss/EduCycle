import { useState } from 'react';
import { App, Button, Form, Input, Result, Space, Typography } from 'antd';
import { LockOutlined, SmileOutlined, UserOutlined } from '@ant-design/icons';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { useNavigate } from 'react-router-dom';
import { errorCode, isApiError, register } from '@educycle/api';
import { CaptchaField, useRhfInput } from '@educycle/shared';
import { AuthLayout } from './AuthLayout';

const schema = z
  .object({
    username: z
      .string()
      .min(3, '用户名至少 3 位')
      .max(32, '用户名至多 32 位')
      .regex(/^[a-zA-Z0-9_]+$/, '用户名只能包含字母、数字、下划线'),
    password: z.string().min(8, '密码至少 8 位').max(64, '密码至多 64 位'),
    password2: z.string().min(8, '密码至少 8 位'),
    nickname: z.string().min(1, '请输入昵称').max(32, '昵称至多 32 位'),
  })
  .refine((v) => v.password === v.password2, { path: ['password2'], message: '两次输入的密码不一致' });

type FormValues = z.infer<typeof schema>;

/**
 * 注册（01 §3.2）：成功后切换结果态（去登录 / 留在本页）；
 * 不假设注册返回登录令牌；注册后默认 UNVERIFIED，登录后由首页横幅提示认证。
 */
export function RegisterPage() {
  const { message } = App.useApp();
  const navigate = useNavigate();
  const [success, setSuccess] = useState(false);
  // 注册验证码（08 §8.2）：开启时必填
  const [captchaValue, setCaptchaValue] = useState('');
  const [captchaId, setCaptchaId] = useState<string | null>(null);
  const [captchaSignal, setCaptchaSignal] = useState(0);

  const {
    control,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema) });
  const username = useRhfInput(control, 'username');
  const nickname = useRhfInput(control, 'nickname');
  const password = useRhfInput(control, 'password');
  const password2 = useRhfInput(control, 'password2');

  const onSubmit = async (values: FormValues) => {
    try {
      await register({
        username: values.username,
        password: values.password,
        nickname: values.nickname,
        captchaId: captchaId ?? undefined,
        captchaAnswer: captchaValue || undefined,
      });
      setSuccess(true);
    } catch (err) {
      const code = errorCode(err);
      if (code === 'USERNAME_TAKEN') {
        setError('username', { message: '用户名已被占用' });
        // 验证码已消费：换图重填（08 §8.3）
        setCaptchaSignal((s) => s + 1);
      } else if (code === 'RATE_LIMITED') {
        message.warning(isApiError(err) ? err.message : '注册过于频繁，请稍后再试');
      } else if (code === 'VALIDATION_ERROR') {
        setError('nickname', { message: isApiError(err) ? err.message : '输入有误，请检查' });
      } else if (code === 'CAPTCHA_REQUIRED' || code === 'CAPTCHA_INVALID' || code === 'CAPTCHA_EXPIRED') {
        message.error(isApiError(err) ? err.message : '请输入验证码');
        setCaptchaSignal((s) => s + 1);
      } else {
        message.error(isApiError(err) ? err.message : '注册失败，请重试');
      }
    }
  };

  if (success) {
    return (
      <AuthLayout title="注册">
        <Result
          status="success"
          title="账号创建成功"
          subTitle="请使用新账号登录，登录后完成校园认证即可发布与下单。"
          extra={
            <Space>
              <Button type="primary" onClick={() => navigate('/login')}>
                去登录
              </Button>
              <Button onClick={() => setSuccess(false)}>留在本页</Button>
            </Space>
          }
        />
      </AuthLayout>
    );
  }

  return (
    <AuthLayout title="注册">
      <Form layout="vertical" requiredMark={false} onFinish={(v) => void handleSubmit(onSubmit)(v)}>
        <Form.Item label="用户名" validateStatus={errors.username ? 'error' : undefined} help={errors.username?.message}>
          <Input placeholder="3–32 位字母、数字、下划线" size="large" prefix={<UserOutlined />} {...username} autoComplete="username" />
        </Form.Item>
        <Form.Item label="昵称" validateStatus={errors.nickname ? 'error' : undefined} help={errors.nickname?.message}>
          <Input placeholder="1–32 位" size="large" prefix={<SmileOutlined />} {...nickname} />
        </Form.Item>
        <Form.Item label="密码" validateStatus={errors.password ? 'error' : undefined} help={errors.password?.message}>
          <Input.Password placeholder="8–64 位" size="large" prefix={<LockOutlined />} {...password} autoComplete="new-password" />
        </Form.Item>
        <Form.Item label="确认密码" validateStatus={errors.password2 ? 'error' : undefined} help={errors.password2?.message}>
          <Input.Password placeholder="再次输入密码" size="large" prefix={<LockOutlined />} {...password2} autoComplete="new-password" />
        </Form.Item>
        <Form.Item label="验证码">
          <CaptchaField
            scene="REGISTER"
            value={captchaValue}
            onChange={setCaptchaValue}
            onCaptchaIdChange={setCaptchaId}
            refreshSignal={captchaSignal}
          />
        </Form.Item>
        <Button type="primary" htmlType="submit" size="large" block loading={isSubmitting}>
          注册
        </Button>
      </Form>
      <div style={{ marginTop: 16, textAlign: 'center' }}>
        <Typography.Link onClick={() => navigate('/login')}>已有账号，去登录</Typography.Link>
      </div>
    </AuthLayout>
  );
}
