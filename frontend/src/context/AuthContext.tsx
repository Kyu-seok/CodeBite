import { createContext, useContext, useEffect, useState, type ReactNode } from "react";
import i18n from "@/lib/i18n";
import type { User } from "../types/auth";
import * as authApi from "../api/auth";
import { browserStorage, clearToken, readToken, writeToken } from "@/lib/startupStorage";
import { useEditorSettings } from "./EditorSettingsContext";
import { useTheme } from "./ThemeContext";
import type { Theme } from "@/types/theme";

interface AuthContextType {
  user: User | null;
  isAuthenticated: boolean;
  loading: boolean;
  loginWithOAuth: (provider: string, code: string, state: string) => Promise<void>;
  logout: () => void;
  updateUser: (patch: Partial<User>) => void;
}

const AuthContext = createContext<AuthContextType | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null);
  // Only a stored token needs checking with the server before the app knows who is signed in.
  const [loading, setLoading] = useState(() => readToken(browserStorage) !== null);
  const { initFromUser } = useEditorSettings();
  const { setTheme } = useTheme();

  const applyThemeFromUser = (themePreference: string | null) => {
    if (themePreference === "light" || themePreference === "dark") {
      setTheme(themePreference as Theme);
    }
  };

  const applyLocaleFromUser = (locale: string | null) => {
    if (locale && (locale === "ko" || locale === "en")) {
      i18n.changeLanguage(locale);
    }
  };

  useEffect(() => {
    const token = readToken(browserStorage);
    if (!token) return;
    authApi
      .getMe()
      .then((res) => {
        setUser(res.data);
        initFromUser(res.data.editorSettings);
        applyThemeFromUser(res.data.themePreference);
        applyLocaleFromUser(res.data.locale);
      })
      .catch(() => clearToken(browserStorage))
      .finally(() => setLoading(false));
  }, []); // eslint-disable-line react-hooks/exhaustive-deps

  const loginWithOAuth = async (provider: string, code: string, state: string) => {
    const res = await authApi.oauthCallback(provider, code, state);
    writeToken(browserStorage, res.data.token);
    setUser(res.data.user);
    initFromUser(res.data.user.editorSettings);
    applyThemeFromUser(res.data.user.themePreference);
    applyLocaleFromUser(res.data.user.locale);
  };

  const updateUser = (patch: Partial<User>) => {
    setUser((prev) => (prev ? { ...prev, ...patch } : prev));
  };

  const logout = () => {
    // eslint-disable-next-line no-restricted-syntax -- The token is dropped locally either way; the server call only blacklists it early, and there's no one left to show a failure to.
    authApi.logout().catch(() => {});
    clearToken(browserStorage);
    setUser(null);
  };

  return (
    <AuthContext.Provider
      value={{ user, isAuthenticated: !!user, loading, loginWithOAuth, logout, updateUser }}
    >
      {children}
    </AuthContext.Provider>
  );
}

// eslint-disable-next-line react-refresh/only-export-components -- The hook pairs with its provider and reads the context this file keeps private.
export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error("useAuth must be used within an AuthProvider");
  }
  return context;
}
