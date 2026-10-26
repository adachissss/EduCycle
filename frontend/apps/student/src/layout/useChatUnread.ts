import { useQuery } from '@tanstack/react-query';
import { getChatUnreadCount } from '@educycle/api';
import { useSession } from '../store/session';

/**
 * 全局聊天未读（导航角标共享缓存，05 §5.3）：
 * - queryKey ['conversations','unread-count']，TopBar/LeftBar/移动抽屉同缓存，无重复请求；
 * - 页面可见时每 15s 刷新，隐藏时暂停（refetchInterval 回调按 document.hidden 裁决），
 *   恢复可见由 refetchOnWindowFocus 立即刷新；
 * - 已读上报后各页面失效 ['conversations'] 前缀缓存，本计数随之重取；
 * - 登出由 AppShell doLogout 的 queryClient.clear() 统一清理，避免切换账号串数。
 */
export function useChatUnread() {
  const status = useSession((s) => s.status);
  return useQuery({
    queryKey: ['conversations', 'unread-count'],
    queryFn: getChatUnreadCount,
    enabled: status === 'authenticated',
    staleTime: 10_000,
    refetchInterval: () => (document.hidden ? false : 15_000),
    refetchOnWindowFocus: true,
  });
}
