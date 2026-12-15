import { Suspense, lazy, useEffect, useState } from "react";
import { AuthProvider, useAuth } from "./auth";
import { ROLE_NAME } from "./api";
import { Link, match, usePath } from "./router";
import { Loading } from "./components/ui";
import { LessonPage, LessonsPage } from "./pages/Lessons";
import { PracticePage } from "./pages/Practice";
import { AttemptPage, TestsPage } from "./pages/Tests";
import { CurriculumPage, DashboardPage, FamilyPage, LoginPage } from "./pages/Other";
const TeacherPage = lazy(() => import("./pages/Teacher").then((m) => ({ default: m.TeacherPage })));
const StudioPage = lazy(() => import("./pages/Studio").then((m) => ({ default: m.StudioPage })));
import { MyReportsPage } from "./pages/Reports";
import { DiagnosticPage, NotebookPage, PlanPage } from "./pages/Plan";
import { AdminPage, ChangePasswordPage, ClassesPage, DoubtsPage, MeetingsPage } from "./pages/Institution";
import { ManageNoticesPage, NoticesPage } from "./pages/Notices";
import { LaunchPage, QualityPage } from "./pages/Launch";
import { GuardianNeededPage } from "./pages/Account";
import { AccountPage, AdminBillingPage, BillingPage, ForgotPage, MfaRequiredPage, PlatformPage, ResetPage, SandboxCheckoutPage } from "./pages/Account";

interface NavItem { to: string; label: string; roles: string[] }
const NAV: NavItem[] = [
  { to: "/", label: "Dashboard", roles: ["STUDENT"] },
  { to: "/plan", label: "Today's plan", roles: ["STUDENT"] },
  { to: "/lessons", label: "Lessons", roles: ["STUDENT", "TEACHER", "PARENT", "CONTENT_AUTHOR", "CONTENT_REVIEWER", "CONTENT_APPROVER"] },
  { to: "/practice", label: "Practice", roles: ["STUDENT"] },
  { to: "/tests", label: "Tests", roles: ["STUDENT"] },
  { to: "/notebook", label: "Error notebook", roles: ["STUDENT"] },
  { to: "/doubts", label: "Doubts", roles: ["STUDENT", "TEACHER", "INSTITUTE_ADMIN"] },
  { to: "/classes", label: "Classes", roles: ["STUDENT", "TEACHER", "INSTITUTE_ADMIN"] },
  { to: "/meetings", label: "Meetings", roles: ["PARENT", "TEACHER", "STUDENT", "INSTITUTE_ADMIN"] },
  { to: "/institute", label: "Institute", roles: ["INSTITUTE_ADMIN"] },
  { to: "/reports", label: "My reports", roles: ["STUDENT"] },
  { to: "/family", label: "Family access", roles: ["STUDENT", "PARENT"] },
  { to: "/teaching", label: "Teaching", roles: ["TEACHER", "INSTITUTE_ADMIN"] },
  { to: "/studio", label: "Content studio", roles: ["CONTENT_AUTHOR", "CONTENT_REVIEWER", "CONTENT_APPROVER"] },
  { to: "/notices", label: "Admission notices", roles: ["STUDENT", "PARENT", "TEACHER", "INSTITUTE_ADMIN"] },
  { to: "/quality", label: "Quality checks", roles: ["CONTENT_AUTHOR", "CONTENT_REVIEWER", "CONTENT_APPROVER"] },
  { to: "/launch", label: "Launch readiness", roles: ["PLATFORM_ADMIN", "CONTENT_APPROVER"] },
  { to: "/manage-notices", label: "Manage notices", roles: ["CONTENT_AUTHOR", "CONTENT_REVIEWER", "CONTENT_APPROVER", "PLATFORM_ADMIN"] },
  { to: "/billing", label: "Plans", roles: ["STUDENT", "PARENT"] },
  { to: "/finance", label: "Billing and privacy", roles: ["INSTITUTE_ADMIN"] },
  { to: "/platform", label: "Platform", roles: ["PLATFORM_ADMIN"] },
  { to: "/account", label: "Account and privacy", roles: ["STUDENT", "PARENT", "TEACHER", "CONTENT_AUTHOR", "CONTENT_REVIEWER", "CONTENT_APPROVER", "INSTITUTE_ADMIN", "PLATFORM_ADMIN"] },
  { to: "/curriculum", label: "Exams and coverage", roles: ["STUDENT", "TEACHER", "INSTITUTE_ADMIN", "PLATFORM_ADMIN", "CONTENT_REVIEWER", "CONTENT_APPROVER", "CONTENT_AUTHOR"] },
];

