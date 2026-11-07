import { useEffect } from 'react';
import { Navigate, Outlet, Route, Routes } from 'react-router-dom';
import { bindSession } from '@educycle/api';
import { AdminAppShell } from './layout/AppShell';
import { RequireAdmin, RequireAuth } from './layout/guards';
import { queryClient } from './query';
import { useSession } from './store/session';
import { AdminLoginPage } from './features/auth/LoginPage';
import { OverviewPage } from './features/base/OverviewPage';
import { UsersPage } from './features/base/users/UsersPage';
import { UserDetailPage } from './features/base/users/UserDetailPage';
import { VerificationsPage } from './features/base/verifications/VerificationsPage';
import { VerificationDetailPage } from './features/base/verifications/VerificationDetailPage';
import { AdminItemsPage } from './features/base/items/AdminItemsPage';
import { AdminItemDetailPage } from './features/base/items/AdminItemDetailPage';
import { CategoriesPage } from './features/base/categories/CategoriesPage';
import { AdminOrdersPage } from './features/orders/AdminOrdersPage';
import { AdminOrderDetailPage } from './features/orders/AdminOrderDetailPage';
import { AdminConversationsPage } from './features/conversations/AdminConversationsPage';
import { AdminConversationDetailPage } from './features/conversations/AdminConversationDetailPage';
import { AdminCasesPage } from './features/cases/AdminCasesPage';
import { AdminCaseDetailPage } from './features/cases/AdminCaseDetailPage';
import { AdminSanctionsPage } from './features/sanctions/AdminSanctionsPage';
import { AdminAppealsPage } from './features/appeals/AdminAppealsPage';
import { AdminDemandsPage } from './features/demands/AdminDemandsPage';
import { AdminReviewsPage } from './features/reviews/AdminReviewsPage';
import { AdminReportsPage } from './features/reports/AdminReportsPage';
import { FundsLedgerPage } from './features/ledger/FundsLedgerPage';
import { ServiceLedgerPage } from './features/ledger/ServiceLedgerPage';
import { MeetingPlacesPage } from './features/platform/MeetingPlacesPage';
import { NoticesPage } from './features/platform/NoticesPage';
import { AuditLogsPage } from './features/audit/AuditLogsPage';
import { AiTasksPage } from './features/ai/AiTasksPage';
import { PlaceholderPage } from './pages/PlaceholderPage';
import { AdminTicketsPage } from './features/tickets/AdminTicketsPage';
import { AdminTicketDetailPage } from './features/tickets/AdminTicketDetailPage';
import { AdminFeedbackPage } from './features/feedback/AdminFeedbackPage';

/**
 * 管理端路由（00 §5.2）：/admin/login 公开；其余 RequireAuth + RequireAdmin。
 */
export default function App() {
  useEffect(() => {
    bindSession({
      getTokens: () => useSession.getState().tokens,
      setTokens: (t) => useSession.getState().setTokens(t),
      isLive: () => useSession.getState().live,
      onSessionExpired: () => {
        queryClient.clear();
        useSession.getState().reset();
        if (window.location.pathname !== '/admin/login') {
          window.history.replaceState(null, '', '/admin/login');
        }
      },
    });
    void useSession.getState().loadInitial();
  }, []);

  return (
    <Routes>
      <Route path="/admin/login" element={<AdminLoginPage />} />
      <Route
        element={
          <RequireAuth>
            <RequireAdmin>
              <AdminAppShell>
                <Outlet />
              </AdminAppShell>
            </RequireAdmin>
          </RequireAuth>
        }
      >
        {/* 根路径显式重定向：静态路由优先于布局内 /* 兜底，否则 / 渲染占位页 */}
        <Route path="/" element={<Navigate to="/admin" replace />} />
        <Route path="/admin" element={<OverviewPage />} />
        <Route path="/admin/users" element={<UsersPage />} />
        <Route path="/admin/tickets" element={<AdminTicketsPage />} />
        <Route path="/admin/tickets/:id" element={<AdminTicketDetailPage />} />
        <Route path="/admin/feedback" element={<AdminFeedbackPage />} />
        <Route path="/admin/users/:id" element={<UserDetailPage />} />
        <Route path="/admin/verifications" element={<VerificationsPage />} />
        <Route path="/admin/verifications/:id" element={<VerificationDetailPage />} />
        <Route path="/admin/items" element={<AdminItemsPage />} />
        <Route path="/admin/items/:id" element={<AdminItemDetailPage />} />
        {/* 09 求租审核（列表 + Drawer） */}
        <Route path="/admin/demands" element={<AdminDemandsPage />} />
        <Route path="/admin/categories" element={<CategoriesPage />} />
        {/* 06/07 订单监控 */}
        <Route path="/admin/orders" element={<AdminOrdersPage />} />
        <Route path="/admin/orders/:id" element={<AdminOrderDetailPage />} />
        {/* 05 会话监管（REVIEWER / ADMIN） */}
        <Route path="/admin/conversations" element={<AdminConversationsPage />} />
        <Route path="/admin/conversations/:id" element={<AdminConversationDetailPage />} />
        {/* 08 治理：案件 / 处罚 / 申诉 */}
        <Route path="/admin/cases" element={<AdminCasesPage />} />
        <Route path="/admin/cases/:id" element={<AdminCaseDetailPage />} />
        <Route path="/admin/sanctions" element={<AdminSanctionsPage />} />
        <Route path="/admin/appeals" element={<AdminAppealsPage />} />
        {/* 10 评价治理 + 运营统计（ADMIN 菜单） */}
        <Route path="/admin/reviews" element={<AdminReviewsPage />} />
        <Route path="/admin/reports" element={<AdminReportsPage />} />
        {/* 11 台账与平台（ADMIN 菜单） */}
        <Route path="/admin/ledger/funds" element={<FundsLedgerPage />} />
        <Route path="/admin/ledger/service" element={<ServiceLedgerPage />} />
        <Route path="/admin/platform/meeting-places" element={<MeetingPlacesPage />} />
        <Route path="/admin/platform/notices" element={<NoticesPage />} />
        <Route path="/admin/audit-logs" element={<AuditLogsPage />} />
        {/* 12 AI 任务监控（ADMIN 菜单） */}
        <Route path="/admin/ai-tasks" element={<AiTasksPage />} />
        <Route path="/admin/*" element={<PlaceholderPage />} />
      </Route>
      <Route path="*" element={<Navigate to="/admin" replace />} />
    </Routes>
  );
}
