import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';

import { authApi, type User } from '@/api';
import { clearTokens, loadTokens, saveTokens, setSessionExpiredHandler } from '@/api/client';
import { roleNames, STAFF_ROLES } from '@/lib/format';

/** App mobile chỉ dành cho khách hàng — tài khoản nhân viên dùng trang quản trị trên web. */
const isStaffUser = (u?: User | null) => roleNames(u?.roles).some((r) => STAFF_ROLES.includes(r));

type AuthState = {
  ready: boolean;
  user: User | null;
  login: (identifier: string, password: string) => Promise<void>;
  logout: () => Promise<void>;
  refreshUser: () => Promise<User | null>;
};

const AuthContext = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [ready, setReady] = useState(false);
  const [user, setUser] = useState<User | null>(null);

  const resetSession = useCallback(async () => {
    await clearTokens();
    setUser(null);
  }, []);

  const refreshUser = useCallback(async () => {
    try {
      const me = await authApi.me();
      setUser(me);
      return me;
    } catch {
      return null;
    }
  }, []);

  // Khôi phục phiên khi mở app
  useEffect(() => {
    setSessionExpiredHandler(() => setUser(null));
    (async () => {
      try {
        if (await loadTokens()) {
          const me = await refreshUser();
          if (!me || isStaffUser(me)) await resetSession();
        }
      } finally {
        setReady(true);
      }
    })();
  }, [refreshUser, resetSession]);

  const login = useCallback(
    async (identifier: string, password: string) => {
      const tokens = await authApi.login(identifier.trim(), password);
      if (!tokens?.accessToken) throw new Error('Đăng nhập thất bại.');
      await saveTokens(tokens.accessToken, tokens.refreshToken);
      const me = await authApi.me();
      if (isStaffUser(me)) {
        await resetSession();
        throw new Error('Ứng dụng chỉ dành cho khách hàng. Tài khoản nhân viên vui lòng đăng nhập trên trang quản trị web.');
      }
      setUser(me);
    },
    [resetSession],
  );

  const value: AuthState = { ready, user, login, logout: resetSession, refreshUser };
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
