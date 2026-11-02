import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Alert, App, Button, Drawer, Empty, Select, Space, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import { contactDemand, errorCode, listMyItems } from '@educycle/api';
import type { MyItem } from '@educycle/api';
import { formatCentsYuan } from '@educycle/shared';

/**
 * 求租沟通会话内“选择商品协商”：求租沟通会话无商品，选定一件自己的在租商品后
 * 升级/建立商品会话，后续在商品会话内发起约定。
 */
export function DemandDealDrawer({
  open,
  demand,
  onClose,
}: {
  open: boolean;
  demand: { id: string; title: string };
  onClose: () => void;
}) {
  const navigate = useNavigate();
  const { message } = App.useApp();
  const [itemId, setItemId] = useState<string | undefined>(undefined);

  const itemsQ = useQuery({
    queryKey: ['my-items', 'all', 100],
    queryFn: () => listMyItems('all', 0, 100),
    enabled: open,
  });

  const items: MyItem[] = useMemo(
    () =>
      (itemsQ.data?.items ?? []).filter(
        (i) => i.forRent && i.reviewStatus === 'APPROVED' && i.availability === 'AVAILABLE',
      ),
    [itemsQ.data],
  );

  useEffect(() => {
    if (!open) return;
    setItemId(undefined);
  }, [open]);

  const submitMut = useMutation({
    mutationFn: () => contactDemand(demand.id, { itemId: itemId! }),
    onSuccess: (res) => {
      message.success('已选择商品，进入商品会话协商');
      onClose();
      navigate(`/conversations/${res.conversationId}`);
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'DEMAND_NOT_ACTIVE') {
        message.warning(err instanceof Error ? err.message : '该求租已结束');
        onClose();
      } else if (code === 'ITEM_OCCUPIED' || code === 'ITEM_NOT_AVAILABLE') {
        message.error(err instanceof Error ? err.message : '商品当前不可出租');
        void itemsQ.refetch();
      } else {
        message.error(err instanceof Error ? err.message : '操作失败，请重试');
      }
    },
  });

  return (
    <Drawer
      title={`选择商品协商 · ${demand.title}`}
      open={open}
      onClose={onClose}
      width="100%"
      destroyOnClose
      footer={
        items.length > 0 ? (
          <Button
            type="primary"
            block
            size="large"
            disabled={!itemId || submitMut.isPending}
            loading={submitMut.isPending}
            onClick={() => submitMut.mutate()}
          >
            进入商品会话
          </Button>
        ) : null
      }
    >
      <Space direction="vertical" size={14} style={{ width: '100%' }}>
        <Alert
          type="info"
          showIcon
          message="选择一件你在租的商品作为交易对象；选定后进入商品会话，由双方发起并确认交易约定。"
        />
        {itemsQ.isLoading ? (
          <Typography.Text type="secondary">在租商品加载中…</Typography.Text>
        ) : items.length === 0 ? (
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description={
              <div>
                <div>你还没有可出租商品</div>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  需审核通过、启用出租且当前可租；也可以继续在当前会话聊天。
                </Typography.Text>
              </div>
            }
          >
            <Button type="primary" onClick={() => navigate('/my/items')}>
              去我的商品
            </Button>
          </Empty>
        ) : (
          <Select
            style={{ width: '100%' }}
            placeholder="选择在租且可用的商品"
            value={itemId}
            onChange={setItemId}
            options={items.map((i) => ({
              value: i.id,
              label: `${i.title} · ${formatCentsYuan(i.dailyRentCents ?? 0)}/天`,
            }))}
          />
        )}
      </Space>
    </Drawer>
  );
}
