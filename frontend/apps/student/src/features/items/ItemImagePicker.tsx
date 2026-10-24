import { useState } from 'react';
import { App, Button, Spin, Tooltip, Upload, Typography } from 'antd';
import type { UploadProps } from 'antd';
import {
  DeleteOutlined,
  PlusOutlined,
  StepBackwardOutlined,
  StepForwardOutlined,
} from '@ant-design/icons';
import { uploadFile } from '@educycle/api';
import { compressImage, FileImage } from '@educycle/shared';

/** 方形格子边长（上传格与缩略图尺寸一致）。 */
const CELL = 92;

/**
 * 商品图片选择器（04 §3.3.3）：最多 9 张，首图为封面，支持删除与上下移重排。
 * 方形上传格：空态为虚线格，上传后展示等尺寸缩略图，删除/排序操作叠加在图上，
 * 卡片高度随内容增长，无图片时不留大块空白。value/onChange 对接 antd Form.Item。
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
        const res = await uploadFile(await compressImage(file as File), 'item_image');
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
      <div style={{ display: 'flex', flexWrap: 'wrap', gap: 10 }}>
        {list.map((fid, i) => (
          <div
            key={fid}
            style={{
              position: 'relative',
              width: CELL,
              height: CELL,
              borderRadius: 8,
              overflow: 'hidden',
              background: '#fafafa',
            }}
          >
            <FileImage fileId={fid} size={{ width: CELL, height: CELL }} />
            {i === 0 && (
              <span
                style={{
                  position: 'absolute',
                  top: 0,
                  left: 0,
                  background: 'rgba(212,56,13,0.85)',
                  color: '#fff',
                  borderRadius: '8px 0 8px 0',
                  padding: '0 6px',
                  lineHeight: '18px',
                  fontSize: 11,
                  zIndex: 1,
                }}
              >
                封面
              </span>
            )}
            <Tooltip title="删除">
              <Button
                type="text"
                size="small"
                danger
                icon={<DeleteOutlined />}
                onClick={() => remove(i)}
                style={{ position: 'absolute', top: 2, right: 2, background: 'rgba(255,255,255,0.9)', boxShadow: 'none', zIndex: 1 }}
              />
            </Tooltip>
            <div
              style={{
                position: 'absolute',
                left: 0,
                right: 0,
                bottom: 0,
                display: 'flex',
                background: 'rgba(0,0,0,0.45)',
              }}
            >
              <Tooltip title="上移">
                <Button
                  type="text"
                  size="small"
                  icon={<StepBackwardOutlined />}
                  disabled={i === 0}
                  onClick={() => move(i, -1)}
                  style={{ flex: 1, color: '#fff', background: 'transparent', boxShadow: 'none' }}
                />
              </Tooltip>
              <Tooltip title="下移">
                <Button
                  type="text"
                  size="small"
                  icon={<StepForwardOutlined />}
                  disabled={i === list.length - 1}
                  onClick={() => move(i, 1)}
                  style={{ flex: 1, color: '#fff', background: 'transparent', boxShadow: 'none' }}
                />
              </Tooltip>
            </div>
          </div>
        ))}
        {list.length < 9 && (
          <Upload {...uploadProps}>
            <div
              style={{
                width: CELL,
                height: CELL,
                border: '1px dashed #d9d9d9',
                borderRadius: 8,
                background: '#fafafa',
                display: 'flex',
                flexDirection: 'column',
                alignItems: 'center',
                justifyContent: 'center',
                gap: 4,
                color: '#8c8c8c',
                cursor: uploading ? 'not-allowed' : 'pointer',
              }}
            >
              {uploading ? <Spin size="small" /> : <PlusOutlined />}
              <span style={{ fontSize: 12 }}>上传</span>
            </div>
          </Upload>
        )}
      </div>
      <div style={{ marginTop: 8 }}>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          用于商品展示，最多 9 张，首图为封面；缩略图底部箭头可调整顺序。
        </Typography.Text>
      </div>
    </div>
  );
}
