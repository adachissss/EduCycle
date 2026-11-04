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
import { ConversationsPage } from './features/messaging/ConversationsPage';
import { ConversationDetailPage } from './features/messaging/ConversationDetailPage';
import { NotificationsPage } from './features/messaging/NotificationsPage';
import { ItemsPage } from './features/items/ItemsPage';
import { ItemDetailPage } from './features/items/ItemDetailPage';
import { ItemFormPage } from './features/items/ItemFormPage';
import { MyItemsPage } from './features/myitems/MyItemsPage';
import { DemandWallPage } from './features/demands/DemandWallPage';
import { DemandFormPage } from './features/demands/DemandFormPage';
import { DemandDetailPage } from './features/demands/DemandDetailPage';
import { DemandMatchesPage } from './features/demands/DemandMatchesPage';
import { MyDemandsPage } from './features/demands/MyDemandsPage';
import { OrdersPage } from './features/orders/OrdersPage';
import { OrderDetailPage } from './features/orders/OrderDetailPage';
import { HandoverPage } from './features/orders/HandoverPage';
import { MyCasesPage } from './features/governance/MyCasesPage';
import { CaseDetailPage } from './features/governance/CaseDetailPage';
import { SanctionsPage } from './features/governance/SanctionsPage';
import { UserHomePage } from './features/users/UserHomePage';
import { UserReviewsPage } from './features/users/UserReviewsPage';
import { PlaceholderPage } from './pages/PlaceholderPage';
import { TicketsPage } from './features/tickets/TicketsPage';
import { NewTicketPage } from './features/tickets/NewTicketPage';
import { TicketDetailPage } from './features/tickets/TicketDetailPage';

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
      isLive: () => useSession.getState().live,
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
        {/* 根路径显式重定向：静态路由优先于布局内 /* 兜底，否则 / 渲染占位页 */}
        <Route path="/" element={<Navigate to="/home" replace />} />
        <Route path="/home" element={<HomePage />} />
        <Route path="/profile" element={<ProfilePage />} />
        <Route path="/tickets" element={<TicketsPage />} />
        <Route path="/tickets/new" element={<NewTicketPage />} />
        <Route path="/tickets/:id" element={<TicketDetailPage />} />
        <Route path="/verification" element={<VerificationPage />} />
        {/* 04 商品目录（/items/new 必须先于 /items/:id 匹配） */}
        <Route path="/items" element={<ItemsPage />} />
        <Route path="/items/new" element={<ItemFormPage />} />
        <Route path="/items/:id" element={<ItemDetailPage />} />
        <Route path="/items/:id/edit" element={<ItemFormPage />} />
        <Route path="/my/items" element={<MyItemsPage />} />
        {/* 09 求租（/demands/new 先于 /demands/:id 匹配） */}
        <Route path="/demands" element={<DemandWallPage />} />
        <Route path="/demands/new" element={<DemandFormPage />} />
        <Route path="/demands/:id" element={<DemandDetailPage />} />
        <Route path="/demands/:id/matches" element={<DemandMatchesPage />} />
        <Route path="/my/demands" element={<MyDemandsPage />} />
        {/* 06 交易：订单 + 07 交接单 */}
        <Route path="/orders" element={<OrdersPage />} />
        <Route path="/orders/:id" element={<OrderDetailPage />} />
        <Route path="/orders/:id/handover/:kind" element={<HandoverPage />} />
        {/* 08 治理：案件 + 处罚 */}
        <Route path="/cases" element={<MyCasesPage />} />
        <Route path="/cases/:id" element={<CaseDetailPage />} />
        <Route path="/sanctions" element={<SanctionsPage />} />
        {/* 05 会话与通知 */}
        <Route path="/conversations" element={<ConversationsPage />} />
        <Route path="/conversations/:id" element={<ConversationDetailPage />} />
        <Route path="/notifications" element={<NotificationsPage />} />
        {/* 10 评价：用户公开评价页 */}
        <Route path="/users/:id" element={<UserHomePage />} />
        <Route path="/users/:id/reviews" element={<UserReviewsPage />} />
        <Route path="/*" element={<PlaceholderPage />} />
      </Route>
      <Route path="*" element={<Navigate to="/home" replace />} />
    </Routes>
  );
}
