import { Layout, Space, Tooltip, Typography } from 'antd';
import { BellOutlined } from '@ant-design/icons';
import { useLocation, useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { Badge } from 'antd';
import { getUnreadCount } from '@educycle/api';
import { AvatarImage } from '@educycle/shared';
import { useSession } from '../store/session';

const TITLES: Array<[string, string]> = [
  ['/admin/tickets', '反馈工单'],
  ['/admin/verifications', '认证审核'],
  ['/admin/users', '用户管理'],
  ['/admin/items', '商品审核'],
  ['/admin/orders', '订单监控'],
  ['/admin/categories', '品类配置'],
  ['/admin/demands', '求租审核'],
  ['/admin/orders', '订单监控'],
  ['/admin/conversations', '会话监管'],
  ['/admin/cases', '案件处理'],
  ['/admin/sanctions', '处罚管理'],
  ['/admin/appeals', '申诉复核'],
  ['/admin/reviews', '评价治理'],
  ['/admin/ledger/funds', '款项台账'],
  ['/admin/ledger/service', '服务台账'],
  ['/admin/reports', '运营统计'],
  ['/admin/ai-tasks', 'AI 任务监控'],
  ['/admin/platform/meeting-places', '面交点'],
  ['/admin/platform/notices', '公告管理'],
  ['/admin/audit-logs', '审计日志'],
];

function pageTitle(pathname: string): string {
  const hit = TITLES.filter(([p]) => pathname === p || pathname.startsWith(`${p}/`)).sort(
    (a, b) => b[0].length - a[0].length,
  )[0];
  return hit?.[1] ?? '工作台';
}

/** 管理端顶部栏：页标题 + 通知角标 + 用户入口。 */
export function AdminTopBar() {
  const navigate = useNavigate();
  const location = useLocation();
  const user = useSession((s) => s.user);
  const status = useSession((s) => s.status);

  const unread = useQuery({
    queryKey: ['notifications', 'unread-count'],
    queryFn: getUnreadCount,
    enabled: status === 'authenticated',
    refetchInterval: 30_000,
    retry: 0,
  });

  return (
    <Layout.Header
      style={{
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'space-between',
        padding: '0 20px',
        background: '#fff',
        borderBottom: '1px solid #f0f0f0',
        height: 56,
      }}
    >
      <Typography.Text strong style={{ fontSize: 16 }}>
        {pageTitle(location.pathname)}
      </Typography.Text>
      <Space size={16}>
        <Tooltip title="通知">
          <Badge count={unread.data?.count ?? 0} size="small">
            <BellOutlined style={{ fontSize: 18, cursor: 'pointer' }} />
          </Badge>
        </Tooltip>
        <Space size={8} style={{ cursor: 'default' }}>
          <AvatarImage fileId={user?.avatarFileId} size={32} />
          <Typography.Text>{user?.nickname ?? '—'}</Typography.Text>
        </Space>
      </Space>
    </Layout.Header>
  );
}
