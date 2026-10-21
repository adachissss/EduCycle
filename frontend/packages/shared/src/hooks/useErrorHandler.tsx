import { useCallback } from 'react';
import { App, Button } from 'antd';
import { useNavigate } from 'react-router-dom';
import { isApiError } from '@educycle/api';

export interface ErrorEntries {
  /** 403 VERIFICATION_REQUIRED → “去认证”入口。 */
  verificationPath?: string;
  /** 403 SANCTION_BLOCKED → “查看处罚”入口。 */
  sanctionsPath?: string;
}

/**
 * 全局错误分支（00 §6.3）：页面 catch 后统一 handleApiError(err)。
 * 401 刷新失败已由 API 层处理（清会话回登录页）；404 由页面级空状态处理。
 */
export function useErrorHandler(entries: ErrorEntries): (err: unknown) => void {
  const { message, notification } = App.useApp();
  const navigate = useNavigate();

  return useCallback(
    (err: unknown) => {
      if (!isApiError(err)) {
        message.error('网络异常，请重试');
        return;
      }
      const e = err;
      switch (e.code) {
        case 'VERIFICATION_REQUIRED':
          if (entries.verificationPath) {
            notification.warning({
              message: '需先完成校园认证',
              description: e.message,
              btn: (
                <Button type="link" style={{ padding: 0 }} onClick={() => navigate(entries.verificationPath!)}>
                  去认证
                </Button>
              ),
            });
          } else {
            message.warning(e.message);
          }
          break;
        case 'SANCTION_BLOCKED':
          if (entries.sanctionsPath) {
            notification.warning({
              message: '当前处罚限制该操作',
              description: e.message,
              btn: (
                <Button type="link" style={{ padding: 0 }} onClick={() => navigate(entries.sanctionsPath!)}>
                  查看处罚
                </Button>
              ),
            });
          } else {
            message.warning(e.message);
          }
          break;
        case 'FORBIDDEN':
          message.warning('无权限执行该操作');
          break;
        case 'RATE_LIMITED':
        case 'AI_TASK_LIMIT':
          message.warning(e.message);
          break;
        case 'INTERNAL_ERROR':
          message.error(e.traceId ? `${e.message}（traceId: ${e.traceId}）` : e.message, 4);
          break;
        default:
          message.error(e.message || '请求失败');
      }
    },
    [entries, message, notification, navigate],
  );
}
