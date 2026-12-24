import { useEffect, useState } from "react";
import { ActivityIndicator, Pressable, ScrollView, Text, View } from "react-native";
import { api } from "./api";
import type { GetPath, WithQuery } from "./api.gen";
import type { Theme } from "./screens";

function Btn({ t, label, onPress, quiet, disabled }: { t: Theme; label: string; onPress(): void; quiet?: boolean; disabled?: boolean }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityState={{ disabled: !!disabled }} disabled={disabled} onPress={onPress}
      style={{ minHeight: 48, paddingHorizontal: 16, justifyContent: "center", borderRadius: 6, borderWidth: 1, borderColor: t.teal, backgroundColor: quiet ? "transparent" : t.teal, opacity: disabled ? 0.5 : 1, marginRight: 8, marginBottom: 8 }}>
      <Text style={{ color: quiet ? t.teal : t.tealInk, fontWeight: "600", fontSize: 16 }}>{label}</Text>
    </Pressable>
  );
}
const H2 = ({ t, children }: { t: Theme; children: React.ReactNode }) => <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 19, fontWeight: "700", marginTop: 16, marginBottom: 6 }}>{children}</Text>;
const P = ({ t, children, muted }: { t: Theme; children: React.ReactNode; muted?: boolean }) => <Text style={{ color: muted ? t.ink2 : t.ink, fontSize: 16, lineHeight: 23, marginBottom: 8 }}>{children}</Text>;

/** Today's set, flashcards due and bookmarks [LRN-05/06]. */
export function StudyScreen({ t, practise, openLesson }: { t: Theme; practise(questionId: string): void; openLesson(id: string): void }) {
  const [tab, setTab] = useState<"today" | "cards" | "marks">("today");
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }}>
      <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 24, fontWeight: "700", marginBottom: 8 }}>Study</Text>
      <View style={{ flexDirection: "row", flexWrap: "wrap" }} accessibilityRole="tablist">
        {([["today", "Today's set"], ["cards", "Flashcards"], ["marks", "Bookmarks"]] as const).map(([k, l]) => <Btn key={k} t={t} quiet={tab !== k} label={l} onPress={() => setTab(k)} />)}</View>
      {tab === "today" ? <Daily t={t} practise={practise} /> : tab === "cards" ? <Cards t={t} /> : <Marks t={t} practise={practise} openLesson={openLesson} />}
    </ScrollView>
  );
}

function useGet<T>(path: WithQuery<GetPath>): [T | undefined, string, () => void] {
  const [d, setD] = useState<T>(); const [err, setErr] = useState(""); const [n, setN] = useState(0);
  useEffect(() => { let live = true; setErr(""); api<T>("GET", path).then((r) => live && setD(r)).catch((e) => live && setErr(e.message)); return () => { live = false; }; }, [path, n]);
  return [d, err, () => setN(n + 1)];
}

function Daily({ t, practise }: { t: Theme; practise(id: string): void }) {
  const [d, err] = useGet<any>("/me/daily-practice");
  if (err) return <P t={t}>{err}</P>; if (!d) return <ActivityIndicator accessibilityLabel="Loading" color={t.teal} />;
  return <View><H2 t={t}>{d.done} of {d.total} done today</H2>
    {d.items.length === 0 ? <P t={t} muted>Nothing to suggest yet. Read a lesson or answer some practice questions first.</P> : d.items.map((it: any) => (
      <View key={it.question.id} style={{ borderBottomWidth: 1, borderColor: t.rule, paddingVertical: 8 }}>
        <P t={t}>{it.question.stem.length > 120 ? it.question.stem.slice(0, 117) + "…" : it.question.stem}</P><P t={t} muted>{it.reason}</P>
        {it.answeredToday ? <P t={t} muted>Done ✓</P> : <Btn t={t} quiet label="Answer" onPress={() => practise(it.question.id)} />}</View>))}</View>;
}

