import { Button, Empty, Result, Spin, Typography } from 'antd';
import { ReloadOutlined } from '@ant-design/icons';

export function LoadingBlock({ tip = '加载中' }: { tip?: string }) {
  return (
    <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', padding: 48, gap: 12 }}>
      <Spin />
      <Typography.Text type="secondary">{tip}</Typography.Text>
    </div>
  );
}

export function FullScreenLoading() {
  return (
    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', minHeight: '100vh' }}>
      <Spin size="large" />
    </div>
  );
}

export function EmptyState({
  description = '暂无数据',
  children,
}: {
  description?: string;
  /** 空状态下的操作入口（如“去商品市场逛逛”）。 */
  children?: React.ReactNode;
}) {
  return (
    <div style={{ paddingTop: 12 }}>
      <Empty description={description} image={Empty.PRESENTED_IMAGE_SIMPLE} />
      {children ? <div style={{ textAlign: 'center', marginTop: 8 }}>{children}</div> : null}
    </div>
  );
}

/** 错误态：展示 message，500 时展示 traceId（可复制）；可重试。 */
export function ErrorState({
  message = '加载失败，请重试',
  traceId,
  onRetry,
}: {
  message?: string;
  traceId?: string | null;
  onRetry?: () => void;
}) {
  return (
    <div style={{ padding: 24 }}>
      <Result
        status="error"
        title="出错了"
        subTitle={
          <span>
            {message}
            {traceId ? (
              <>
                <br />
                traceId：<Typography.Text copyable>{traceId}</Typography.Text>
              </>
            ) : null}
          </span>
        }
        extra={
          onRetry ? (
            <Button type="primary" icon={<ReloadOutlined />} onClick={onRetry}>
              重试
            </Button>
          ) : undefined
        }
      />
    </div>
  );
}
