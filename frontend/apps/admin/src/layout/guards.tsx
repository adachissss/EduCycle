import { ReactNode, useEffect } from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import { FullScreenLoading } from '@educycle/shared';
import { useSession } from '../store/session';

/**
 * 管理端守卫（00 §5.3）：
 * RequireAuth：无 token → 管理端登录页（带回跳）；
 * RequireAdmin：role ∉ {REVIEWER, ADMIN} → 登录页并提示“请使用后台账号登录”。
 */
export function RequireAuth({ children }: { children: ReactNode }) {
  const status = useSession((s) => s.status);
  const location = useLocation();

  useEffect(() => {
    if (status === 'loading') void useSession.getState().loadInitial();
  }, [status]);

  if (status === 'loading') return <FullScreenLoading />;
  if (status !== 'authenticated') {
    return <Navigate to="/admin/login" replace state={{ from: location.pathname + location.search }} />;
  }
  return <>{children}</>;
}

export function RequireAdmin({ children }: { children: ReactNode }) {
  const user = useSession((s) => s.user);
  // user 未加载（/me 失败）时放行，接口 403 兜底
  if (user && user.role === 'STUDENT') {
    return <Navigate to="/admin/login" replace state={{ reason: 'student' }} />;
  }
  return <>{children}</>;
}
