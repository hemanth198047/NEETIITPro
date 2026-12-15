import { createContext, useCallback, useContext, useEffect, useState } from "react";
import { ApiError, get, post } from "./api";

/** Applies the student's saved accessibility preferences to the whole page. Browser and device settings still apply on top. */
export function applyAccessibility(acc?: Record<string, boolean> | null) {
  const d = document.documentElement.dataset;
  d.largeText = acc?.largeText ? "1" : "0"; d.highContrast = acc?.highContrast ? "1" : "0"; d.reducedMotion = acc?.reducedMotion ? "1" : "0"; d.textFirst = acc?.textFirst ? "1" : "0";
}

export interface Me {
  mustChangePassword?: boolean;
  id: string; email: string; displayName: string; roles: string[];
  tenant: { id: string; name: string; slug: string; demoContentEnabled: boolean };
  studentProfile?: { examTrack: string; targetYear: number; classLevel: string; preferredLanguage: string; weeklyStudyHours?: number };
}

interface AuthState { reload(): Promise<void>; me: Me | null; loading: boolean; signIn(email: string, password: string): Promise<void>; signOut(): Promise<void>; has(role: string): boolean }
const Ctx = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [me, setMe] = useState<Me | null>(null);
  const [loading, setLoading] = useState(true);
  useEffect(() => {
    // Preferences must be applied BEFORE the app renders, otherwise the first page after a reload fetches full-size figures.
    get<Me>("/me")
      .then(async (m) => {
        if (m.roles.includes("STUDENT")) await get<any>("/me/study-profile").then((pf) => applyAccessibility(pf.accessibility)).catch(() => undefined);
        setMe(m);
      })
      .catch((e) => { if (!(e instanceof ApiError && e.status === 401)) console.error(e); })
      .finally(() => setLoading(false));
  }, []);
  const signIn = useCallback(async (email: string, password: string) => {
    const r = await post<{ user: Me }>("/auth/login", { email, password });
    if (r.user.roles.includes("STUDENT")) await get<any>("/me/study-profile").then((pf) => applyAccessibility(pf.accessibility)).catch(() => undefined);
    setMe(r.user);
  }, []);
  const signOut = useCallback(async () => { await post("/auth/logout").catch(() => undefined); applyAccessibility(null); setMe(null); }, []);
  const reload = useCallback(async () => { try { setMe(await get<Me>("/me")); } catch { setMe(null); } }, []);
  const has = useCallback((role: string) => !!me?.roles.includes(role), [me]);
  return <Ctx.Provider value={{ reload, me, loading, signIn, signOut, has }}>{children}</Ctx.Provider>;
}

export function useAuth(): AuthState {
  const v = useContext(Ctx);
  if (!v) throw new Error("useAuth outside AuthProvider");
  return v;
}
