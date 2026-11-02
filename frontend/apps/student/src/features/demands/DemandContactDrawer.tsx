import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Alert, App, Button, Drawer, Input, Select, Space, Tag, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import { contactDemand, errorCode, listMyItems } from '@educycle/api';
import type { DemandSummary, MyItem } from '@educycle/api';
import { formatCentsYuan } from '@educycle/shared';

/**
 * 求租联系抽屉（08 §4）：任何认证用户都可直接联系求租者，先沟通。
 * 可选带上一件自己的在租商品（不要求同品类）；带商品时建立商品会话，后续可直接发起约定；
 * 不带商品时建立求租沟通会话，双方先聊，选定商品后再转到商品会话谈交易。
 */
export function DemandContactDrawer({
  open,
  demand,
  onClose,
}: {
  open: boolean;
  demand: DemandSummary;
  onClose: () => void;
}) {
  const navigate = useNavigate();
  const { message } = App.useApp();
  const [itemId, setItemId] = useState<string | undefined>(undefined);
  const [greeting, setGreeting] = useState('');

  const itemsQ = useQuery({
    queryKey: ['my-items', 'all', 100],
    queryFn: () => listMyItems('all', 0, 100),
    enabled: open,
  });

  const eligibleItems: MyItem[] = useMemo(() => {
    const list = (itemsQ.data?.items ?? []).filter(
      (i) => i.forRent && i.reviewStatus === 'APPROVED' && i.availability === 'AVAILABLE',
    );
    // 同品类优先展示，其余保留（不再限制品类）
    return [...list].sort((a, b) => {
      const sa = a.categoryId === demand.categoryId ? 0 : 1;
      const sb = b.categoryId === demand.categoryId ? 0 : 1;
      return sa - sb;
    });
  }, [itemsQ.data, demand.categoryId]);

  useEffect(() => {
    if (!open) return;
    setItemId(undefined);
    setGreeting('');
  }, [open]);

  const contactMut = useMutation({
    mutationFn: () =>
      contactDemand(demand.id, {
        ...(itemId ? { itemId } : {}),
        ...(greeting.trim() ? { message: greeting.trim() } : {}),
      }),
    onSuccess: (res) => {
      message.success('已建立会话，对方会收到通知');
      onClose();
      navigate(`/conversations/${res.conversationId}`);
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === 'VERIFICATION_REQUIRED') {
        message.warning('完成校园认证后即可联系求租者');
        onClose();
        navigate('/verification');
      } else if (code === 'DEMAND_NOT_ACTIVE') {
        message.warning(err instanceof Error ? err.message : '该求租已结束');
        onClose();
      } else if (code === 'ITEM_OCCUPIED' || code === 'ITEM_NOT_AVAILABLE') {
        message.error(err instanceof Error ? err.message : '商品当前不可出租');
        void itemsQ.refetch();
      } else {
        message.error(err instanceof Error ? err.message : '联系失败，请重试');
      }
    },
  });

  const selected = eligibleItems.find((i) => i.id === itemId);

  return (
    <Drawer
      title={`联系求租者 · ${demand.title}`}
      open={open}
      onClose={onClose}
      width="100%"
      destroyOnClose
      footer={
        <Button
          type="primary"
          block
          size="large"
          loading={contactMut.isPending}
          onClick={() => contactMut.mutate()}
        >
          联系 TA
        </Button>
      }
    >
      <Space direction="vertical" size={14} style={{ width: '100%' }}>
        <Alert
          type="info"
          showIcon
          message="可直接联系求租者沟通；如你有在租商品，建议顺手选择一件，后续在会话内协商交易约定。"
        />

        <div>
          <Typography.Text strong>带上商品（选填）</Typography.Text>
          {itemsQ.isLoading ? (
            <div style={{ marginTop: 6 }}>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                在租商品加载中…
              </Typography.Text>
            </div>
          ) : eligibleItems.length > 0 ? (
            <>
              <Select
                style={{ width: '100%', marginTop: 6 }}
                placeholder="不选也可以，先和对方聊聊"
                value={itemId}
                onChange={setItemId}
                allowClear
                options={eligibleItems.map((i) => ({
                  value: i.id,
                  label: `${i.title} · ${formatCentsYuan(i.dailyRentCents ?? 0)}/天${i.categoryId === demand.categoryId ? ' · 同品类' : ''}`,
                }))}
              />
              {selected && (
                <Space size={8} wrap style={{ marginTop: 6 }}>
                  <Tag color="geekblue" style={{ marginInlineEnd: 0 }}>
                    {selected.categoryName}
                  </Tag>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    {demand.startDate} ~ {demand.returnDate}
                  </Typography.Text>
                </Space>
              )}
            </>
          ) : (
            <div style={{ marginTop: 6 }}>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                你还没有可出租商品（需审核通过、启用出租且当前可租）。可以先联系沟通；达成交易前再准备商品即可。
              </Typography.Text>
              <div style={{ marginTop: 6 }}>
                <Button size="small" onClick={() => navigate('/my/items')}>
                  去我的商品
                </Button>
              </div>
            </div>
          )}
        </div>

        <div>
          <Typography.Text strong>招呼语（选填）</Typography.Text>
          <Input.TextArea
            style={{ marginTop: 6 }}
            rows={3}
            maxLength={500}
            showCount
            placeholder={`你好，我对你的求租「${demand.title}」感兴趣，方便聊聊吗？`}
            value={greeting}
            onChange={(e) => setGreeting(e.target.value)}
          />
        </div>
      </Space>
    </Drawer>
  );
}
