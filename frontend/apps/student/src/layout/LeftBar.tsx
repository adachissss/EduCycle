import { ReactNode } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { Layout, Menu, Space, Tooltip, Typography } from 'antd';
import {
  ApartmentOutlined,
  AppstoreOutlined,
  ClockCircleOutlined,
  EditOutlined,
  HomeOutlined,
  LogoutOutlined,
  MessageOutlined,
  SafetyOutlined,
  ShopOutlined,
  StopOutlined,
  UserOutlined,
} from '@ant-design/icons';
import { APP_TITLE } from '../config';
import { useSession } from '../store/session';
import { AUTH_STATUS_META, AvatarImage, StatusTag } from '@educycle/shared';

export interface StudentMenuItem {
  key: string;
  label: string;
  icon: ReactNode;
  /** 账号停用（DISABLED）时仍可用的只读入口。 */
  readOnly?: boolean;
}

/** 学生端 LeftBar 菜单（00 §4.2）；校园认证不设一级菜单。 */
export const STUDENT_MENU: StudentMenuItem[] = [
  { key: '/home', label: '首页', icon: <HomeOutlined /> },
  { key: '/items', label: '商品市场', icon: <ShopOutlined /> },
  { key: '/demands', label: '求租墙', icon: <ApartmentOutlined /> },
  { key: '/my/items', label: '我的商品', icon: <AppstoreOutlined /> },
  { key: '/my/demands', label: '我的求租', icon: <EditOutlined /> },
  { key: '/orders', label: '我的订单', icon: <ClockCircleOutlined />, readOnly: true },
  { key: '/conversations', label: '消息', icon: <MessageOutlined />, readOnly: true },
  { key: '/cases', label: '我的案件', icon: <SafetyOutlined />, readOnly: true },
  { key: '/sanctions', label: '我的处罚', icon: <StopOutlined /> },
  { key: '/profile', label: '我的资料', icon: <UserOutlined />, readOnly: true },
];

/** 按当前路径计算选中菜单（最长前缀匹配）。 */
export function selectedKey(pathname: string): string {
  const hit = STUDENT_MENU.map((m) => m.key)
    .filter((k) => pathname === k || pathname.startsWith(`${k}/`))
    .sort((a, b) => b.length - a.length)[0];
  return hit ?? '/home';
}

interface LeftBarProps {
  collapsed: boolean;
  onCollapse: (collapsed: boolean) => void;
  /** 账号停用：非只读菜单禁用（tooltip“账号已停用”）。 */
  disabled: boolean;
  onLogout: () => void;
}

/** 侧边导航：顶部产品名、中部菜单、底部用户卡（头像/昵称/认证状态/退出）。 */
export function LeftBar({ collapsed, onCollapse, disabled, onLogout }: LeftBarProps) {
  const navigate = useNavigate();
  const location = useLocation();
  const user = useSession((s) => s.user);

  const items = STUDENT_MENU.map((m) => ({
    key: m.key,
    icon: m.icon,
    label: m.label,
    disabled: disabled && !m.readOnly,
    title: disabled && !m.readOnly ? '账号已停用' : undefined,
  }));

  return (
    <Layout.Sider
      width={220}
      collapsible
      collapsed={collapsed}
      onCollapse={onCollapse}
      collapsedWidth={64}
      theme="light"
      style={{ borderRight: '1px solid #f0f0f0' }}
    >
      {/* flex 三段式：标题固定 / 菜单可滚动 / 用户卡固定底部，短窗口下菜单列表内部滚动 */}
      <div style={{ height: '100%', display: 'flex', flexDirection: 'column' }}>
        <div
          style={{
            height: 56,
            flexShrink: 0,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            gap: 8,
            fontWeight: 600,
          }}
        >
          <ShopOutlined style={{ fontSize: 20, color: '#1677ff' }} />
          {!collapsed && <span style={{ fontSize: 16 }}>{APP_TITLE}</span>}
        </div>
        <Menu
          mode="inline"
          selectedKeys={[selectedKey(location.pathname)]}
          items={items}
          onClick={({ key }) => navigate(key)}
          style={{ borderRight: 0, flex: 1, overflowY: 'auto' }}
        />
        <div
          style={{
            flexShrink: 0,
            padding: 12,
            borderTop: '1px solid #f0f0f0',
            background: '#fff',
          }}
        >
          {collapsed ? (
            // 折叠窄栏（64px）：头像与退出纵向居中，避免横排溢出被裁切
            <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 6 }}>
              <Tooltip title={`${user?.nickname ?? '—'} · ${AUTH_STATUS_META[user?.authStatus ?? 'UNVERIFIED'].label}`}>
                <AvatarImage fileId={user?.avatarFileId} size={36} />
              </Tooltip>
              <Tooltip title="退出登录">
                <LogoutOutlined style={{ cursor: 'pointer', color: '#8c8c8c' }} onClick={onLogout} />
              </Tooltip>
            </div>
          ) : (
            <Space align="center" style={{ width: '100%' }}>
              <AvatarImage fileId={user?.avatarFileId} size={36} />
              <div style={{ flex: 1, minWidth: 0 }}>
                <Typography.Text ellipsis style={{ display: 'block', maxWidth: 104 }}>
                  {user?.nickname ?? '—'}
                </Typography.Text>
                <StatusTag value={user?.authStatus ?? 'UNVERIFIED'} meta={AUTH_STATUS_META} />
              </div>
              <Tooltip title="退出登录">
                <LogoutOutlined style={{ cursor: 'pointer', color: '#8c8c8c' }} onClick={onLogout} />
              </Tooltip>
            </Space>
          )}
        </div>
      </div>
    </Layout.Sider>
  );
}
