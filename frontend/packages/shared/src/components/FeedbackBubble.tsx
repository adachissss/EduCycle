import { useEffect, useRef, useState, type PointerEvent as ReactPointerEvent } from 'react';
import { App, Button, Drawer, Form, Input, Radio, Space, Typography } from 'antd';
import { MessageOutlined } from '@ant-design/icons';
import { submitFeedback, type FeedbackCategory } from '@educycle/api';
import { FEEDBACK_CATEGORY_META } from '../domain';
import { useErrorHandler } from '../hooks/useErrorHandler';

interface FeedbackForm {
  category: FeedbackCategory;
  content: string;
}

interface Position {
  x: number;
  y: number;
}

const SIZE = 48;
const MARGIN = 8;
const DEFAULT_GAP_X = 24;
/** 默认位置抬高，避开聊天页右下角的发送按钮与输入区。 */
const DEFAULT_GAP_Y = 160;
const DRAG_THRESHOLD = 5;
const STORAGE_KEY = 'educycle.feedback.bubble.position';

function clampPosition(pos: Position): Position {
  const maxX = Math.max(MARGIN, window.innerWidth - SIZE - MARGIN);
  const maxY = Math.max(MARGIN, window.innerHeight - SIZE - MARGIN);
  return {
    x: Math.min(Math.max(pos.x, MARGIN), maxX),
    y: Math.min(Math.max(pos.y, MARGIN), maxY),
  };
}

function defaultPosition(): Position {
  return {
    x: window.innerWidth - SIZE - DEFAULT_GAP_X,
    y: window.innerHeight - SIZE - DEFAULT_GAP_Y,
  };
}

function loadPosition(): Position {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) {
      const saved = JSON.parse(raw) as Partial<Position>;
      if (typeof saved.x === 'number' && typeof saved.y === 'number') {
        return clampPosition({ x: saved.x, y: saved.y });
      }
    }
  } catch {
    /* 损坏的本地记录忽略，回到默认位置 */
  }
  return defaultPosition();
}

interface DragState {
  pointerId: number;
  startX: number;
  startY: number;
  originX: number;
  originY: number;
  moved: boolean;
}

/**
 * 快捷匿名反馈气泡：可拖动的常驻入口，抽屉内填写「类型 + 内容」。
 * 请求仍要求登录，但服务端不保存提交者身份，隐私说明随表单展示。
 * 拖动只改变位置并记忆到本地；位移小于阈值视为点击，打开抽屉。
 */
export function FeedbackBubble() {
  const { message } = App.useApp();
  const handleError = useErrorHandler({});
  const [open, setOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [position, setPosition] = useState<Position>(loadPosition);
  const [dragging, setDragging] = useState(false);
  const [form] = Form.useForm<FeedbackForm>();
  const drag = useRef<DragState | null>(null);
  const justDragged = useRef(false);
  const positionRef = useRef(position);

  useEffect(() => {
    const onResize = () => setPosition((current) => clampPosition(current));
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, []);

  const close = () => {
    if (!submitting) setOpen(false);
  };

  const submit = async () => {
    let values: FeedbackForm;
    try {
      values = await form.validateFields();
    } catch {
      return;
    }
    setSubmitting(true);
    try {
      await submitFeedback(values);
      message.success('反馈已提交，感谢你的建议');
      form.resetFields();
      setOpen(false);
    } catch (err) {
      handleError(err);
    } finally {
      setSubmitting(false);
    }
  };

  const onPointerDown = (event: ReactPointerEvent<HTMLButtonElement>) => {
    if (event.pointerType === 'mouse' && event.button !== 0) return;
    event.currentTarget.setPointerCapture(event.pointerId);
    drag.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startY: event.clientY,
      originX: position.x,
      originY: position.y,
      moved: false,
    };
  };

  const onPointerMove = (event: ReactPointerEvent<HTMLButtonElement>) => {
    const state = drag.current;
    if (!state || state.pointerId !== event.pointerId) return;
    const dx = event.clientX - state.startX;
    const dy = event.clientY - state.startY;
    if (!state.moved && Math.hypot(dx, dy) < DRAG_THRESHOLD) return;
    state.moved = true;
    setDragging(true);
    const next = clampPosition({ x: state.originX + dx, y: state.originY + dy });
    positionRef.current = next;
    setPosition(next);
  };

  const endDrag = (event: ReactPointerEvent<HTMLButtonElement>) => {
    const state = drag.current;
    if (!state || state.pointerId !== event.pointerId) return;
    drag.current = null;
    setDragging(false);
    if (event.currentTarget.hasPointerCapture(event.pointerId)) {
      event.currentTarget.releasePointerCapture(event.pointerId);
    }
    if (!state.moved) return;
    // 拖动结束立即跟随的 click 不应打开抽屉
    justDragged.current = true;
    window.setTimeout(() => {
      justDragged.current = false;
    }, 0);
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(positionRef.current));
    } catch {
      /* 隐私模式下写入失败不影响使用 */
    }
  };

  const onClick = () => {
    if (justDragged.current) return;
    setOpen(true);
  };

  return (
    <>
      <button
        type="button"
        aria-label="意见反馈，可拖动"
        title="意见反馈（可拖动）"
        onClick={onClick}
        onPointerDown={onPointerDown}
        onPointerMove={onPointerMove}
        onPointerUp={endDrag}
        onPointerCancel={endDrag}
        style={{
          position: 'fixed',
          left: position.x,
          top: position.y,
          width: SIZE,
          height: SIZE,
          zIndex: 100,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: 0,
          border: 'none',
          borderRadius: '50%',
          background: '#1677ff',
          color: '#fff',
          fontSize: 20,
          boxShadow: dragging
            ? '0 10px 24px rgba(0, 0, 0, 0.28)'
            : '0 6px 16px rgba(0, 0, 0, 0.2)',
          cursor: dragging ? 'grabbing' : 'grab',
          touchAction: 'none',
          userSelect: 'none',
          transition: dragging ? 'none' : 'box-shadow 0.2s',
        }}
      >
        <MessageOutlined />
      </button>
      <Drawer
        title="意见反馈"
        open={open}
        onClose={close}
        width="min(380px, 100vw)"
        maskClosable={!submitting}
        footer={
          <Space style={{ display: 'flex', justifyContent: 'flex-end', width: '100%' }}>
            <Button onClick={close} disabled={submitting}>
              取消
            </Button>
            <Button type="primary" loading={submitting} onClick={() => void submit()}>
              提交
            </Button>
          </Space>
        }
      >
        <Typography.Paragraph type="secondary" style={{ marginTop: 0 }}>
          反馈不会记录你的账号信息，管理员看到的内容不含提交者。
        </Typography.Paragraph>
        <Form form={form} layout="vertical" initialValues={{ category: 'BUG' }}>
          <Form.Item name="category" label="类型" rules={[{ required: true }]}>
            <Radio.Group
              optionType="button"
              buttonStyle="solid"
              options={(Object.keys(FEEDBACK_CATEGORY_META) as FeedbackCategory[]).map((value) => ({
                value,
                label: FEEDBACK_CATEGORY_META[value].label,
              }))}
            />
          </Form.Item>
          <Form.Item
            name="content"
            label="内容"
            rules={[
              { required: true, whitespace: true, message: '请填写反馈内容' },
              { max: 1000, message: '最多 1000 字' },
            ]}
          >
            <Input.TextArea rows={6} maxLength={1000} showCount placeholder="描述遇到的问题或你的建议…" />
          </Form.Item>
        </Form>
      </Drawer>
    </>
  );
}
