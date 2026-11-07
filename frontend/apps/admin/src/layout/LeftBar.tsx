import { ReactNode } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { Layout, Menu, Space, Tooltip, Typography } from 'antd';
import {
  AppstoreOutlined,
  AuditOutlined,
  BankOutlined,
  BarChartOutlined,
  BellOutlined,
  ClockCircleOutlined,
  CommentOutlined,
  DashboardOutlined,
  ExperimentOutlined,
  EnvironmentOutlined,
  FileTextOutlined,
  HistoryOutlined,
  LogoutOutlined,
  MessageOutlined,
  SafetyOutlined,
  SettingOutlined,
  ShopOutlined,
  StarOutlined,
  StopOutlined,
  TeamOutlined,
  UserSwitchOutlined,
} from '@ant-design/icons';
import type { Role } from '@educycle/api';
import { AvatarImage, ROLE_META, StatusTag } from '@educycle/shared';
import { APP_TITLE } from '../config';
import { useSession } from '../store/session';

export interface AdminMenuItem {
  key: string;
  label: string;
  icon: ReactNode;
  /** 可见角色（缺省为全部后台角色）。 */
  roles?: Role[];
}

export interface AdminMenuGroup {
  group: string;
  items: AdminMenuItem[];
}

/** 管理端菜单（00 §4.3）：按角色过滤生成。 */
export const ADMIN_MENU_GROUPS: AdminMenuGroup[] = [
  {
    group: '工作台',
    items: [{ key: '/admin', label: '工作台', icon: <DashboardOutlined /> }],
  },
  {
    group: '审核',
    items: [
      { key: '/admin/verifications', label: '认证审核', icon: <SafetyOutlined /> },
      { key: '/admin/items', label: '商品审核', icon: <AppstoreOutlined /> },
      { key: '/admin/demands', label: '求租审核', icon: <FileTextOutlined /> },
    ],
  },
  {
    group: '交易',
    items: [
      { key: '/admin/orders', label: '订单监控', icon: <ClockCircleOutlined /> },
      { key: '/admin/conversations', label: '会话监管', icon: <MessageOutlined /> },
    ],
  },
  {
    group: '治理',
    items: [
      { key: '/admin/cases', label: '案件处理', icon: <AuditOutlined /> },
      { key: '/admin/sanctions', label: '处罚管理', icon: <StopOutlined /> },
      { key: '/admin/appeals', label: '申诉复核', icon: <HistoryOutlined /> },
      { key: '/admin/reviews', label: '评价治理', icon: <StarOutlined /> },
    ],
  },
  {
    group: '财务',
    items: [
      { key: '/admin/ledger/funds', label: '款项台账', icon: <BankOutlined />, roles: ['ADMIN'] },
      { key: '/admin/ledger/service', label: '服务台账', icon: <BankOutlined />, roles: ['ADMIN'] },
    ],
  },
  {
    group: '运营',
    items: [
      { key: '/admin/reports', label: '运营统计', icon: <BarChartOutlined />, roles: ['ADMIN'] },
      { key: '/admin/ai-tasks', label: 'AI 任务监控', icon: <ExperimentOutlined />, roles: ['ADMIN'] },
    ],
  },
  {
    group: '平台',
    items: [
      { key: '/admin/users', label: '用户管理', icon: <TeamOutlined />, roles: ['ADMIN'] },
      { key: '/admin/categories', label: '品类配置', icon: <SettingOutlined />, roles: ['ADMIN'] },
      { key: '/admin/platform/meeting-places', label: '面交点', icon: <EnvironmentOutlined />, roles: ['ADMIN'] },
      { key: '/admin/platform/notices', label: '公告管理', icon: <BellOutlined />, roles: ['ADMIN'] },
      { key: '/admin/audit-logs', label: '审计日志', icon: <HistoryOutlined />, roles: ['ADMIN'] },
      { key: '/admin/tickets', label: '反馈工单', icon: <BellOutlined />, roles: ['ADMIN'] },
      { key: '/admin/feedback', label: '用户反馈', icon: <CommentOutlined />, roles: ['ADMIN'] },
    ],
  },
];

/** 按当前路径计算选中菜单（最长前缀匹配）。 */
export function selectedKey(pathname: string): string {
  const keys = ADMIN_MENU_GROUPS.flatMap((g) => g.items.map((i) => i.key));
  const hit = keys
    .filter((k) => pathname === k || pathname.startsWith(`${k}/`))
    .sort((a, b) => b.length - a.length)[0];
  return hit ?? '/admin';
}

interface LeftBarProps {
  collapsed: boolean;
  onCollapse: (collapsed: boolean) => void;
  onLogout: () => void;
}

/** 管理端侧边导航：分组菜单（按角色过滤）+ 底部用户卡。 */
export function AdminLeftBar({ collapsed, onCollapse, onLogout }: LeftBarProps) {
  const navigate = useNavigate();
  const location = useLocation();
  const user = useSession((s) => s.user);
  const role = user?.role;

  const items = ADMIN_MENU_GROUPS.map((g) => {
    const visible = g.items.filter((i) => !i.roles || (role && i.roles.includes(role)));
    if (visible.length === 0) return null;
    return {
      type: 'group' as const,
      key: g.group,
      label: g.group,
      children: visible.map((i) => ({ key: i.key, icon: i.icon, label: i.label })),
    };
  }).filter(Boolean);

  return (
    <Layout.Sider
      width={232}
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
          {!collapsed && <span style={{ fontSize: 15 }}>{APP_TITLE}</span>}
        </div>
        <Menu
          mode="inline"
          selectedKeys={[selectedKey(location.pathname)]}
          items={items}
          onClick={({ key }) => navigate(key)}
          style={{ borderRight: 0, paddingTop: 4, flex: 1, overflowY: 'auto' }}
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
            // 窄栏（64px）横排放不下「头像+退出」，改纵向居中；昵称/角色收进头像 tooltip
            <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 6 }}>
              <Tooltip title={`${user?.nickname ?? '—'}（${ROLE_META[role ?? 'STUDENT']?.label ?? role}）`}>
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
                <Typography.Text ellipsis style={{ display: 'block', maxWidth: 110 }}>
                  {user?.nickname ?? '—'}
                </Typography.Text>
                <StatusTag value={role ?? 'STUDENT'} meta={ROLE_META} />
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
