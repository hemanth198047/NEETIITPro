import { Suspense, lazy, useEffect, useState } from "react";
import { I18nProvider, Key, LANGS, Lang, useI18n, tx } from "./i18n";
import { get } from "./api";
import { AuthProvider, useAuth } from "./auth";
import { ROLE_NAME } from "./api";
import { Link, match, navigate, usePath } from "./router";
import { Bell, BookOpen, Building2, CalendarCheck, ChartColumn, CircleUser, ClipboardList, CreditCard, FileText, GraduationCap, HeartHandshake, LayoutDashboard, LifeBuoy, ListChecks, ListTree, LogOut, Stethoscope, Megaphone, TrendingUp, MessageCircleQuestion, MessagesSquare, NotebookPen, PenTool, Presentation, Rocket, School, Search, Settings, ShieldCheck, Sparkles, Target, Users, Video, Wallet, Wrench } from "lucide-react";
import { Logo } from "./components/Brand";
import { Loading } from "./components/ui";
import { LessonPage, LessonsPage } from "./pages/Lessons";
import { PracticePage } from "./pages/Practice";
import { AttemptPage, TestsPage } from "./pages/Tests";
import { CurriculumPage, FamilyPage } from "./pages/Other";
import { DashboardPage, LandingPage, LoginPage } from "./pages/Home";
const GapsPage = lazy(() => import("./pages/Gaps").then((m) => ({ default: m.GapsPage })));
const GrowthPage = lazy(() => import("./pages/Growth").then((m) => ({ default: m.GrowthPage })));
const DiagnosePage = lazy(() => import("./pages/Gaps").then((m) => ({ default: m.DiagnosePage })));
const SyllabusPage = lazy(() => import("./pages/Syllabus").then((m) => ({ default: m.SyllabusPage })));
const SettingsPage = lazy(() => import("./pages/Settings").then((m) => ({ default: m.SettingsPage })));
const TeacherPage = lazy(() => import("./pages/Teacher").then((m) => ({ default: m.TeacherPage })));
const StudioPage = lazy(() => import("./pages/Studio").then((m) => ({ default: m.StudioPage })));
const OperationsPage = lazy(() => import("./pages/Operations").then((m) => ({ default: m.OperationsPage })));
const ContentToolsPage = lazy(() => import("./pages/ContentTools").then((m) => ({ default: m.ContentToolsPage })));
const StudyPage = lazy(() => import("./pages/Study").then((m) => ({ default: m.StudyPage })));
const CommunityPage = lazy(() => import("./pages/Community").then((m) => ({ default: m.CommunityPage })));
const SupportPage = lazy(() => import("./pages/Support").then((m) => ({ default: m.SupportPage })));
import { MyReportsPage } from "./pages/Reports";
import { DiagnosticPage, NotebookPage, PlanPage } from "./pages/Plan";
import { AdminPage, ChangePasswordPage, ClassesPage, DoubtsPage, MeetingsPage } from "./pages/Institution";
import { ManageNoticesPage, NoticesPage } from "./pages/Notices";
import { LaunchPage, QualityPage } from "./pages/Launch";
import { GuardianNeededPage } from "./pages/Account";
import { AccountPage, AdminBillingPage, BillingPage, ForgotPage, MfaRequiredPage, PlatformPage, ResetPage, SandboxCheckoutPage, VerifyEmailPage } from "./pages/Account";

