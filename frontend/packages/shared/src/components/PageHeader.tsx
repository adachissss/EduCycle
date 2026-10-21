import { ReactNode } from 'react';
import { Space, Typography } from 'antd';

/** 页面标题 + 右上操作区。 */
export function PageHeader({ title, extra, children }: { title: ReactNode; extra?: ReactNode; children?: ReactNode }) {
  return (
    <div style={{ marginBottom: 16 }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 }}>
        <Typography.Title level={4} style={{ margin: 0 }}>
          {title}
        </Typography.Title>
        {extra ? <Space wrap>{extra}</Space> : null}
      </div>
      {children}
    </div>
  );
}
