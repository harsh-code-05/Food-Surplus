import { useEffect, useRef, useState } from 'react';
import { GoogleLogin, type CredentialResponse } from '@react-oauth/google';
import { useNavigate } from 'react-router-dom';
import { ApiClientError } from '../api/client';
import { getHomeRouteForRole, useAuth } from '../context/AuthContext';
import type { PublicRegisterRole } from '../types/api';

const GOOGLE_CLIENT_ID = (import.meta.env.VITE_GOOGLE_CLIENT_ID || '').trim();
const DEFAULT_BUTTON_WIDTH_PX = 376;
const MIN_BUTTON_WIDTH_PX = 220;
const MAX_BUTTON_WIDTH_PX = 400;

interface GoogleSignInSectionProps {
  role?: PublicRegisterRole;
  onError: (message: string | null) => void;
}

function clampGoogleButtonWidth(containerWidth: number): number {
  return Math.min(MAX_BUTTON_WIDTH_PX, Math.max(MIN_BUTTON_WIDTH_PX, Math.floor(containerWidth)));
}

export function GoogleSignInSection({ role, onError }: GoogleSignInSectionProps) {
  const { loginWithGoogle } = useAuth();
  const navigate = useNavigate();
  const containerRef = useRef<HTMLDivElement | null>(null);
  const [buttonWidth, setButtonWidth] = useState<number>(DEFAULT_BUTTON_WIDTH_PX);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const submittingRef = useRef(false);

  useEffect(() => {
    const element = containerRef.current;
    if (!element) {
      return;
    }

    const updateWidth = (rawWidth: number) => {
      if (rawWidth <= 0) {
        return;
      }
      const next = clampGoogleButtonWidth(rawWidth);
      setButtonWidth((prev) => (prev === next ? prev : next));
    };

    updateWidth(element.getBoundingClientRect().width);

    if (typeof ResizeObserver === 'undefined') {
      return;
    }

    const observer = new ResizeObserver((entries) => {
      for (const entry of entries) {
        updateWidth(entry.contentRect.width);
      }
    });
    observer.observe(element);

    return () => {
      observer.disconnect();
    };
  }, []);

  async function handleSuccess(credentialResponse: CredentialResponse) {
    if (submittingRef.current) return;
    const idToken = credentialResponse.credential;
    if (!idToken) {
      onError('Google did not return an ID token. Please try again.');
      return;
    }

    submittingRef.current = true;
    onError(null);
    setIsSubmitting(true);
    try {
      const signedInUser = await loginWithGoogle(idToken, role);
      navigate(getHomeRouteForRole(signedInUser.role), { replace: true });
    } catch (err) {
      onError(err instanceof ApiClientError ? err.message : 'Unable to sign in with Google right now.');
    } finally {
      submittingRef.current = false;
      setIsSubmitting(false);
    }
  }

  if (!GOOGLE_CLIENT_ID) {
    return (
      <>
        <div className="auth-divider">or continue with</div>
        <p className="google-auth-hint">Google Sign-In unavailable (VITE_GOOGLE_CLIENT_ID not configured).</p>
      </>
    );
  }

  return (
    <>
      <div className="auth-divider">or continue with</div>
      <div ref={containerRef} className="google-auth-wrap" aria-busy={isSubmitting}>
        <GoogleLogin
          onSuccess={(resp) => void handleSuccess(resp)}
          onError={() => onError('Google Sign-In was cancelled or failed. Please try again.')}
          theme="outline"
          size="large"
          shape="rectangular"
          text="continue_with"
          width={buttonWidth}
        />
      </div>
    </>
  );
}