interface NavItem { to: string; label: Key; roles: string[]; icon: React.ReactNode; group: Key }
const ALL = ["STUDENT", "PARENT", "TEACHER", "CONTENT_AUTHOR", "CONTENT_REVIEWER", "CONTENT_APPROVER", "INSTITUTE_ADMIN", "PLATFORM_ADMIN"];
const CONTENT = ["CONTENT_AUTHOR", "CONTENT_REVIEWER", "CONTENT_APPROVER"];
const I = (C: typeof Bell) => <C aria-hidden />;
const NAV: NavItem[] = [
  { to: "/", label: "nav.dashboard", roles: ["STUDENT"], icon: I(LayoutDashboard), group: "navg.learn" },
  { to: "/plan", label: "nav.plan", roles: ["STUDENT"], icon: I(CalendarCheck), group: "navg.learn" },
  { to: "/syllabus", label: "nav.syllabus", roles: ["STUDENT", "TEACHER", "PARENT", ...CONTENT], icon: I(ListChecks), group: "navg.learn" },
  { to: "/gaps", label: "nav.gaps", roles: ["STUDENT"], icon: I(Stethoscope), group: "navg.learn" },
  { to: "/growth", label: "nav.growth", roles: ["STUDENT"], icon: I(TrendingUp), group: "navg.learn" },
  { to: "/lessons", label: "nav.lessons", roles: ["STUDENT", "TEACHER", "PARENT", ...CONTENT], icon: I(BookOpen), group: "navg.learn" },
  { to: "/practice", label: "nav.practice", roles: ["STUDENT"], icon: I(Target), group: "navg.learn" },
  { to: "/tests", label: "nav.tests", roles: ["STUDENT"], icon: I(ClipboardList), group: "navg.learn" },
  { to: "/study", label: "nav.study", roles: ["STUDENT"], icon: I(Sparkles), group: "navg.learn" },
  { to: "/notebook", label: "nav.notebook", roles: ["STUDENT"], icon: I(NotebookPen), group: "navg.learn" },
  { to: "/reports", label: "nav.reports", roles: ["STUDENT"], icon: I(ChartColumn), group: "navg.learn" },
  { to: "/curriculum", label: "nav.curriculum", roles: ["STUDENT", "TEACHER", "INSTITUTE_ADMIN", "PLATFORM_ADMIN", ...CONTENT], icon: I(ListTree), group: "navg.learn" },
  { to: "/doubts", label: "nav.doubts", roles: ["STUDENT", "TEACHER", "INSTITUTE_ADMIN"], icon: I(MessageCircleQuestion), group: "navg.connect" },
  { to: "/community", label: "nav.community", roles: ["STUDENT", "TEACHER", "INSTITUTE_ADMIN"], icon: I(MessagesSquare), group: "navg.connect" },
  { to: "/classes", label: "nav.classes", roles: ["STUDENT", "TEACHER", "INSTITUTE_ADMIN"], icon: I(School), group: "navg.connect" },
  { to: "/meetings", label: "nav.meetings", roles: ["PARENT", "TEACHER", "STUDENT", "INSTITUTE_ADMIN"], icon: I(Video), group: "navg.connect" },
  { to: "/notices", label: "nav.notices", roles: ["STUDENT", "PARENT", "TEACHER", "INSTITUTE_ADMIN"], icon: I(Megaphone), group: "navg.connect" },
  { to: "/family", label: "nav.family", roles: ["STUDENT", "PARENT"], icon: I(HeartHandshake), group: "navg.connect" },
  { to: "/teaching", label: "nav.teaching", roles: ["TEACHER", "INSTITUTE_ADMIN"], icon: I(Presentation), group: "navg.manage" },
  { to: "/institute", label: "nav.institute", roles: ["INSTITUTE_ADMIN"], icon: I(Building2), group: "navg.manage" },
  { to: "/operations", label: "nav.operations", roles: ["INSTITUTE_ADMIN", "PLATFORM_ADMIN"], icon: I(Users), group: "navg.manage" },
  { to: "/finance", label: "nav.finance", roles: ["INSTITUTE_ADMIN"], icon: I(Wallet), group: "navg.manage" },
  { to: "/studio", label: "nav.studio", roles: CONTENT, icon: I(PenTool), group: "navg.content" },
  { to: "/content-tools", label: "nav.contentTools", roles: [...CONTENT, "PLATFORM_ADMIN"], icon: I(Wrench), group: "navg.content" },
  { to: "/quality", label: "nav.quality", roles: CONTENT, icon: I(ShieldCheck), group: "navg.content" },
  { to: "/launch", label: "nav.launch", roles: ["PLATFORM_ADMIN", "CONTENT_APPROVER"], icon: I(Rocket), group: "navg.content" },
  { to: "/manage-notices", label: "nav.manageNotices", roles: [...CONTENT, "PLATFORM_ADMIN"], icon: I(FileText), group: "navg.content" },
  { to: "/billing", label: "nav.billing", roles: ["STUDENT", "PARENT"], icon: I(CreditCard), group: "navg.account" },
  { to: "/platform", label: "nav.platform", roles: ["PLATFORM_ADMIN"], icon: I(GraduationCap), group: "navg.account" },
  { to: "/settings", label: "nav.settings", roles: ["PLATFORM_ADMIN"], icon: I(Settings), group: "navg.account" },
  { to: "/support", label: "nav.support", roles: ALL, icon: I(LifeBuoy), group: "navg.account" },
  { to: "/account", label: "nav.account", roles: ALL, icon: I(CircleUser), group: "navg.account" },
];
const GROUPS: Key[] = ["navg.learn", "navg.connect", "navg.manage", "navg.content", "navg.account"];
const initials = (name?: string) => (name ?? "?").split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w[0]!.toUpperCase()).join("");

