import { ReactNode, useCallback, useRef, useState } from 'react';
import { App, Input, Modal } from 'antd';

export interface ReasonModalOptions {
  title: string;
  content?: ReactNode;
  okText?: string;
  danger?: boolean;
  reasonLabel?: string;
}

export interface ReasonModalHandle {
  /** 打开必填原因弹窗；确定 resolve 原因文本，取消 resolve null。 */
  open: (opts: ReasonModalOptions) => Promise<string | null>;
  /** 页面渲染的弹窗节点。 */
  node: ReactNode;
}

/** 必填原因的操作确认弹窗（驳回、下架、隐藏、关单等）。 */
export function useReasonModal(): ReasonModalHandle {
  const { message } = App.useApp();
  const [open, setOpen] = useState(false);
  const [opts, setOpts] = useState<ReasonModalOptions>({ title: '' });
  const [reason, setReason] = useState('');
  const [confirmLoading, setConfirmLoading] = useState(false);
  const resolveRef = useRef<((value: string | null) => void) | null>(null);

  const openModal = useCallback(
    (o: ReasonModalOptions) => {
      return new Promise<string | null>((resolve) => {
        resolveRef.current = resolve;
        setOpts(o);
        setReason('');
        setConfirmLoading(false);
        setOpen(true);
      });
    },
    [],
  );

  const finish = (value: string | null) => {
    setOpen(false);
    resolveRef.current?.(value);
    resolveRef.current = null;
  };

  const handleOk = () => {
    if (!reason.trim()) {
      message.warning('请填写原因');
      return;
    }
    setConfirmLoading(true);
    finish(reason.trim());
  };

  const node = (
    <Modal
      title={opts.title}
      open={open}
      onOk={handleOk}
      onCancel={() => finish(null)}
      okText={opts.okText ?? '确定'}
      confirmLoading={confirmLoading}
      okButtonProps={{ danger: opts.danger }}
      destroyOnClose
    >
      {opts.content}
      <Input.TextArea
        rows={3}
        maxLength={255}
        showCount
        placeholder={opts.reasonLabel ?? '请输入原因（必填）'}
        value={reason}
        onChange={(e) => setReason(e.target.value)}
        style={{ marginTop: opts.content ? 12 : 0 }}
      />
    </Modal>
  );

  return { open: openModal, node };
}
