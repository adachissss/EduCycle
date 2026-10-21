import { useEffect } from 'react';
import { Navigate, Outlet, Route, Routes } from 'react-router-dom';
import { bindSession } from '@educycle/api';
import { AppShell } from './layout/AppShell';
import { RequireAuth } from './layout/guards';
import { queryClient } from './query';
import { useSession } from './store/session';
import { LoginPage } from './features/account/LoginPage';
import { RegisterPage } from './features/account/RegisterPage';
import { RecoveryPage } from './features/account/RecoveryPage';
import { ProfilePage } from './features/account/ProfilePage';
import { VerificationPage } from './features/account/VerificationPage';
import { HomePage } from './features/home/HomePage';
import { PlaceholderPage } from './pages/PlaceholderPage';

/**
 * 路由（00 §5.1）：公开路由 login/register/recovery；
 * 私有路由 RequireAuth 守卫 + AppShell（左 bar + 右 main）。
 */
export default function App() {
  useEffect(() => {
    // 注入会话桥：token 存取 + 刷新失败清会话回登录页（00 §6.2）
    bindSession({
      getTokens: () => useSession.getState().tokens,
      setTokens: (t) => useSession.getState().setTokens(t),
      onSessionExpired: () => {
        queryClient.clear();
        useSession.getState().reset();
        if (window.location.pathname !== '/login') {
          window.history.replaceState(null, '', '/login');
        }
      },
    });
    void useSession.getState().loadInitial();
  }, []);

  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/register" element={<RegisterPage />} />
      <Route path="/recovery" element={<RecoveryPage />} />
      <Route
        element={
          <RequireAuth>
            <AppShell>
              <Outlet />
            </AppShell>
          </RequireAuth>
        }
      >
        <Route path="/home" element={<HomePage />} />
        <Route path="/profile" element={<ProfilePage />} />
        <Route path="/verification" element={<VerificationPage />} />
        <Route path="/*" element={<PlaceholderPage />} />
      </Route>
      <Route path="*" element={<Navigate to="/home" replace />} />
    </Routes>
  );
}
