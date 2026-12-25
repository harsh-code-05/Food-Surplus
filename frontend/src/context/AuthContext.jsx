import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
} from 'react';
import {
  api,
  clearStoredToken,
  getStoredToken,
  registerUnauthorizedHandler,
  setStoredToken,
} from '../api/client';

const AuthContext = createContext(null);

export function getHomeRouteForRole(role) {
  switch (role) {
    case 'PROVIDER':
      return '/provider';
    case 'NGO':
      return '/ngo';
    case 'ADMIN':
      return '/admin';
    case 'CUSTOMER':
    default:
      return '/nearby';
  }
}

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [isLoading, setIsLoading] = useState(() => Boolean(getStoredToken()));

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

  const login = useCallback(async (email, password) => {
    const response = await api.login(email, password);
    setStoredToken(response.accessToken);
    setUser(response.user);
    return response.user;
  }, []);

  const loginWithGoogle = useCallback(async (idToken, role) => {
    const response = await api.googleAuth(idToken, role);
    setStoredToken(response.accessToken);
    setUser(response.user);
    return response.user;
  }, []);

  const register = useCallback(
    async (payload) => {
      await api.register(payload);
      return login(payload.email, payload.password);
    },
    [login],
  );

  const value = useMemo(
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

export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used inside AuthProvider');
  }
  return context;
}
