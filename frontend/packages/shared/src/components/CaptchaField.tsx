import { isApiError, getCaptcha } from '@educycle/api';
import type { CaptchaScene } from '@educycle/api';
import { SafetyOutlined } from '@ant-design/icons';
import { Button, Input } from 'antd';
import { useCallback, useEffect, useState } from 'react';

interface CaptchaFieldProps {
  scene: CaptchaScene;
  /** 登录场景绑定用户名（换用户名后自动重新取图）。 */
  username?: string;
  /** 已输入的验证码（受控，保留前导 0）。 */
  value: string;
  onChange: (value: string) => void;
  /** 取到新图后上报 captchaId（供提交时携带）。 */
  onCaptchaIdChange?: (captchaId: string | null) => void;
  /** 父组件递增此信号强制换图（验证码错误/过期/验证后登录失败）。 */
  refreshSignal?: number;
}

/**
 * 数字图片验证码（08 §8.3）：图片 + 数字输入 + “换一张”。
 * 输入保留前导 0；inputMode=numeric 唤起移动端数字键盘；校验在后端生效。
 */
export function CaptchaField({
  scene,
  username,
  value,
  onChange,
  onCaptchaIdChange,
  refreshSignal = 0,
}: CaptchaFieldProps) {
  const [image, setImage] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const fetchCaptcha = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await getCaptcha(scene, username);
      setImage(res.imageDataUrl);
      onChange('');
      onCaptchaIdChange?.(res.captchaId);
    } catch (e) {
      setError(isApiError(e) ? e.message : '验证码获取失败，请重试');
      onCaptchaIdChange?.(null);
    } finally {
      setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [scene, username]);

  // 挂载 / 用户名变化 / 外部刷新信号变化时重新取图（旧答案失效，清空输入）
  useEffect(() => {
    void fetchCaptcha();
  }, [fetchCaptcha, refreshSignal]);

  return (
    <div>
      <div style={{ display: 'flex', gap: 8 }}>
        <Input
          size="large"
          placeholder="验证码"
          inputMode="numeric"
          maxLength={4}
          value={value}
          prefix={<SafetyOutlined />}
          onChange={(e) => onChange(e.target.value.replace(/[^0-9]/g, '').slice(0, 4))}
        />
        <div style={{ flexShrink: 0, position: 'relative' }}>
          {image ? (
            <img
              src={image}
              alt="验证码图片，点击换一张"
              title="点击换一张"
              style={{ height: 40, borderRadius: 6, cursor: 'pointer', border: '1px solid #d9d9d9', display: 'block' }}
              onClick={() => void fetchCaptcha()}
            />
          ) : (
            <div
              style={{
                width: 120,
                height: 40,
                borderRadius: 6,
                border: '1px dashed #d9d9d9',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                fontSize: 12,
                color: '#999',
              }}
            >
              {loading ? '加载中…' : error ?? '—'}
            </div>
          )}
        </div>
      </div>
      <Button type="link" size="small" style={{ padding: '0 0 0 2px' }} loading={loading} onClick={() => void fetchCaptcha()}>
        换一张
      </Button>
    </div>
  );
}
