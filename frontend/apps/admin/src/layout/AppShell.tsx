import { ReactNode, useCallback, useState } from 'react';
import { App, Layout } from 'antd';
import { useNavigate } from 'react-router-dom';
import { logout } from '@educycle/api';
import { queryClient } from '../query';
import { useSession } from '../store/session';
import { AdminLeftBar } from './LeftBar';
import { AdminTopBar } from './TopBar';

/**
 * 管理端骨架：左 bar（分组导航）+ 右 main（00 §4.1）。
 * 管理端以桌面为主，不做手机布局；平板可用（侧栏折叠）。
 */
export function AdminAppShell({ children }: { children: ReactNode }) {
  const navigate = useNavigate();
  const { message } = App.useApp();
  const [collapsed, setCollapsed] = useState(false);

  // 退出：logout 失败不阻塞 → 清 token / Query 缓存 / 会话 → 管理端登录页
  const doLogout = useCallback(async () => {
    const tokens = useSession.getState().tokens;
    try {
      await logout(tokens?.refreshToken);
    } catch {
      // 失败不阻塞
    }
    queryClient.clear();
    useSession.getState().reset();
    message.success('已退出登录');
    navigate('/admin/login', { replace: true });
  }, [navigate, message]);

  // 固定 100vh：侧栏菜单/主内容各自内部滚动，窗口变矮时不整体外溢
  return (
    <Layout style={{ height: '100vh' }}>
      <AdminLeftBar collapsed={collapsed} onCollapse={setCollapsed} onLogout={doLogout} />
      <Layout style={{ overflow: 'hidden' }}>
        <AdminTopBar />
        <Layout.Content
          style={{ padding: 20, background: '#f5f5f5', flex: 1, overflowY: 'auto', minHeight: 0 }}
        >
          {children}
        </Layout.Content>
      </Layout>
    </Layout>
  );
}