function Cards({ t }: { t: Theme }) {
  const [d, err, reload] = useGet<any>("/me/flashcards/due"); const [i, setI] = useState(0); const [shown, setShown] = useState(false); const [msg, setMsg] = useState("");
  if (err) return <P t={t}>{err}</P>; if (!d) return <ActivityIndicator accessibilityLabel="Loading" color={t.teal} />;
  const c = d.cards[i];
  if (!c) return <P t={t} muted>No cards due. Cards come from lessons you mark as read.</P>;
  const grade = async (g: number) => { try { await api("POST", "/me/flashcards/review", { lessonId: c.lessonId, cardIndex: c.cardIndex, grade: g }); setShown(false); if (i + 1 < d.cards.length) setI(i + 1); else { setI(0); reload(); } } catch (e: any) { setMsg(e.message); } };
  return (
    <View accessibilityLiveRegion="polite">
      <P t={t} muted>{c.lessonTitle} · card {i + 1} of {d.cards.length}</P>
      <Text style={{ color: t.ink, fontSize: 18, fontWeight: "600", marginBottom: 12 }}>{c.front}</Text>
      {shown ? <><P t={t}>{c.back}</P><P t={t} muted>How well did you remember it?</P>
        <View style={{ flexDirection: "row", flexWrap: "wrap" }}>{([[1, "Forgot"], [3, "Hard"], [4, "Good"], [5, "Easy"]] as const).map(([g, l]) => <Btn key={g} t={t} quiet label={l} onPress={() => grade(g)} />)}</View></>
        : <Btn t={t} label="Show answer" onPress={() => setShown(true)} />}
      {msg ? <P t={t}>{msg}</P> : null}
    </View>
  );
}

function Marks({ t, practise, openLesson }: { t: Theme; practise(id: string): void; openLesson(id: string): void }) {
  const [d, err] = useGet<any>("/me/bookmarks");
  if (err) return <P t={t}>{err}</P>; if (!d) return <ActivityIndicator accessibilityLabel="Loading" color={t.teal} />;
  if (d.bookmarks.length === 0) return <P t={t} muted>No bookmarks yet. Bookmark lessons and questions on the website or with the ☆ button.</P>;
  return <View>{d.bookmarks.map((b: any) => <View key={b.itemType + b.itemId} style={{ borderBottomWidth: 1, borderColor: t.rule, paddingVertical: 8 }}>
    <P t={t}>{b.title ?? "No longer available"}</P><P t={t} muted>{b.itemType === "LESSON" ? "Lesson" : "Question"}{b.collection ? ` · ${b.collection}` : ""}</P>
    {b.available ? <Btn t={t} quiet label="Open" onPress={() => (b.itemType === "LESSON" ? openLesson(b.itemId) : practise(b.itemId))} /> : null}</View>)}</View>;
}

/** Bookmark toggle; the state comes from the server list. */
export function BookmarkToggle({ t, itemType, itemId }: { t: Theme; itemType: "LESSON" | "QUESTION"; itemId: string }) {
  const [on, setOn] = useState<boolean | null>(null);
  useEffect(() => { api<any>("GET", "/me/bookmarks").then((r) => setOn(r.bookmarks.some((b: any) => b.itemType === itemType && b.itemId === itemId))).catch(() => setOn(null)); }, [itemType, itemId]);
  if (on === null) return null;
  return <Btn t={t} quiet label={on ? "★ Bookmarked" : "☆ Bookmark"} onPress={async () => { try { if (on) await api("DELETE", `/me/bookmarks/${itemType}/${encodeURIComponent(itemId)}`); else await api("PUT", "/me/bookmarks", { itemType, itemId }); setOn(!on); } catch { /* shown as unchanged */ } }} />;
}

/** Current announcements for this person, shown under the top bar. */
export function AnnouncementsBar({ t }: { t: Theme }) {
  const [list, setList] = useState<any[]>([]); const [hide, setHide] = useState<string[]>([]);
  useEffect(() => { api<any>("GET", "/announcements").then((r) => setList(r.announcements)).catch(() => setList([])); }, []);
  const shown = list.filter((a) => !hide.includes(a.id));
  if (shown.length === 0) return null;
  return <View accessibilityRole="summary">{shown.map((a) => <View key={a.id} style={{ padding: 12, borderBottomWidth: 1, borderColor: t.rule, backgroundColor: t.surface }}>
    <Text style={{ color: t.ink, fontWeight: "700" }}>{a.title}</Text><Text style={{ color: t.ink }}>{a.body}</Text>
    <Btn t={t} quiet label="Dismiss" onPress={() => setHide([...hide, a.id])} /></View>)}</View>;
}
