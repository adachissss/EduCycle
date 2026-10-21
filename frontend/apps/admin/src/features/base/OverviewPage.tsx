import { useQuery } from '@tanstack/react-query';
import { Card, Col, Modal, Row, Space, Statistic, Typography } from 'antd';
import { RightOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { getAdminOverview, getCurrentNotice, type AdminOverview, type ApiError } from '@educycle/api';
import { ErrorState, PageHeader } from '@educycle/shared';

/**
 * 管理端工作台（02 §3.1）：
 * 概览计数卡片（点击进入对应列表并携带默认筛选）+ 当前公告条。
 * 各卡片接口失败仅该区块显示错误态，互不阻塞。
 */
export function OverviewPage() {
  const navigate = useNavigate();

  const overview = useQuery<AdminOverview, ApiError>({ queryKey: ['admin', 'overview'], queryFn: getAdminOverview, retry: 0 });
  const notice = useQuery({ queryKey: ['notices', 'current'], queryFn: getCurrentNotice, retry: 0 });

  const cards: Array<{ label: string; field: keyof AdminOverview; to: string; hint?: string }> = [
    { label: '待审认证', field: 'pendingVerifications', to: '/admin/verifications', hint: 'status=PENDING' },
    { label: '待审商品', field: 'pendingItems', to: '/admin/items', hint: 'reviewStatus=PENDING' },
    { label: '待审求租', field: 'pendingDemands', to: '/admin/demands', hint: 'status=PENDING' },
    { label: '开放案件', field: 'openCases', to: '/admin/cases', hint: 'status=OPEN' },
    { label: '待复核申诉', field: 'pendingAppeals', to: '/admin/appeals', hint: 'status=PENDING' },
    { label: '超时待响应订单', field: 'overduePendingOrders', to: '/admin/orders', hint: 'stage=PENDING_RESPONSE' },
    { label: '24h 新订单', field: 'newOrders24h', to: '/admin/orders' },
    { label: '有效商品', field: 'activeItems', to: '/admin/items' },
  ];

  const openNotice = () => {
    if (!notice.data) return;
    Modal.info({
      title: notice.data.title,
      content: <Typography.Paragraph style={{ whiteSpace: 'pre-wrap', maxHeight: 480, overflow: 'auto' }}>{notice.data.content}</Typography.Paragraph>,
      width: 560,
      okText: '关闭',
    });
  };

  return (
    <div>
      <PageHeader
        title="工作台"
        extra={
          notice.data ? (
            <Space size={4}>
              <Typography.Link onClick={openNotice}>
                公告：{notice.data.title} <RightOutlined />
              </Typography.Link>
            </Space>
          ) : undefined
        }
      />

      {overview.isError ? (
        <ErrorState
          message={overview.error?.message ?? '概览加载失败'}
          traceId={overview.error?.traceId}
          onRetry={() => void overview.refetch()}
        />
      ) : (
        <Row gutter={[12, 12]}>
          {cards.map((c) => (
            <Col xs={12} sm={12} md={6} key={c.field}>
              <Card
                size="small"
                hoverable
                style={{ height: '100%' }}
                onClick={() => navigate(c.to, { state: { defaultFilter: c.hint } })}
              >
                <Statistic
                  title={c.label}
                  value={overview.data ? (overview.data[c.field] as number) : '—'}
                  valueStyle={{ fontSize: 26, color: c.field === 'overduePendingOrders' && overview.data && overview.data[c.field] ? '#ff4d4f' : undefined }}
                />
              </Card>
            </Col>
          ))}
        </Row>
      )}
    </div>
  );
}