/** Announcements for this person's roles; a dismissed one stays hidden in this browser. */
function Announcements() {
  const { t } = useI18n();
  const [list, setList] = useState<{ id: string; title: string; body: string; from: string }[]>([]);
  const [hidden, setHidden] = useState<string[]>(() => { try { return JSON.parse(localStorage.getItem("announce.hidden") ?? "[]"); } catch { return []; } });
  useEffect(() => { get<{ announcements: any[] }>("/announcements").then((r) => setList(r.announcements)).catch(() => setList([])); }, []);
  const hide = (id: string) => { const n = [...hidden, id].slice(-200); setHidden(n); try { localStorage.setItem("announce.hidden", JSON.stringify(n)); } catch { /* storage blocked */ } };
  const shown = list.filter((a) => !hidden.includes(a.id));
  if (shown.length === 0) return null;
  return <div role="region" aria-label={t("announce.title")}>{shown.map((a) => (
    <div key={a.id} className="announce"><p><strong>{a.title}</strong> <span className="small muted">({a.from})</span><br />{a.body}</p>
      <button className="btn quiet" onClick={() => hide(a.id)} aria-label={`${t("announce.dismiss")}: ${a.title}`}>{t("announce.dismiss")}</button></div>))}</div>;
}

function Shell({ children, path }: { children: React.ReactNode; path: string }) {
  const { me, signOut, has } = useAuth();
  const { t, lang, setLang } = useI18n();
  const [open, setOpen] = useState(false);
  const [q, setQ] = useState("");
  const [brand, setBrand] = useState<{ logoUrl?: string | null; logoAlt?: string | null } | null>(null);
  useEffect(() => { get<any>("/branding").then(setBrand).catch(() => setBrand(null)); }, []);
  useEffect(() => setOpen(false), [path]);
  const items = NAV.filter((n) => n.roles.some(has));
  const current = (to: string) => (to === "/" ? path === "/" : path.startsWith(to)) ? "page" as const : undefined;
  const role = me?.roles.map((r) => ROLE_NAME[r] ?? r).join(", ");
  const out = async () => { await signOut(); navigate("/login"); }; // to the sign-in form, not the public landing page
  return (
    <div className="shell">
      <a className="skip" href="#main">{t("shell.skip")}</a>
      <nav className="nav" aria-label={tx("app.main")} data-open={open}>
        <button className="btn quiet menu-btn" aria-expanded={open} onClick={() => setOpen(!open)}>{t("shell.menu")}</button>
        <Link to="/" className="logo-link"><Logo /></Link>
        {brand?.logoUrl ? <img className="brand-logo" src={brand.logoUrl} alt={brand.logoAlt ?? me?.tenant.name ?? ""} /> : null}
        <p className="brand-sub">{t("shell.brandSub")}</p>
        {GROUPS.map((g) => { const list = items.filter((n) => n.group === g); return list.length ? (
          <div key={g}><p className="nav-group">{t(g)}</p>
            <ul>{list.map((n) => <li key={n.to}><Link to={n.to} aria-current={current(n.to)}>{n.icon}{t(n.label)}</Link></li>)}</ul></div>) : null; })}
        <div className="who">
          <p><strong>{me?.displayName}</strong><br /><span className="muted">{role}<br />{me?.tenant.name}</span></p>
          <button className="btn quiet" onClick={out}><LogOut aria-hidden />{t("shell.signOut")}</button>
        </div>
      </nav>
      <div className="main-col">
        <header className="topbar">
          <form className="search" role="search" onSubmit={(e) => { e.preventDefault(); if (q.trim()) navigate(`/lessons?q=${encodeURIComponent(q.trim())}`); }}>
            <Search aria-hidden /><label htmlFor="top-search" className="visually-hidden">{t("shell.searchLabel")}</label>
            <input id="top-search" type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder={t("shell.searchHint")} />
          </form>
          <div className="spacer" />
          <label htmlFor="ui-lang" className="visually-hidden">{t("shell.language")}</label>
          <select id="ui-lang" value={lang} onChange={(e) => setLang(e.target.value as Lang)}>{LANGS.map((l) => <option key={l.code} value={l.code} lang={l.code}>{l.name}</option>)}</select>
          <Link to="/notices" className="icon-btn"><Bell aria-hidden /><span className="visually-hidden">{t("nav.notices")}</span></Link>
          <Link to="/account" className="me-chip"><span className="avatar" aria-hidden>{initials(me?.displayName)}</span>
            <span className="who-text"><span className="who-name">{me?.displayName}</span><br /><span className="who-role">{role}</span></span></Link>
        </header>
        {lang !== "en" ? <p className="small muted" style={{ margin: ".75rem clamp(1rem, 3vw, 2rem) 0" }}>{t("shell.languageNote")}</p> : null}
        <main id="main" tabIndex={-1}><Announcements />{children}</main>
      </div>
    </div>
  );
}

