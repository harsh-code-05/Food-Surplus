import { useRef, useState, type FormEvent } from 'react';
import { ArrowRight, Eye, EyeOff, Lock, Mail } from 'lucide-react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiClientError } from '../api/client';
import { AuthSplitLayout } from '../components/AuthSplitLayout';
import { GoogleSignInSection } from '../components/GoogleSignInSection';
import { getHomeRouteForRole, useAuth } from '../context/AuthContext';

export function LoginPage() {
  const { login } = useAuth();
  const navigate = useNavigate();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const submittingRef = useRef(false);

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    if (submittingRef.current) return;
    submittingRef.current = true;
    setError(null);
    setIsSubmitting(true);

    try {
      const signedInUser = await login(email.trim(), password);
      navigate(getHomeRouteForRole(signedInUser.role), { replace: true });
    } catch (err) {
      if (err instanceof ApiClientError) {
        setError(err.message);
      } else {
        setError('Unable to reach the server. Please try again.');
      }
    } finally {
      submittingRef.current = false;
      setIsSubmitting(false);
    }
  }

  return (
    <AuthSplitLayout>
      <div className="card auth-card">
        <div className="auth-header">
          <h1 className="auth-title">Welcome back</h1>
          <p className="auth-subtitle">Sign in to reserve nearby meals or manage your redistribution queue.</p>
        </div>

        <form className="form-stack" onSubmit={handleSubmit}>
          {error && (
            <div className="alert alert-error" role="alert">
              {error}
            </div>
          )}

          <label className="field">
            <span className="field-label">Email address</span>
            <div className="input-wrap">
              <span className="input-icon-left" aria-hidden="true">
                <Mail size={16} strokeWidth={1.9} />
              </span>
              <input
                className="input input-has-left"
                type="email"
                required
                autoComplete="email"
                placeholder="you@example.com"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
              />
            </div>
          </label>

          <label className="field">
            <span className="field-label">Password</span>
            <div className="input-wrap">
              <span className="input-icon-left" aria-hidden="true">
                <Lock size={16} strokeWidth={1.9} />
              </span>
              <input
                className="input input-has-left input-has-right"
                type={showPassword ? 'text' : 'password'}
                required
                autoComplete="current-password"
                placeholder="Enter your password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
              />
              <button
                type="button"
                className="input-toggle-btn"
                aria-label={showPassword ? 'Hide password' : 'Show password'}
                onClick={() => setShowPassword((prev) => !prev)}
              >
                {showPassword ? <EyeOff size={16} strokeWidth={1.9} /> : <Eye size={16} strokeWidth={1.9} />}
              </button>
            </div>
          </label>

          <button type="submit" className="btn btn-primary btn-full" disabled={isSubmitting}>
            <span>{isSubmitting ? 'Signing in...' : 'Sign in'}</span>
            <ArrowRight size={16} strokeWidth={2.1} aria-hidden="true" />
          </button>
        </form>

        <GoogleSignInSection onError={setError} />

        <div className="auth-footer">
          New to Food Surplus?{' '}
          <Link to="/register" className="link-accent">
            Create an account
          </Link>
        </div>
      </div>
    </AuthSplitLayout>
  );
}
