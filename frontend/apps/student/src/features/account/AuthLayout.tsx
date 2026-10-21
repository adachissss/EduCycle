import { ReactNode } from 'react';
import { Card } from 'antd';
import { ShopOutlined } from '@ant-design/icons';
import { APP_TITLE } from '../../config';

/** 认证页公共布局：居中卡片（max-width 380px），无 AppShell。 */
export function AuthLayout({ title, children }: { title: string; children: ReactNode }) {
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
        <div style={{ fontSize: 17, fontWeight: 600, marginBottom: 16, textAlign: 'center' }}>{title}</div>
        {children}
      </Card>
    </div>
  );
}
