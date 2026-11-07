import { ReactNode, useCallback, useEffect, useState } from 'react';
import { Alert, App, Drawer, Layout, List, Result, Space, Typography } from 'antd';
import { useLocation, useNavigate } from 'react-router-dom';
import { logout } from '@educycle/api';
import { FeedbackBubble } from '@educycle/shared';
import { queryClient } from '../query';
import { useSession } from '../store/session';
import { LeftBar } from './LeftBar';
import { TopBar } from './TopBar';

/** 窄屏断点（00 §4.1：学生端 <768px 侧栏折叠为顶栏 + 抽屉）。 */
export function useIsMobile(): boolean {
  const [mobile, setMobile] = useState(window.matchMedia('(max-width: 767px)').matches);
  useEffect(() => {
    const mq = window.matchMedia('(max-width: 767px)');
    const handler = (e: MediaQueryListEvent) => setMobile(e.matches);
    mq.addEventListener('change', handler);
    return () => mq.removeEventListener('change', handler);
  }, []);
  return mobile;
}

/** DISABLED 时保留的只读路由（01 §3.4：我的订单、我的案件、消息）。 */
const READ_ONLY_PREFIXES = ['/orders', '/conversations', '/cases', '/notifications', '/profile'];

/**
 * 应用骨架：左 bar + 右 main（00 §4.1）。
 * - SUSPENDED：TopBar 下方常驻横幅（保留履约与申诉入口）；
 * - DISABLED：受限页替换 Main 默认内容，只读入口可进、其余菜单禁用。
 */
export function AppShell({ children }: { children: ReactNode }) {
  const navigate = useNavigate();
  const location = useLocation();
  const { message } = App.useApp();
  const isMobile = useIsMobile();
  const [collapsed, setCollapsed] = useState(false);
  const [drawerOpen, setDrawerOpen] = useState(false);

  const user = useSession((s) => s.user);
  const disabled = user?.accountStatus === 'DISABLED';
  const suspended = user?.accountStatus === 'SUSPENDED';

  const inReadOnlyArea = READ_ONLY_PREFIXES.some(
    (p) => location.pathname === p || location.pathname.startsWith(`${p}/`),
  );

  // 退出：logout 失败不阻塞 → 清 token / Query 缓存 / 会话 → 登录页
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
    navigate('/login', { replace: true });
  }, [navigate, message]);

  return (
    <Layout style={{ height: '100vh' }}>
      {!isMobile && (
        <LeftBar collapsed={collapsed} onCollapse={setCollapsed} disabled={disabled} onLogout={doLogout} />
      )}
      <Layout style={{ overflow: 'hidden' }}>
        <TopBar onOpenMenu={isMobile ? () => setDrawerOpen(true) : undefined} />
        {suspended && (
          <Alert
            type="warning"
            showIcon
            closable={false}
            style={{ margin: 12, marginBottom: 0 }}
            message="账号暂停中：新发布与下单受限，履约与申诉仍可用"
            action={<a onClick={() => navigate('/sanctions')}>查看处罚</a>}
          />
        )}
        <Layout.Content
          style={{
            padding: isMobile ? 12 : 24,
            background: '#f7f8fa',
            flex: 1,
            overflowY: 'auto',
            minHeight: 0,
          }}
        >
          {disabled && !inReadOnlyArea ? <DisabledAccountPanel /> : <>{children}</>}
        </Layout.Content>
      </Layout>
      <FeedbackBubble />
      {isMobile && (
        <Drawer
          open={drawerOpen}
          onClose={() => setDrawerOpen(false)}
          placement="left"
          width={240}
          closable={false}
          styles={{ body: { padding: 0 } }}
        >
          <LeftBar
            collapsed={false}
            onCollapse={() => {}}
            disabled={disabled}
            onClose={() => setDrawerOpen(false)}
            onLogout={() => {
              setDrawerOpen(false);
              void doLogout();
            }}
          />
        </Drawer>
      )}
    </Layout>
  );
}

/** 账号停用受限页：展示说明 + 只读入口（我的订单、我的案件、消息）。 */
function DisabledAccountPanel() {
  const navigate = useNavigate();
  const entries: Array<[string, string]> = [
    ['/orders', '我的订单'],
    ['/conversations', '消息'],
    ['/cases', '我的案件'],
  ];
  return (
    <div style={{ maxWidth: 560, margin: '48px auto' }}>
      <Result
        status="warning"
        title="账号已停用"
        subTitle="账号写操作已禁用，仍可查看历史记录并处理履约与申诉。如需恢复，请联系运营人员。"
        extra={
          <Space direction="vertical" style={{ width: '100%' }}>
            <List
              size="small"
              dataSource={entries}
              renderItem={([path, label]) => (
                <List.Item style={{ border: 'none', padding: 4 }} onClick={() => navigate(path)}>
                  <Typography.Link>{label}</Typography.Link>
                </List.Item>
              )}
            />
          </Space>
        }
      />
    </div>
  );
}
