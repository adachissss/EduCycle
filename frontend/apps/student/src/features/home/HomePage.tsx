import { useQuery } from '@tanstack/react-query';
import { Alert, Card, Col, Row, Space, Typography } from 'antd';
import { RightOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { getCurrentNotice } from '@educycle/api';
import { AUTH_STATUS_META, StatusTag } from '@educycle/shared';
import { useSession } from '../../store/session';

/**
 * 学生首页（03 模块的基线版）：公告横幅 + 认证状态提示 + 常用入口。
 * 商品/求租列表在 03 模块补全；本模块保证“注册 → 登录 → 去认证”主路径可用。
 */
export function HomePage() {
  const navigate = useNavigate();
  const user = useSession((s) => s.user);

  // 当前公告（失败不阻塞页面）
  const notice = useQuery({ queryKey: ['notices', 'current'], queryFn: getCurrentNotice, retry: 0 });

  const entries: Array<{ key: string; label: string; desc: string }> = [
    { key: '/items', label: '商品市场', desc: '浏览在售 / 在租商品' },
    { key: '/demands', label: '求租墙', desc: '查看与发布求租需求' },
    { key: '/orders', label: '我的订单', desc: '待响应订单与履约进度' },
    { key: '/conversations', label: '消息', desc: '商品咨询与订单会话' },
    { key: '/my/items', label: '我的商品', desc: '草稿、审核与上下架管理' },
    { key: '/verification', label: '校园认证', desc: '完成认证后可发布与下单' },
  ];

  return (
    <div style={{ maxWidth: 960, margin: '0 auto' }}>
      <Card size="small" style={{ marginBottom: 16 }}>
        <Space align="center">
          <Typography.Text strong style={{ fontSize: 16 }}>
            你好，{user?.nickname ?? '同学'}
          </Typography.Text>
          <StatusTag value={user?.authStatus ?? 'UNVERIFIED'} meta={AUTH_STATUS_META} />
        </Space>
      </Card>

      {notice.data && (
        <Alert
          type="info"
          showIcon
          closable
          style={{ marginBottom: 16 }}
          message={notice.data.title}
          description={notice.data.content}
        />
      )}

      {user && user.authStatus !== 'VERIFIED' && (
        <Alert
          type={user.authStatus === 'REJECTED' ? 'error' : 'warning'}
          showIcon
          style={{ marginBottom: 16 }}
          message={
            user.authStatus === 'PENDING'
              ? '校园认证审核中，审核结果将通过通知提醒'
              : user.authStatus === 'REJECTED'
                ? '校园认证被驳回，请查看原因并重新提交'
                : '你还未完成校园认证，完成认证后即可发布商品、发布求租和下单'
          }
          action={
            <a onClick={() => navigate('/verification')}>
              {user.authStatus === 'PENDING' ? '查看进度' : '去认证'} <RightOutlined />
            </a>
          }
        />
      )}

      <Row gutter={[12, 12]}>
        {entries.map((e) => (
          <Col xs={12} sm={8} key={e.key}>
            <Card
              size="small"
              hoverable
              onClick={() => navigate(e.key)}
              style={{ height: '100%' }}
            >
              <div style={{ fontSize: 15, fontWeight: 600, marginBottom: 4 }}>{e.label}</div>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                {e.desc}
              </Typography.Text>
            </Card>
          </Col>
        ))}
      </Row>
    </div>
  );
}
