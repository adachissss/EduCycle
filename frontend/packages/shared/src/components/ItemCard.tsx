import { Card, Image, Typography } from 'antd';
import { FileImageOutlined } from '@ant-design/icons';
import type { ItemSummary } from '@educycle/api';
import { CONDITION_GRADE_META, ITEM_AVAILABILITY_META } from '../domain';
import { formatCentsYuan } from '../format';
import { StatusTag } from './StatusTag';
import { useFileUrl } from './FileImage';

/** 价格行：出售 ¥x ｜ 日租 ¥y/天（按启用情况并排）。 */
export function ItemPriceText({
  item,
}: {
  item: Pick<ItemSummary, 'forSale' | 'salePriceCents' | 'forRent' | 'dailyRentCents'>;
}) {
  const parts: string[] = [];
  if (item.forSale) parts.push(`出售 ${formatCentsYuan(item.salePriceCents)}`);
  if (item.forRent) parts.push(`日租 ${formatCentsYuan(item.dailyRentCents)}/天`);
  return (
    <Typography.Text strong style={{ color: '#d4380d', fontSize: 14 }}>
      {parts.join(' ｜ ') || '—'}
    </Typography.Text>
  );
}

/**
 * 商品卡片（00 §9 公共组件，03 首页 / 04 列表共用）：
 * 首图、标题（两行截断）、成色标签、价格行、物主昵称、可用状态标签。
 */
export function ItemCard({ item, onClick }: { item: ItemSummary; onClick?: () => void }) {
  const { url, error } = useFileUrl(item.images[0] ?? null);
  return (
    <Card size="small" hoverable onClick={onClick} styles={{ body: { padding: 0 } }}>
      <div
        style={{
          height: 150,
          background: '#fafafa',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          overflow: 'hidden',
        }}
      >
        {url ? (
          <Image src={url} alt={item.title} width="100%" height={150} style={{ objectFit: 'cover' }} preview={false} />
        ) : (
          <span style={{ color: '#bfbfbf', fontSize: 12 }}>
            <FileImageOutlined style={{ fontSize: 20, marginRight: 6 }} />
            {error ? '图片加载失败' : '暂无图片'}
          </span>
        )}
      </div>
      <div style={{ padding: '8px 12px 10px' }}>
        <Typography.Paragraph ellipsis={{ rows: 2 }} style={{ marginBottom: 4, minHeight: 40, fontSize: 14 }}>
          {item.title}
        </Typography.Paragraph>
        <div style={{ display: 'flex', alignItems: 'center', gap: 6, marginBottom: 6 }}>
          <StatusTag value={item.conditionGrade} meta={CONDITION_GRADE_META} />
          <ItemPriceText item={item} />
        </div>
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
          <Typography.Text type="secondary" ellipsis style={{ fontSize: 12, maxWidth: 110 }}>
            {item.owner.nickname}
          </Typography.Text>
          <StatusTag value={item.availability} meta={ITEM_AVAILABILITY_META} />
        </div>
      </div>
    </Card>
  );
}
