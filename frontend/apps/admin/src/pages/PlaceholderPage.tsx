import { useLocation } from 'react-router-dom';
import { Empty } from 'antd';

/** 后续模块页面的占位（当前实现 02 管理端基础模块，业务页面按阶段接入）。 */
export function PlaceholderPage() {
  const location = useLocation();
  return (
    <div style={{ padding: 48 }}>
      <Empty
        description={
          <span>
            <span style={{ fontFamily: 'monospace' }}>{location.pathname}</span> 页面将在后续阶段实现
          </span>
        }
      />
    </div>
  );
}