function Routes({ path }: { path: string }) {
  const { has } = useAuth();
  let m: Record<string, string> | null;
  if (path.split("?")[0] === "/") return has("STUDENT") ? <DashboardPage /> : <Landing />;
  if ((m = match("/lessons/:id", path))) return <LessonPage id={m.id} />;
  if (path.startsWith("/lessons")) return <LessonsPage />;
  if (path.startsWith("/practice")) return has("STUDENT") ? <PracticePage /> : <Denied />;
  if ((m = match("/attempts/:id", path))) return has("STUDENT") ? <AttemptPage id={m.id} /> : <Denied />;
  if (path.startsWith("/tests")) return has("STUDENT") ? <TestsPage /> : <Denied />;
  if (path.startsWith("/study")) return has("STUDENT") ? <Suspense fallback={<Loading what={tx("app.loading")} />}><StudyPage /></Suspense> : <Denied />;
  if (path.startsWith("/community")) return ["STUDENT", "TEACHER", "INSTITUTE_ADMIN"].some(has) ? <Suspense fallback={<Loading what={tx("app.loading")} />}><CommunityPage /></Suspense> : <Denied />;
  if (path.startsWith("/support")) return <Suspense fallback={<Loading what={tx("app.loading")} />}><SupportPage /></Suspense>;
  if (path.startsWith("/operations")) return has("INSTITUTE_ADMIN") || has("PLATFORM_ADMIN") ? <Suspense fallback={<Loading what={tx("app.loading")} />}><OperationsPage /></Suspense> : <Denied />;
  if (path.startsWith("/content-tools")) return [...CONTENT, "PLATFORM_ADMIN"].some(has) ? <Suspense fallback={<Loading what={tx("app.loading")} />}><ContentToolsPage /></Suspense> : <Denied />;
  if (path.startsWith("/plan")) return has("STUDENT") ? <PlanPage /> : <Denied />;
  if (path.startsWith("/diagnostic")) return has("STUDENT") ? <DiagnosticPage /> : <Denied />;
  if (path.startsWith("/doubts")) return has("STUDENT") || has("TEACHER") || has("INSTITUTE_ADMIN") ? <DoubtsPage /> : <Denied />;
  if (path.startsWith("/classes")) return has("STUDENT") || has("TEACHER") || has("INSTITUTE_ADMIN") ? <ClassesPage /> : <Denied />;
  if (path.startsWith("/meetings")) return <MeetingsPage />;
  if (path.startsWith("/institute")) return has("INSTITUTE_ADMIN") ? <AdminPage /> : <Denied />;
  if (path.startsWith("/notebook")) return has("STUDENT") ? <NotebookPage /> : <Denied />;
  if (path.startsWith("/reports")) return has("STUDENT") ? <MyReportsPage /> : <Denied />;
  if (path.startsWith("/family")) return has("STUDENT") || has("PARENT") ? <FamilyPage /> : <Denied />;
  if (path.startsWith("/teaching")) return ["TEACHER", "INSTITUTE_ADMIN"].some(has) ? <Suspense fallback={<Loading what={tx("app.loading")} />}><TeacherPage /></Suspense> : <Denied />;
  if (path.startsWith("/studio")) return ["CONTENT_AUTHOR", "CONTENT_REVIEWER", "CONTENT_APPROVER"].some(has) ? <Suspense fallback={<Loading what={tx("app.loadingStudio")} />}><StudioPage /></Suspense> : <Denied />;
  if (path.startsWith("/curriculum")) return <CurriculumPage />;
  if (path.startsWith("/syllabus")) return <SyllabusPage />;
  if (path === "/gaps") return <GapsPage />;
  if (path === "/growth") return has("STUDENT") ? <GrowthPage /> : <Denied />;
  if (path.startsWith("/diagnose/")) return <DiagnosePage concept={decodeURIComponent(path.slice("/diagnose/".length))} />;
  if (path === "/mistakes") return <Redirect to="/notebook" />;
  if ((m = match("/billing/sandbox/:id", path))) return has("STUDENT") || has("PARENT") ? <SandboxCheckoutPage orderId={m.id} /> : <Denied />;
  if (path.startsWith("/billing")) return has("STUDENT") || has("PARENT") ? <BillingPage /> : <Denied />;
  if (path.startsWith("/finance")) return has("INSTITUTE_ADMIN") ? <AdminBillingPage /> : <Denied />;
  if (path.startsWith("/platform")) return has("PLATFORM_ADMIN") ? <PlatformPage /> : <Denied />;
  if (path.startsWith("/settings")) return has("PLATFORM_ADMIN") ? <Suspense fallback={<Loading what={tx("app.loading")} />}><SettingsPage /></Suspense> : <Denied />;
  if (path.startsWith("/account")) return <AccountPage />;
  if (path.startsWith("/notices")) return <NoticesPage />;
  if (path.startsWith("/quality")) return ["CONTENT_AUTHOR", "CONTENT_REVIEWER", "CONTENT_APPROVER"].some(has) ? <QualityPage /> : <Denied />;
  if (path.startsWith("/launch")) return has("PLATFORM_ADMIN") || has("CONTENT_APPROVER") ? <LaunchPage /> : <Denied />;
  if (path.startsWith("/manage-notices")) return has("CONTENT_AUTHOR") || has("CONTENT_REVIEWER") || has("CONTENT_APPROVER") || has("PLATFORM_ADMIN") ? <ManageNoticesPage /> : <Denied />;
  return <NotFound />;
}
const NotFound = () => { const { t } = useI18n(); return <div className="page"><h1>{t("page.notFound")}</h1><p><Link to="/">{t("page.goStart")}</Link></p></div>; };
const Denied = () => { const { t } = useI18n(); return <div className="page"><h1>{t("page.denied")}</h1><p className="lede">{t("page.deniedLede")}</p></div>; };
const Landing = () => {
  const { me } = useAuth(); const { t } = useI18n();
  return <div className="page"><h1>{t("page.welcome", { name: me?.displayName ?? "" })}</h1><p className="lede">{t("page.welcomeLede")}</p></div>;
};