function Shell({ children, path }: { children: React.ReactNode; path: string }) {
  const { me, signOut, has } = useAuth();
  const [open, setOpen] = useState(false);
  useEffect(() => setOpen(false), [path]);
  const items = NAV.filter((n) => n.roles.some(has));
  const current = (to: string) => (to === "/" ? path === "/" : path.startsWith(to)) ? "page" as const : undefined;
  return (
    <div className="shell">
      <a className="skip" href="#main">Skip to content</a>
      <nav className="nav" aria-label="Main" data-open={open}>
        <button className="btn quiet menu-btn" aria-expanded={open} onClick={() => setOpen(!open)}>Menu</button>
        <p className="brand">NEETIITPro</p>
        <p className="brand-sub">NEET and JEE preparation</p>
        <ul>{items.map((n) => <li key={n.to}><Link to={n.to} aria-current={current(n.to)}>{n.label}</Link></li>)}</ul>
        <div className="who">
          <p><strong>{me?.displayName}</strong><br /><span className="muted">{me?.roles.map((r) => ROLE_NAME[r] ?? r).join(", ")}<br />{me?.tenant.name}</span></p>
          <button className="btn quiet" onClick={signOut}>Sign out</button>
          <p className="small muted" style={{ marginTop: "1rem" }}>AI features: off. Everything here works without AI.</p>
        </div>
      </nav>
      <main id="main" tabIndex={-1}>{children}</main>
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
  if (path.startsWith("/plan")) return has("STUDENT") ? <PlanPage /> : <Denied />;
  if (path.startsWith("/diagnostic")) return has("STUDENT") ? <DiagnosticPage /> : <Denied />;
  if (path.startsWith("/doubts")) return has("STUDENT") || has("TEACHER") || has("INSTITUTE_ADMIN") ? <DoubtsPage /> : <Denied />;
  if (path.startsWith("/classes")) return has("STUDENT") || has("TEACHER") || has("INSTITUTE_ADMIN") ? <ClassesPage /> : <Denied />;
  if (path.startsWith("/meetings")) return <MeetingsPage />;
  if (path.startsWith("/institute")) return has("INSTITUTE_ADMIN") ? <AdminPage /> : <Denied />;
  if (path.startsWith("/notebook")) return has("STUDENT") ? <NotebookPage /> : <Denied />;
  if (path.startsWith("/reports")) return has("STUDENT") ? <MyReportsPage /> : <Denied />;
  if (path.startsWith("/family")) return has("STUDENT") || has("PARENT") ? <FamilyPage /> : <Denied />;
  if (path.startsWith("/teaching")) return ["TEACHER", "INSTITUTE_ADMIN"].some(has) ? <Suspense fallback={<Loading what="Loading" />}><TeacherPage /></Suspense> : <Denied />;
  if (path.startsWith("/studio")) return ["CONTENT_AUTHOR", "CONTENT_REVIEWER", "CONTENT_APPROVER"].some(has) ? <Suspense fallback={<Loading what="Loading studio" />}><StudioPage /></Suspense> : <Denied />;
  if (path.startsWith("/curriculum")) return <CurriculumPage />;
  if ((m = match("/billing/sandbox/:id", path))) return has("STUDENT") || has("PARENT") ? <SandboxCheckoutPage orderId={m.id} /> : <Denied />;
  if (path.startsWith("/billing")) return has("STUDENT") || has("PARENT") ? <BillingPage /> : <Denied />;
  if (path.startsWith("/finance")) return has("INSTITUTE_ADMIN") ? <AdminBillingPage /> : <Denied />;
  if (path.startsWith("/platform")) return has("PLATFORM_ADMIN") ? <PlatformPage /> : <Denied />;
  if (path.startsWith("/account")) return <AccountPage />;
  if (path.startsWith("/notices")) return <NoticesPage />;
  if (path.startsWith("/quality")) return ["CONTENT_AUTHOR", "CONTENT_REVIEWER", "CONTENT_APPROVER"].some(has) ? <QualityPage /> : <Denied />;
  if (path.startsWith("/launch")) return has("PLATFORM_ADMIN") || has("CONTENT_APPROVER") ? <LaunchPage /> : <Denied />;
  if (path.startsWith("/manage-notices")) return has("CONTENT_AUTHOR") || has("CONTENT_REVIEWER") || has("CONTENT_APPROVER") || has("PLATFORM_ADMIN") ? <ManageNoticesPage /> : <Denied />;
  return <div className="page"><h1>Page not found</h1><p><Link to="/">Go to the start page</Link></p></div>;
}
const Denied = () => <div className="page"><h1>Not available for your role</h1><p className="lede">Your account doesn't have access to this page.</p></div>;
const Landing = () => {
  const { me } = useAuth();
  return (
    <div className="page"><h1>Welcome, {me?.displayName}</h1>
      <p className="lede">Use the menu to open the tools for your role. Class and batch rosters, attendance and institute reports arrive in a later phase; for now teachers can build, assign and review tests under Teaching.</p></div>
  );
};

function Gate() {
  const { me, loading, reload } = useAuth();
  const path = usePath();
  if (loading) return <Loading what="Starting" />;
  const bare = path.split("?")[0];
  if (!me) return bare === "/forgot" ? <ForgotPage /> : bare === "/reset" ? <ResetPage /> : <LoginPage />;
  if (me.mustChangePassword) return <ChangePasswordPage onDone={reload} />;
  if (me.mfaEnrollmentRequired) return <MfaRequiredPage onDone={reload} />;
  if (me.guardianConsentRequired) return <GuardianNeededPage />;
  return <Shell path={path}><Routes path={path} /></Shell>;
}

export function App() { return <AuthProvider><Gate /></AuthProvider>; }
