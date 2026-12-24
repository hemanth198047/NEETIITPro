import AsyncStorage from "@react-native-async-storage/async-storage";
import { useEffect, useState } from "react";

export interface Settings { lite: boolean; highContrast: boolean; backgroundSync: boolean }
const KEY = "neetiitpro:settings";
let current: Settings = { lite: false, highContrast: false, backgroundSync: true };
const listeners = new Set<(s: Settings) => void>();
let loaded = false;

export async function loadSettings(): Promise<Settings> {
  if (!loaded) { try { const raw = await AsyncStorage.getItem(KEY); if (raw) current = { ...current, ...JSON.parse(raw) }; } catch { /* keep defaults */ } loaded = true; }
  return current;
}
export async function updateSettings(patch: Partial<Settings>) {
  current = { ...current, ...patch }; listeners.forEach((l) => l(current));
  try { await AsyncStorage.setItem(KEY, JSON.stringify(current)); } catch { /* the in-memory value still applies this session */ }
}
export function getSettings() { return current; }
export function useSettings(): Settings {
  const [s, setS] = useState(current);
  useEffect(() => { loadSettings().then(setS); listeners.add(setS); return () => { listeners.delete(setS); }; }, []);
  return s;
}
