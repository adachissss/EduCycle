import { PlusOutlined } from '@ant-design/icons';
import { Button, message, Upload, UploadFile, UploadProps } from 'antd';
import { useEffect, useState } from 'react';
import type { FilePurpose } from '@educycle/api';
import { uploadFile } from '@educycle/api';
import { compressImage } from '../image';

interface FileUploadProps {
  purpose: FilePurpose;
  /** 已上传的 fileId 列表（编辑态回填）。 */
  value?: string[];
  onChange?: (fileIds: string[]) => void;
  maxCount?: number;
  maxMB?: number;
  accept?: string;
  /** 图片用 picture-card 缩略图，非图片用文本列表。 */
  image?: boolean;
  /** 图片文件上传前按统一规则压缩（商品照片、头像等场景）。 */
  compress?: boolean;
  tip?: string;
  /** 上传中或上传失败时，表单等待处理完成再提交。 */
  onBusyChange?: (busy: boolean) => void;
}

/** 内部条目：response 用对象承载 fileId——antd 会对字符串 response 自动 JSON.parse，
 * 纯字符串 fileId（如 "9"）会被解析成数字，导致表单值类型漂移。 */
type Entry = UploadFile & { response?: { fileId: string } };

/**
 * 鉴权文件上传（POST /files，multipart file + purpose）。
 * 成功返回 fileId 列表给表单；失败保留条目可重试。
 */
export function FileUpload({
  purpose,
  value = [],
  onChange,
  maxCount = 1,
  maxMB = 5,
  accept,
  image = true,
  compress = false,
  tip,
  onBusyChange,
}: FileUploadProps) {
  const [list, setList] = useState<Entry[]>([]);

  // 挂载时回填已上传文件（仅初始化一次）
  useEffect(() => {
    if (value.length > 0) {
      setList(
        value.map((id) => ({
          uid: `existing-${id}`,
          name: `文件 ${id}`,
          status: 'done',
          response: { fileId: id },
        })),
      );
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const syncIds = (entries: Entry[]) => {
    const ids = entries.filter((e) => e.response?.fileId).map((e) => e.response!.fileId);
    onChange?.(ids);
  };

  const customRequest: UploadProps['customRequest'] = async ({ file, onSuccess, onError }) => {
    try {
      let target = file as File;
      if (compress && target.type.startsWith('image/')) {
        target = await compressImage(target);
        if (target.size > maxMB * 1024 * 1024) {
          throw new Error(`压缩后文件大小仍超过 ${maxMB}MB`);
        }
      }
      const res = await uploadFile(target, purpose);
      // 传对象避开 antd 对字符串 response 的 JSON.parse（fileId 必须保持 string）
      onSuccess?.({ fileId: res.fileId });
    } catch (err) {
      onError?.(err as Error);
    }
  };

  return (
    <div>
      <Upload
        listType={image ? 'picture-card' : 'text'}
        fileList={list}
        accept={accept}
        maxCount={maxCount}
        customRequest={customRequest}
        beforeUpload={(file) => {
          // 开启压缩的图片在上传前统一预处理，大小在压缩后校验
          if (compress && file.type.startsWith('image/')) return true;
          if (file.size > maxMB * 1024 * 1024) {
            message.error(`文件大小不能超过 ${maxMB}MB`);
            return Upload.LIST_IGNORE;
          }
          return true;
        }}
        onChange={({ fileList: next }) => {
          setList(next as Entry[]);
          syncIds(next as Entry[]);
          onBusyChange?.(next.some(e => e.status === 'uploading' || e.status === 'error'));
        }}
      >
        {list.length >= maxCount ? null : (
          image ? (
            <div>
              <PlusOutlined />
              <div style={{ marginTop: 4 }}>上传</div>
            </div>
          ) : (
            <Button icon={<PlusOutlined />}>上传文件</Button>
          )
        )}
      </Upload>
      {tip ? <div style={{ marginTop: 8, color: '#8c8c8c', fontSize: 12 }}>{tip}</div> : null}
    </div>
  );
}
