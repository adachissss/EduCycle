import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Alert, App, Button, Drawer, Empty, Input, Select, Space, Tag, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import { contactDemand, errorCode, listMyItems } from '@educycle/api';
import type { DemandSummary, MyItem } from '@educycle/api';
import { formatCentsYuan } from '@educycle/shared';

/**
 * 求租反向联系抽屉（08 §4）：物主选择一件自己在该需求品类下的在租可用商品，建立商品会话。
 * 空态：没有可租商品时提示并给出“去发布商品”入口。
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

  const candidates: MyItem[] = useMemo(
    () =>
      (itemsQ.data?.items ?? []).filter(
        (i) =>
          i.categoryId === demand.categoryId &&
          i.forRent &&
          i.reviewStatus === 'APPROVED' &&
          i.availability === 'AVAILABLE',
      ),
    [itemsQ.data, demand.categoryId],
  );

  useEffect(() => {
    if (!open) return;
    setItemId(candidates.length === 1 ? candidates[0].id : undefined);
    setGreeting('');
  }, [open, candidates]);

  const contactMut = useMutation({
    mutationFn: () =>
      contactDemand(demand.id, {
        itemId: itemId!,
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

  const selected = candidates.find((i) => i.id === itemId);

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
          disabled={!itemId || contactMut.isPending}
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
          message="选择一件你在租的商品发起联系，建立会话后由双方在会话内协商交易约定。"
        />

        {itemsQ.isLoading ? (
          <Typography.Text type="secondary">在租商品加载中…</Typography.Text>
        ) : candidates.length === 0 ? (
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description={
              <div>
                <div>你还没有在租商品</div>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  发布并审核通过后，即可用它在求租墙联系求租者。
                </Typography.Text>
              </div>
            }
          >
            <Button type="primary" onClick={() => navigate('/items/new')}>
              去发布商品
            </Button>
          </Empty>
        ) : (
          <>
            <div>
              <Typography.Text strong>选择商品（{demand.categoryName}）</Typography.Text>
              <Select
                style={{ width: '100%', marginTop: 6 }}
                placeholder="选择在租且可用的商品"
                value={itemId}
                onChange={setItemId}
                options={candidates.map((i) => ({
                  value: i.id,
                  label: `${i.title} · ${formatCentsYuan(i.dailyRentCents ?? 0)}/天`,
                }))}
              />
            </div>

            {selected && (
              <Space size={8} wrap>
                <Tag color="geekblue" style={{ marginInlineEnd: 0 }}>
                  日租 {formatCentsYuan(selected.dailyRentCents ?? 0)}
                </Tag>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  {demand.startDate} ~ {demand.returnDate}
                </Typography.Text>
              </Space>
            )}

            <div>
              <Typography.Text strong>招呼语（选填）</Typography.Text>
              <Input.TextArea
                style={{ marginTop: 6 }}
                rows={3}
                maxLength={500}
                showCount
                placeholder={`你好，这件商品可以租给你，方便在 ${demand.startDate} 前后来取吗？`}
                value={greeting}
                onChange={(e) => setGreeting(e.target.value)}
              />
            </div>
          </>
        )}
      </Space>
    </Drawer>
  );
}
