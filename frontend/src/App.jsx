import { lazy, Suspense } from 'react';
import { GoogleOAuthProvider } from '@react-oauth/google';
import { BrowserRouter, Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { Navbar } from './components/Navbar';
import { ProtectedRoute } from './components/ProtectedRoute';
import { AuthProvider, getHomeRouteForRole, useAuth } from './context/AuthContext';
import { AdminQueuePage } from './pages/AdminQueuePage';
import { CustomerOrdersPage } from './pages/CustomerOrdersPage';
import { LoginPage } from './pages/LoginPage';
import { NearbyDiscoveryPage } from './pages/NearbyDiscoveryPage';
import { RegisterPage } from './pages/RegisterPage';

const ProviderDashboardPage = lazy(() =>
  import('./pages/ProviderDashboardPage').then((m) => ({ default: m.ProviderDashboardPage })),
);

const NgoDashboardPage = lazy(() =>
  import('./pages/NgoDashboardPage').then((m) => ({ default: m.NgoDashboardPage })),
);

const GOOGLE_CLIENT_ID = (import.meta.env.VITE_GOOGLE_CLIENT_ID || '').trim();

function AppShell() {
  const { pathname } = useLocation();
  const { user } = useAuth();
  const isSplitAuth =
    pathname === '/login' || pathname === '/register' || (pathname === '/' && !user);

  return (
    <div className="app-shell">
      <Navbar />
      <main className={isSplitAuth ? 'auth-main' : 'app-main'}>
        <Suspense fallback={<p role="status">Loading dashboard…</p>}>
          <Routes>
            <Route
              path="/"
              element={
                user ? <Navigate to={getHomeRouteForRole(user.role)} replace /> : <LoginPage />
              }
            />
            <Route path="/nearby" element={<NearbyDiscoveryPage />} />
            <Route
              path="/login"
              element={
                user ? <Navigate to={getHomeRouteForRole(user.role)} replace /> : <LoginPage />
              }
            />
            <Route
              path="/register"
              element={
                user ? <Navigate to={getHomeRouteForRole(user.role)} replace /> : <RegisterPage />
              }
            />
            <Route
              path="/orders"
              element={
                <ProtectedRoute allowedRoles={['CUSTOMER']}>
                  <CustomerOrdersPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="/provider"
              element={
                <ProtectedRoute allowedRoles={['PROVIDER']}>
                  <ProviderDashboardPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="/ngo"
              element={
                <ProtectedRoute allowedRoles={['NGO']}>
                  <NgoDashboardPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="/admin"
              element={
                <ProtectedRoute allowedRoles={['ADMIN']}>
                  <AdminQueuePage />
                </ProtectedRoute>
              }
            />
            <Route path="*" element={<Navigate to="/" replace />} />
          </Routes>
        </Suspense>
      </main>
    </div>
  );
}

export function App() {
  const content = (
    <AuthProvider>
      <AppShell />
    </AuthProvider>
  );

  return (
    <BrowserRouter>
      {GOOGLE_CLIENT_ID ? (
        <GoogleOAuthProvider clientId={GOOGLE_CLIENT_ID}>{content}</GoogleOAuthProvider>
      ) : (
        content
      )}
    </BrowserRouter>
  );
}
