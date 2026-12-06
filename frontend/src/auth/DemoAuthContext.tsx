import React, { createContext, useContext, useEffect, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { fetchMeApi, loginApi } from '../api/auth';
import type { DemoUser } from '../types/mediflow';

interface DemoAuthContextValue {
  user: DemoUser | null;
  isAuthenticated: boolean;
  loginWithCredentials: (email: string, password: string) => Promise<void>;
  logout: () => void;
}

const DemoAuthContext = createContext<DemoAuthContextValue | undefined>(undefined);

const TOKEN_KEY = 'mediflow_access_token';
const USER_KEY = 'mediflow_user_profile';

export function DemoAuthProvider({ children }: { children: React.ReactNode }) {
  const queryClient = useQueryClient();
  const [user, setUser] = useState<DemoUser | null>(() => {
    const rawUser = localStorage.getItem(USER_KEY);
    const token = localStorage.getItem(TOKEN_KEY);
    if (rawUser && token) {
      try {
        return JSON.parse(rawUser) as DemoUser;
      } catch {
        return null;
      }
    }
    return null;
  });

  useEffect(() => {
    const token = localStorage.getItem(TOKEN_KEY);
    if (!token) return;
    fetchMeApi()
      .then((freshUser) => {
        localStorage.setItem(USER_KEY, JSON.stringify(freshUser));
        setUser(freshUser);
      })
      .catch(() => {
        localStorage.removeItem(TOKEN_KEY);
        localStorage.removeItem(USER_KEY);
        setUser(null);
      });
  }, []);

  const loginWithCredentials = async (email: string, password: string) => {
    const response = await loginApi(email, password);
    localStorage.setItem(TOKEN_KEY, response.accessToken);
    localStorage.setItem(USER_KEY, JSON.stringify(response.user));
    setUser(response.user);
    await queryClient.invalidateQueries();
  };

  const logout = () => {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
    setUser(null);
    queryClient.clear();
  };

  return (
    <DemoAuthContext.Provider
      value={{
        user,
        isAuthenticated: Boolean(user && localStorage.getItem(TOKEN_KEY)),
        loginWithCredentials,
        logout,
      }}
    >
      {children}
    </DemoAuthContext.Provider>
  );
}

export function useDemoAuth() {
  const ctx = useContext(DemoAuthContext);
  if (!ctx) {
    throw new Error('useDemoAuth must be used within DemoAuthProvider');
  }
  return ctx;
}

