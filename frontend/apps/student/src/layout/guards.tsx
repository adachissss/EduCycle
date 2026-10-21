import { ReactNode, useEffect } from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import { FullScreenLoading } from '@educycle/shared';
import { useSession } from '../store/session';

/**
 * 登录守卫（00 §5.3）：
 * - 无 token → 登录页（记录来源路径，登录后回跳）；
 * - 有 token 但 /me 未完成 → 等待加载。
 */
export function RequireAuth({ children }: { children: ReactNode }) {
  const status = useSession((s) => s.status);
  const location = useLocation();

  useEffect(() => {
    if (status === 'loading') void useSession.getState().loadInitial();
  }, [status]);

  if (status === 'loading') return <FullScreenLoading />;
  if (status !== 'authenticated') {
    return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  }
  return <>{children}</>;
}
