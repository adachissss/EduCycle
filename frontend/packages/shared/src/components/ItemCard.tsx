import { Fragment } from 'react';
import { Card, Typography } from 'antd';
import { FileImageOutlined } from '@ant-design/icons';
import type { ItemSummary } from '@educycle/api';
import { CONDITION_GRADE_META, ITEM_AVAILABILITY_META } from '../domain';
import { formatCentsYuan } from '../format';
import { StatusTag } from './StatusTag';
import { useFileUrl } from './FileImage';

/**
 * 价格行：出售 ¥x ｜ 日租 ¥y/天（按启用情况并排）。
 * 每个价格项为不可拆分单元（nowrap），整体宽度不足时作为整体换行，
 * 避免「日租 ¥15.00/」断行后只剩「天」的碎片换行。
 */
export function ItemPriceText({
  item,
}: {
  item: Pick<ItemSummary, 'forSale' | 'salePriceCents' | 'forRent' | 'dailyRentCents'>;
}) {
  const parts: string[] = [];
  if (item.forSale) parts.push(`出售 ${formatCentsYuan(item.salePriceCents)}`);
  if (item.forRent) parts.push(`日租 ${formatCentsYuan(item.dailyRentCents)}/天`);
  return (
    <span
      style={{
        display: 'inline-flex',
        flexWrap: 'wrap',
        alignItems: 'baseline',
        rowGap: 2,
        color: '#d4380d',
        fontSize: 14,
        fontWeight: 600,
      }}
    >
      {parts.length === 0 ? (
        '—'
      ) : (
        parts.map((p, i) => (
          <Fragment key={p}>
            {i > 0 && <span style={{ whiteSpace: 'nowrap' }}> ｜ </span>}
            <span style={{ whiteSpace: 'nowrap' }}>{p}</span>
          </Fragment>
        ))
      )}
    </span>
  );
}

/**
 * 商品卡片（00 §9 公共组件，03 首页 / 04 列表共用）：
 * 首图、标题（两行截断）、成色标签、价格行、物主昵称、可用状态标签。
 * compact：表单内预览用紧凑尺寸（小图区、紧内边距）。
 */
export function ItemCard({
  item,
  onClick,
  compact = false,
}: {
  item: ItemSummary;
  onClick?: () => void;
  compact?: boolean;
}) {
  const { url, error } = useFileUrl(item.images[0] ?? null);
  return (
    <Card size="small" hoverable onClick={onClick} styles={{ body: { padding: 0 } }}>
      {/* 图片区：统一 4:3 比例（同列卡片一致，不固定像素），等比例完整展示（contain + 居中），
          留白由容器浅色背景承接，不裁切图片 */}
      <div
        style={{
          aspectRatio: '4 / 3',
          background: '#fafafa',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          overflow: 'hidden',
        }}
      >
        {url ? (
          <img
            src={url}
            alt={item.title}
            loading="lazy"
            style={{ width: '100%', height: '100%', objectFit: 'contain', display: 'block' }}
          />
        ) : (
          <span style={{ color: '#bfbfbf', fontSize: 12 }}>
            <FileImageOutlined style={{ fontSize: 20, marginRight: 6 }} />
            {error ? '图片加载失败' : '暂无图片'}
          </span>
        )}
      </div>
      <div style={{ padding: compact ? '6px 10px 8px' : '8px 12px 10px' }}>
        <Typography.Paragraph ellipsis={{ rows: 2 }} style={{ marginBottom: 4, minHeight: 40, fontSize: 14 }}>
          {item.title}
        </Typography.Paragraph>
        {/* 窄屏下价格整体换行到成色标签下方（上下排列），宽屏保持并排 */}
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            flexWrap: 'wrap',
            gap: '4px 6px',
            marginBottom: compact ? 4 : 6,
          }}
        >
          {/* 成色未填时中性占位，避免预览默认显示「几乎全新」 */}
          <StatusTag value={item.conditionGrade} meta={CONDITION_GRADE_META} fallback={item.conditionGrade ? undefined : '未选择'} />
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
