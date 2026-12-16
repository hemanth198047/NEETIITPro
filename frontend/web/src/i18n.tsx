import { createContext, useCallback, useContext, useEffect, useState } from "react";
import en from "./i18n/en.json";

/**
 * Interface strings. English is bundled (src/i18n/en.json, kept identical to content/seed/ui/en.json by UiStringsTest).
 * Hindi and Telugu come from the server and include only strings a second person has approved; any missing key falls
 * back to English, so a partly translated language never shows a blank.
 */
export type Lang = "en" | "hi" | "te";
export const LANGS: { code: Lang; name: string }[] = [
  { code: "en", name: "English" }, { code: "hi", name: "हिन्दी" }, { code: "te", name: "తెలుగు" },
];
export type Key = keyof typeof en;
const EN = en as Record<string, string>;

function stored(): Lang {
  try { const v = localStorage.getItem("ui.lang"); if (v === "hi" || v === "te") return v; } catch { /* storage blocked */ }
  return "en";
}

interface Ctx { lang: Lang; setLang: (l: Lang) => void; t: (k: Key, vars?: Record<string, string | number>) => string }
const I18n = createContext<Ctx>({ lang: "en", setLang: () => {}, t: (k) => EN[k] ?? k });

export function format(text: string, vars?: Record<string, string | number>) {
  return vars ? text.replace(/\{([a-zA-Z]+)\}/g, (m, name) => (name in vars ? String(vars[name]) : m)) : text;
}

export function I18nProvider({ children }: { children: React.ReactNode }) {
  const [lang, setLangState] = useState<Lang>(stored);
  const [strings, setStrings] = useState<Record<string, string>>({});
  useEffect(() => {
    document.documentElement.lang = lang;
    if (lang === "en") { setStrings({}); return; }
    let live = true;
    fetch(`/api/v1/i18n/${lang}`).then((r) => (r.ok ? r.json() : { strings: {} }))
      .then((j) => { if (live) setStrings(j.strings ?? {}); }).catch(() => { if (live) setStrings({}); });
    return () => { live = false; };
  }, [lang]);
  const setLang = useCallback((l: Lang) => { setLangState(l); try { localStorage.setItem("ui.lang", l); } catch { /* ignore */ } }, []);
  const t = useCallback((k: Key, vars?: Record<string, string | number>) => format(strings[k] ?? EN[k] ?? k, vars), [strings]);
  return <I18n.Provider value={{ lang, setLang, t }}>{children}</I18n.Provider>;
}

export const useI18n = () => useContext(I18n);
