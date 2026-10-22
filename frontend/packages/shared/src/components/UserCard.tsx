import { Card, Space, Typography } from 'antd';
import { StarFilled } from '@ant-design/icons';
import type { ItemOwner } from '@educycle/api';
import { AvatarImage } from './FileImage';

/**
 * 物主卡片（04 §3.2）：头像、昵称、评价概览（09 未接入时 rating=null → “暂无评价”）。
 */
export function UserCard({
  owner,
  onViewReviews,
  onReport,
}: {
  owner: ItemOwner;
  onViewReviews?: (ownerId: string) => void;
  onReport?: (ownerId: string) => void;
}) {
  const rating = owner.rating;
  return (
    <Card size="small">
      <Space align="center" style={{ width: '100%', justifyContent: 'space-between' }}>
        <Space align="center" size={12}>
          <AvatarImage fileId={owner.avatarFileId} size={40} />
          <div>
            <div style={{ fontWeight: 600 }}>{owner.nickname}</div>
            <div style={{ fontSize: 12, color: '#8c8c8c' }}>
              {rating ? (
                <span>
                  <StarFilled style={{ color: '#faad14', fontSize: 12 }} /> {rating.avgScore}（{rating.count} 条评价）
                </span>
              ) : (
                '暂无评价'
              )}
            </div>
          </div>
        </Space>
        <Space size={12}>
          {rating && onViewReviews && (
            <Typography.Link onClick={() => onViewReviews(owner.id)}>
              查看评价
            </Typography.Link>
          )}
          {onReport && (
            <Typography.Link onClick={() => onReport(owner.id)}>
              举报
            </Typography.Link>
          )}
        </Space>
      </Space>
    </Card>
  );
}
