import { LogOut } from 'lucide-react';
import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom';
import { getHomeRouteForRole, useAuth } from '../context/AuthContext';
import { BrandMark } from './BrandMark';

function getInitials(displayName) {
  const parts = displayName
    .trim()
    .split(/\s+/)
    .filter(Boolean);
  if (parts.length === 0) return 'U';
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export function Navbar() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const { pathname } = useLocation();

  function handleLogout() {
    logout();
    navigate('/');
  }

  const isAuthEntry = !user && (pathname === '/' || pathname === '/login');
  const brandTarget = user ? getHomeRouteForRole(user.role) : '/';

  return (
    <header className="navbar">
      <div className={isAuthEntry ? 'navbar-inner navbar-inner-split' : 'navbar-inner'}>
        <div className="navbar-left">
          <Link to={brandTarget} className="brand">
            <BrandMark variant="pine" size={30} />
            <span>Food Surplus</span>
          </Link>

          <nav className="nav-links" aria-label="Primary navigation">
            {((!user && !isAuthEntry) || user?.role === 'CUSTOMER') && (
              <NavLink
                to="/nearby"
                className={({ isActive }) => (isActive ? 'nav-link nav-link-active' : 'nav-link')}
              >
                Nearby Food
              </NavLink>
            )}
            {user?.role === 'CUSTOMER' && (
              <NavLink
                to="/orders"
                className={({ isActive }) => (isActive ? 'nav-link nav-link-active' : 'nav-link')}
              >
                My Orders
              </NavLink>
            )}
            {user?.role === 'PROVIDER' && (
              <NavLink
                to="/provider"
                className={({ isActive }) => (isActive ? 'nav-link nav-link-active' : 'nav-link')}
              >
                Provider Dashboard
              </NavLink>
            )}
            {user?.role === 'NGO' && (
              <NavLink
                to="/ngo"
                className={({ isActive }) => (isActive ? 'nav-link nav-link-active' : 'nav-link')}
              >
                NGO Offers
              </NavLink>
            )}
            {user?.role === 'ADMIN' && (
              <NavLink
                to="/admin"
                className={({ isActive }) => (isActive ? 'nav-link nav-link-active' : 'nav-link')}
              >
                Admin Queue
              </NavLink>
            )}
          </nav>
        </div>

        <div className="navbar-right">
          {user ? (
            <>
              <div className="user-chip">
                <span className="user-avatar" aria-hidden="true">
                  {getInitials(user.displayName)}
                </span>
                <span className="user-name">{user.displayName}</span>
                <span className="role-pill">{user.role}</span>
              </div>
              <button
                type="button"
                className="btn btn-secondary btn-sm"
                onClick={handleLogout}
                aria-label="Sign out"
              >
                <LogOut size={15} strokeWidth={2} aria-hidden="true" />
                <span>Sign out</span>
              </button>
            </>
          ) : pathname !== '/' && pathname !== '/login' ? (
            <>
              <Link to="/login" className="btn btn-ghost btn-sm">
                Sign in
              </Link>
              <Link to="/register" className="btn btn-primary btn-sm">
                Get started
              </Link>
            </>
          ) : null}
        </div>
      </div>
    </header>
  );
}
