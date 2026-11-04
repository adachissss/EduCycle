import { useQuery } from '@tanstack/react-query';
import { Badge, Layout, Popover, Space, Switch, Tooltip, Typography } from 'antd';
import { BellOutlined, MenuOutlined, MessageOutlined, SettingOutlined } from '@ant-design/icons';
import { useLocation, useNavigate } from 'react-router-dom';
import { getUnreadCount } from '@educycle/api';
import { AvatarImage } from '@educycle/shared';
import { useSession } from '../store/session';
import { useChatUnread } from './useChatUnread';
import { useChatReminder } from './useChatReminder';

const TITLES: Array<[string, string]> = [
  ['/tickets', '反馈与工单'],
  ['/home', '首页'],
  ['/items/new', '发布商品'],
  ['/items', '商品市场'],
  ['/demands/new', '发布求租'],
  ['/demands', '求租墙'],
  ['/my/items', '我的商品'],
  ['/my/demands', '我的求租'],
  ['/orders', '我的订单'],
  ['/conversations', '消息'],
  ['/notifications', '通知中心'],
  ['/cases', '我的案件'],
  ['/sanctions', '我的处罚'],
  ['/profile', '我的资料'],
  ['/verification', '校园认证'],
];

function pageTitle(pathname: string): string {
  // 编辑路由 /items/:id/edit 无静态表项，单独映射
  if (/^\/items\/[^/]+\/edit$/.test(pathname)) return '编辑商品';
  const hit = TITLES.filter(([p]) => pathname === p || pathname.startsWith(`${p}/`)).sort(
    (a, b) => b[0].length - a[0].length,
  )[0];
  return hit?.[1] ?? '校循环AI';
}

/** 顶部栏：（窄屏汉堡）页标题 … 未读角标、用户入口。 */
export function TopBar({ onOpenMenu }: { onOpenMenu?: () => void }) {
  const navigate = useNavigate();
  const location = useLocation();
  const user = useSession((s) => s.user);
  const status = useSession((s) => s.status);

  // 通知未读数：已登录 30s 轮询（00 §8）；通知中心页以页面数据为准，停用独立轮询（05 §3.3）
  const onNotificationsPage = location.pathname === '/notifications';
  const unread = useQuery({
    queryKey: ['notifications', 'unread-count'],
    queryFn: getUnreadCount,
    enabled: status === 'authenticated',
    refetchInterval: onNotificationsPage ? false : 30_000,
  });
  // 聊天未读：15s 轮询（可见时），与侧栏/移动抽屉共享缓存（05 §5.3）
  const chatUnread = useChatUnread();
  // 聊天新消息提醒（04 §2.3）：站内弹窗 + 标题闪烁；设置入口在本栏
  const { settings: reminder, setSettings: setReminder } = useChatReminder();

  return (
    <Layout.Header
      style={{
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'space-between',
        padding: '0 16px',
        background: '#fff',
        borderBottom: '1px solid #f0f0f0',
        height: 56,
        position: 'sticky',
        top: 0,
        zIndex: 10,
      }}
    >
      <Space size={12}>
        {onOpenMenu ? <MenuOutlined style={{ fontSize: 18, cursor: 'pointer' }} onClick={onOpenMenu} /> : null}
        <Typography.Text strong style={{ fontSize: 16 }}>
          {pageTitle(location.pathname)}
        </Typography.Text>
      </Space>
      <Space size={16}>
        <Tooltip title="消息">
          <Badge count={chatUnread.data?.count ?? 0} size="small" overflowCount={99}>
            <MessageOutlined style={{ fontSize: 18, cursor: 'pointer' }} onClick={() => navigate('/conversations')} />
          </Badge>
        </Tooltip>
        <Tooltip title="通知">
          <Badge count={unread.data?.count ?? 0} size="small" overflowCount={99}>
            <BellOutlined style={{ fontSize: 18, cursor: 'pointer' }} onClick={() => navigate('/notifications')} />
          </Badge>
        </Tooltip>
        <Popover
          trigger="click"
          placement="bottomRight"
          title="新消息提醒"
          content={
            <Space direction="vertical" size={10} style={{ minWidth: 180 }}>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 24 }}>
                <span style={{ fontSize: 13 }}>站内弹窗</span>
                <Switch
                  size="small"
                  checked={reminder.popup}
                  onChange={(v) => setReminder({ popup: v })}
                />
              </div>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 24 }}>
                <span style={{ fontSize: 13, color: reminder.popup ? undefined : '#bfbfbf' }}>提示音</span>
                <Switch
                  size="small"
                  checked={reminder.sound}
                  disabled={!reminder.popup}
                  onChange={(v) => setReminder({ sound: v })}
                />
              </div>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                仅提醒聊天新消息；默认弹窗开、声音关。
              </Typography.Text>
            </Space>
          }
        >
          <Tooltip title="提醒设置">
            <SettingOutlined style={{ fontSize: 18, cursor: 'pointer' }} />
          </Tooltip>
        </Popover>
        <span
          style={{ cursor: 'pointer', display: 'flex', alignItems: 'center', gap: 8 }}
          onClick={() => navigate('/profile')}
        >
          <AvatarImage fileId={user?.avatarFileId} size={32} />
          <Typography.Text>{user?.nickname ?? '…'}</Typography.Text>
        </span>
      </Space>
    </Layout.Header>
  );
}
