import { useRef, useState, type FormEvent } from 'react';
import {
  ArrowRight,
  Building2,
  Check,
  Eye,
  EyeOff,
  HeartHandshake,
  Lock,
  Mail,
  Phone,
  ShoppingBag,
  Store,
  User,
} from 'lucide-react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiClientError } from '../api/client';
import { AuthSplitLayout } from '../components/AuthSplitLayout';
import { GoogleSignInSection } from '../components/GoogleSignInSection';
import { getHomeRouteForRole, useAuth } from '../context/AuthContext';
import type { PublicRegisterRole } from '../types/api';

const ROLE_OPTIONS: {
  value: PublicRegisterRole;
  label: string;
  hint: string;
  nameLabel: string;
  namePlaceholder: string;
  icon: typeof ShoppingBag;
  inputIcon: typeof User;
}[] = [
  {
    value: 'CUSTOMER',
    label: 'Customer',
    hint: 'Buy nearby deals',
    nameLabel: 'Full name',
    namePlaceholder: 'Aarav Verma',
    icon: ShoppingBag,
    inputIcon: User,
  },
  {
    value: 'PROVIDER',
    label: 'Provider',
    hint: 'List surplus food',
    nameLabel: 'Restaurant or kitchen name',
    namePlaceholder: 'Spice Kitchen',
    icon: Store,
    inputIcon: Store,
  },
  {
    value: 'NGO',
    label: 'NGO Partner',
    hint: 'Claim donations',
    nameLabel: 'Organization name',
    namePlaceholder: 'Hope Community Shelter',
    icon: HeartHandshake,
    inputIcon: Building2,
  },
];

export function RegisterPage() {
  const { register } = useAuth();
  const navigate = useNavigate();

  const [role, setRole] = useState<PublicRegisterRole>('CUSTOMER');
  const [displayName, setDisplayName] = useState('');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const submittingRef = useRef(false);

  const selectedRoleConfig = ROLE_OPTIONS.find((item) => item.value === role) ?? ROLE_OPTIONS[0];
  const NameInputIcon = selectedRoleConfig.inputIcon;

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    if (submittingRef.current) return;
    submittingRef.current = true;
    setError(null);
    setIsSubmitting(true);

    try {
      const signedInUser = await register({
        role,
        displayName: displayName.trim(),
        email: email.trim(),
        phone: phone.trim() || undefined,
        password,
      });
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
          <h1 className="auth-title">Create your account</h1>
          <p className="auth-subtitle">Join your city&apos;s surplus food network in under a minute.</p>
        </div>

        <form className="form-stack" onSubmit={handleSubmit}>
          {error && (
            <div className="alert alert-error" role="alert">
              {error}
            </div>
          )}

          <div className="field">
            <span className="field-label">Account type</span>
            <div className="role-card-grid" role="radiogroup" aria-label="Account type">
              {ROLE_OPTIONS.map((option) => {
                const Icon = option.icon;
                const isSelected = role === option.value;
                return (
                  <button
                    key={option.value}
                    type="button"
                    role="radio"
                    aria-checked={isSelected}
                    className={`role-card${isSelected ? ' role-card-selected' : ''}`}
                    onClick={() => setRole(option.value)}
                  >
                    {isSelected && (
                      <span className="role-card-check" aria-hidden="true">
                        <Check size={11} strokeWidth={2.8} />
                      </span>
                    )}
                    <span className="role-card-icon" aria-hidden="true">
                      <Icon size={16} strokeWidth={2} />
                    </span>
                    <span className="role-card-title">{option.label}</span>
                    <span className="role-card-hint">{option.hint}</span>
                  </button>
                );
              })}
            </div>
          </div>

          <label className="field">
            <span className="field-label">{selectedRoleConfig.nameLabel}</span>
            <div className="input-wrap">
              <span className="input-icon-left" aria-hidden="true">
                <NameInputIcon size={16} strokeWidth={1.9} />
              </span>
              <input
                className="input input-has-left"
                type="text"
                required
                maxLength={150}
                placeholder={selectedRoleConfig.namePlaceholder}
                value={displayName}
                onChange={(e) => setDisplayName(e.target.value)}
              />
            </div>
          </label>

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
            <span className="field-label">
              Phone <span className="field-optional">(optional)</span>
            </span>
            <div className="input-wrap">
              <span className="input-icon-left" aria-hidden="true">
                <Phone size={16} strokeWidth={1.9} />
              </span>
              <input
                className="input input-has-left"
                type="tel"
                maxLength={30}
                autoComplete="tel"
                placeholder="+91-9876543210"
                value={phone}
                onChange={(e) => setPhone(e.target.value)}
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
                minLength={8}
                maxLength={72}
                autoComplete="new-password"
                placeholder="Minimum 8 characters"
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
            <span>{isSubmitting ? 'Creating account...' : 'Create account'}</span>
            <ArrowRight size={16} strokeWidth={2.1} aria-hidden="true" />
          </button>
        </form>

        <GoogleSignInSection role={role} onError={setError} />

        <div className="auth-footer">
          Already have an account?{' '}
          <Link to="/login" className="link-accent">
            Sign in
          </Link>
        </div>
      </div>
    </AuthSplitLayout>
  );
}
