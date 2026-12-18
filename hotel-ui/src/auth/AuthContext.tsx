import { createContext, ReactNode, useCallback, useContext, useEffect, useMemo, useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { api } from "../api/api";
import { refreshSession, setAccessToken, setSessionListener } from "../api/http";
import type { User } from "../types";

interface AuthState {
  user: User | null;
  ready: boolean;                       // false until the first session check has finished
  login: (email: string, password: string) => Promise<void>;
  register: (email: string, password: string, fullName: string) => Promise<void>;
  logout: () => Promise<void>;
  hasRole: (...roles: string[]) => boolean;
}

const Ctx = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient();
  const [user, setUser] = useState<User | null>(null);
  const [ready, setReady] = useState(false);

  // On every page load: is there a valid refresh cookie? If so we are logged in again without typing a password.
  useEffect(() => {
    setSessionListener((auth) => setUser(auth ? auth.user : null));
    refreshSession().finally(() => setReady(true));
  }, []);

  const login = useCallback(async (email: string, password: string) => {
    const auth = await api.login(email, password);
    setAccessToken(auth.accessToken);
    setUser(auth.user);
  }, []);

  const register = useCallback(async (email: string, password: string, fullName: string) => {
    await api.register(email, password, fullName);
    await login(email, password);
  }, [login]);

  const logout = useCallback(async () => {
    try {
      await api.logout();                 // revokes the refresh token on the server and clears the cookie
    } finally {
      setAccessToken(null);
      setUser(null);
      queryClient.clear();                // never show the previous user's bookings to the next user
    }
  }, [queryClient]);

  const hasRole = useCallback((...roles: string[]) => !!user && user.roles.some((r) => roles.includes(r)), [user]);

  const value = useMemo(() => ({ user, ready, login, register, logout, hasRole }), [user, ready, login, register, logout, hasRole]);
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useAuth(): AuthState {
  const ctx = useContext(Ctx);
  if (!ctx) throw new Error("useAuth must be used inside <AuthProvider>");
  return ctx;
}
