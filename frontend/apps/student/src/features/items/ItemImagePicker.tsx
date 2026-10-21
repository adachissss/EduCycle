import { useState } from 'react';
import { App, Button, Space, Spin, Tooltip, Upload, Typography } from 'antd';
import type { UploadProps } from 'antd';
import {
  DeleteOutlined,
  PlusOutlined,
  StepBackwardOutlined,
  StepForwardOutlined,
} from '@ant-design/icons';
import { uploadFile } from '@educycle/api';
import { FileImage } from '@educycle/shared';

/**
 * 商品图片选择器（04 §3.3.3）：最多 9 张，首图为封面，支持删除与上下移重排。
 * value/onChange 对接 antd Form.Item。
 */
export function ItemImagePicker({ value, onChange }: { value?: string[]; onChange?: (ids: string[]) => void }) {
  const { message } = App.useApp();
  const [uploading, setUploading] = useState(false);
  const list = value ?? [];

  const set = (ids: string[]) => onChange?.(ids);
  const remove = (i: number) => set(list.filter((_, idx) => idx !== i));
  const move = (i: number, dir: -1 | 1) => {
    const j = i + dir;
    if (j < 0 || j >= list.length) return;
    const next = [...list];
    [next[i], next[j]] = [next[j], next[i]];
    set(next);
  };

  const uploadProps: UploadProps = {
    accept: 'image/*',
    multiple: true,
    showUploadList: false,
    disabled: uploading,
    customRequest: async ({ file, onSuccess, onError }) => {
      setUploading(true);
      try {
        const res = await uploadFile(file as File, 'item_image');
        if (list.length >= 9) {
          message.warning('最多 9 张图片，本次未添加');
          return;
        }
        set([...list, res.fileId]);
        onSuccess?.(res);
      } catch (e) {
        message.error(e instanceof Error ? e.message : '上传失败');
        onError?.(e as Error);
      } finally {
        setUploading(false);
      }
    },
  };

  return (
    <div>
      <Space wrap align="start" size={[12, 12]}>
        {list.map((fid, i) => (
          <div key={fid} style={{ position: 'relative', width: 96 }}>
            {i === 0 && (
              <span
                style={{
                  position: 'absolute',
                  top: 0,
                  left: 0,
                  background: 'rgba(212,56,13,0.85)',
                  color: '#fff',
                  borderRadius: '6px 0 6px 0',
                  padding: '0 6px',
                  lineHeight: '18px',
                  fontSize: 11,
                  zIndex: 1,
                }}
              >
                封面
              </span>
            )}
            <FileImage fileId={fid} size={{ width: 96, height: 96 }} />
            <div style={{ display: 'flex', justifyContent: 'space-between', marginTop: 4 }}>
              <Tooltip title="上移">
                <Button type="text" size="small" icon={<StepBackwardOutlined />} disabled={i === 0} onClick={() => move(i, -1)} />
              </Tooltip>
              <Tooltip title="下移">
                <Button
                  type="text"
                  size="small"
                  icon={<StepForwardOutlined />}
                  disabled={i === list.length - 1}
                  onClick={() => move(i, 1)}
                />
              </Tooltip>
              <Tooltip title="删除">
                <Button type="text" size="small" danger icon={<DeleteOutlined />} onClick={() => remove(i)} />
              </Tooltip>
            </div>
          </div>
        ))}
        {list.length < 9 && (
          <Upload {...uploadProps}>
            <Button icon={uploading ? <Spin size="small" /> : <PlusOutlined />} disabled={uploading}>
              上传图片
            </Button>
          </Upload>
        )}
      </Space>
      <div style={{ marginTop: 8 }}>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          最多 9 张，首图为封面；可上移/下移调整顺序。
        </Typography.Text>
      </div>
    </div>
  );
}
