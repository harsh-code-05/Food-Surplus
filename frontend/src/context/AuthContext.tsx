import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import {
  api,
  clearStoredToken,
  getStoredToken,
  registerUnauthorizedHandler,
  setStoredToken,
} from '../api/client';
import type { PublicRegisterRole, RegisterRequest, UserResponse, UserRole } from '../types/api';

interface AuthContextValue {
  user: UserResponse | null;
  isLoading: boolean;
  login: (email: string, password: string) => Promise<UserResponse>;
  loginWithGoogle: (idToken: string, role?: PublicRegisterRole) => Promise<UserResponse>;
  register: (payload: RegisterRequest) => Promise<UserResponse>;
  logout: () => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function getHomeRouteForRole(role: UserRole): string {
  switch (role) {
    case 'PROVIDER':
      return '/provider';
    case 'NGO':
      return '/ngo';
    case 'ADMIN':
      return '/admin';
    case 'CUSTOMER':
    default:
      return '/';
  }
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserResponse | null>(null);
  const [isLoading, setIsLoading] = useState<boolean>(() => Boolean(getStoredToken()));

  const logout = useCallback(() => {
    clearStoredToken();
    setUser(null);
  }, []);

  useEffect(() => {
    return registerUnauthorizedHandler(() => {
      setUser(null);
    });
  }, []);

  useEffect(() => {
    const token = getStoredToken();
    if (!token) {
      setIsLoading(false);
      return;
    }

    let active = true;
    api
      .getMe()
      .then((me) => {
        if (active) {
          setUser(me);
        }
      })
      .catch(() => {
        if (active) {
          clearStoredToken();
          setUser(null);
        }
      })
      .finally(() => {
        if (active) {
          setIsLoading(false);
        }
      });

    return () => {
      active = false;
    };
  }, []);

  const login = useCallback(async (email: string, password: string) => {
    const response = await api.login(email, password);
    setStoredToken(response.accessToken);
    setUser(response.user);
    return response.user;
  }, []);

  const loginWithGoogle = useCallback(async (idToken: string, role?: PublicRegisterRole) => {
    const response = await api.googleAuth(idToken, role);
    setStoredToken(response.accessToken);
    setUser(response.user);
    return response.user;
  }, []);

  const register = useCallback(
    async (payload: RegisterRequest) => {
      await api.register(payload);
      return login(payload.email, payload.password);
    },
    [login],
  );

  const value = useMemo<AuthContextValue>(
    () => ({
      user,
      isLoading,
      login,
      loginWithGoogle,
      register,
      logout,
    }),
    [user, isLoading, login, loginWithGoogle, register, logout],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used inside AuthProvider');
  }
  return context;
}
