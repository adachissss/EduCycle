import { QueryClient } from '@tanstack/react-query';

/**
 * 服务端状态（00 §8）：列表 staleTime 60s，详情进入即重取；
 * mutation 成功后按模块失效相关 key。
 */
export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 60_000,
      retry: 1,
      refetchOnWindowFocus: true,
    },
  },
});
