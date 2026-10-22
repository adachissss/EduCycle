import { DownloadOutlined, FilePdfOutlined, PlayCircleOutlined } from '@ant-design/icons';
import { Button, Image as AntImage, Spin, Typography } from 'antd';
import { useFileUrl } from './FileImage';

/** 单个证据（按 blob 类型渲染：图片/视频/PDF/其他下载）。 */
function EvidenceItem({ fileId, name }: { fileId: string; name: string }) {
  const { url, error, type } = useFileUrl(fileId);

  if (error) {
    return (
      <div style={{ width: 96, textAlign: 'center' }}>
        <div style={{ width: 96, height: 96, borderRadius: 8, background: '#fff2f0', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
          <Typography.Text type="danger" style={{ fontSize: 12 }}>
            加载失败
          </Typography.Text>
        </div>
        <Typography.Text type="secondary" ellipsis style={{ fontSize: 12, display: 'block', maxWidth: 96 }}>
          {name}
        </Typography.Text>
      </div>
    );
  }

  if (!url) {
    return (
      <div style={{ width: 96, textAlign: 'center' }}>
        <div style={{ width: 96, height: 96, borderRadius: 8, background: '#fafafa', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
          <Spin size="small" />
        </div>
        <Typography.Text type="secondary" ellipsis style={{ fontSize: 12, display: 'block', maxWidth: 96 }}>
          {name}
        </Typography.Text>
      </div>
    );
  }

  const isImage = (type ?? '').startsWith('image/');
  const isVideo = (type ?? '').startsWith('video/');
  const isPdf = type === 'application/pdf' || /\.pdf(\?|$)/i.test(fileId);

  if (isImage) {
    return (
      <div style={{ width: 96 }}>
        <AntImage width={96} height={96} src={url} style={{ objectFit: 'cover', borderRadius: 8 }} />
        <Typography.Text type="secondary" ellipsis style={{ fontSize: 12, display: 'block', maxWidth: 96 }}>
          {name}
        </Typography.Text>
      </div>
    );
  }

  if (isVideo) {
    return (
      <div style={{ width: 96 }}>
        <video src={url} controls preload="metadata" style={{ width: 96, height: 96, objectFit: 'cover', borderRadius: 8, background: '#000' }} />
        <Typography.Text type="secondary" ellipsis style={{ fontSize: 12, display: 'block', maxWidth: 96 }}>
          {name}
        </Typography.Text>
      </div>
    );
  }

  return (
    <div style={{ width: 96, display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 4 }}>
      <div style={{ width: 96, height: 96, borderRadius: 8, background: '#fafafa', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
        <FilePdfOutlined style={{ fontSize: 36, color: '#cf1322' }} />
      </div>
      <Typography.Text type="secondary" ellipsis style={{ fontSize: 12, maxWidth: 96 }}>
        {name}
      </Typography.Text>
      <Button
        size="small"
        icon={<DownloadOutlined />}
        href={url}
        download={name}
      >
        下载
      </Button>
    </div>
  );
}

/**
 * 证据文件列表（08）：按 blob 类型渲染（图片预览/视频/PDF 下载）。
 * 列表数据不含原始文件名，以 `namePrefix-n` 命名。
 */
export function EvidenceList({ fileIds, namePrefix = '证据' }: { fileIds: string[]; namePrefix?: string }) {
  if (fileIds.length === 0) return null;
  return (
    <div style={{ display: 'flex', flexWrap: 'wrap', gap: 10 }}>
      {fileIds.map((id, i) => (
        <EvidenceItem key={id} fileId={id} name={`${namePrefix}-${i + 1}`} />
      ))}
    </div>
  );
}