function Redirect({ to }: { to: string }) { useEffect(() => { navigate(to); }, [to]); return null; }

function ToHome() { useEffect(() => navigate("/"), []); return <Loading what={tx("app.starting")} />; }

function Gate() {
  const { me, loading, reload } = useAuth();
  const { stamp } = useI18n();
  const path = usePath();
  if (loading) return <Loading what={tx("app.starting")} />;
  const bare = path.split("?")[0];
  if (bare === "/verify-email") return <VerifyEmailPage onDone={() => { if (me) reload(); }} />; // ID-06: works signed in or not
  if (!me) return bare === "/forgot" ? <ForgotPage /> : bare === "/reset" ? <ResetPage /> : bare === "/" ? <LandingPage /> : <LoginPage />;
  if (bare === "/login") return <ToHome />; // already signed in
  if (me.mustChangePassword) return <ChangePasswordPage onDone={reload} />;
  if (me.mfaEnrollmentRequired) return <MfaRequiredPage onDone={reload} />;
  if (me.guardianConsentRequired) return <GuardianNeededPage />;
  return <Shell path={path}><Routes key={stamp} path={path} /></Shell>; // re-mounted when the language's strings arrive or change
}

export function App() { return <I18nProvider><AuthProvider><Gate /></AuthProvider></I18nProvider>; }
