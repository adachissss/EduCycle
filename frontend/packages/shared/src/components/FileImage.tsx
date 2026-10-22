import { useEffect, useState } from 'react';
import { Avatar, Image, Spin } from 'antd';
import { FileImageOutlined, UserOutlined } from '@ant-design/icons';
import { getFileBlob } from '@educycle/api';

/**
 * 鉴权 blob 的 object URL 生命周期管理：
 * fileId 变化重新获取，组件卸载或替换时 revoke。
 */
export function useFileUrl(fileId: string | null | undefined): { url: string | null; error: boolean; type: string | null } {
  const [state, setState] = useState<{ url: string | null; error: boolean; type: string | null }>({
    url: null,
    error: false,
    type: null,
  });

  useEffect(() => {
    if (!fileId) {
      setState({ url: null, error: false, type: null });
      return;
    }
    let alive = true;
    let objectUrl: string | null = null;
    getFileBlob(fileId)
      .then((blob) => {
        if (!alive) return;
        objectUrl = URL.createObjectURL(blob);
        setState({ url: objectUrl, error: false, type: blob.type || null });
      })
      .catch(() => {
        if (alive) setState({ url: null, error: true, type: null });
      });
    return () => {
      alive = false;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [fileId]);

  return state;
}

function Placeholder({ icon }: { icon?: React.ReactNode }) {
  return (
    <div
      style={{
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        width: 96,
        height: 96,
        background: '#fafafa',
        border: '1px dashed #d9d9d9',
        borderRadius: 8,
        color: '#bfbfbf',
      }}
    >
      {icon ?? <FileImageOutlined style={{ fontSize: 28 }} />}
    </div>
  );
}

/** 鉴权图片预览：点击放大（antd Image lightbox）。 */
export function FileImage({
  fileId,
  alt,
  width = 96,
  height = 96,
  size,
}: {
  fileId: string | null | undefined;
  alt?: string;
  width?: number;
  height?: number;
  /** 自适应容器宽高（不固定像素时）。 */
  size?: { width?: number; height?: number };
}) {
  const { url, error } = useFileUrl(fileId);
  if (!fileId) return <Placeholder />;
  if (error) return <Placeholder icon={<span>图片加载失败</span>} />;
  if (!url)
    return (
      <div style={{ width: size?.width ?? width, height: size?.height ?? height }}>
        <Spin size="small" />
      </div>
    );
  return (
    <Image
      src={url}
      alt={alt}
      width={size?.width ?? width}
      height={size?.height ?? height}
      style={{ objectFit: 'cover', display: 'block' }}
    />
  );
}

/** 头像：无头像显示默认占位。 */
export function AvatarImage({ fileId, size = 40 }: { fileId: string | null | undefined; size?: number }) {
  const { url } = useFileUrl(fileId);
  if (url) return <Avatar size={size} src={url} />;
  return <Avatar size={size} icon={<UserOutlined />} />;
}
