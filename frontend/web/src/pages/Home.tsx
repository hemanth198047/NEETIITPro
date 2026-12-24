import { useEffect, useState } from "react";
import { Settings2, ArrowRight, BarChart3, BookOpen, Bot, Brain, CalendarDays, Check, ClipboardList, Clock, Eye, Flame, GraduationCap, HeartHandshake, Languages, LogIn, PenTool, RefreshCw, Search, ShieldCheck, Smartphone, Sparkles, Target, Trophy, TrendingUp, UserRound, Users, WifiOff } from "lucide-react";
import { ApiError, get, SUBJECT_NAME } from "../api";
import { useAuth } from "../auth";
import { Key, useI18n } from "../i18n";
import { Link, navigate } from "../router";
import { Logo, Mark, Ring, SubjectBadge, subjectIcon } from "../components/Brand";
import { ErrorNote, Loading, MathBlock, useLoad } from "../components/ui";
import { AiStudentCard } from "../components/Ai";

// ------------------------------------------------------------------ public landing page (signed out)
const JOURNEY: [Key, Key, React.ReactNode][] = [
  ["home.jOne", "home.jOneS", <Search aria-hidden />], ["home.jTwo", "home.jTwoS", <BookOpen aria-hidden />], ["home.jThree", "home.jThreeS", <Eye aria-hidden />],
  ["home.jFour", "home.jFourS", <Target aria-hidden />], ["home.jFive", "home.jFiveS", <PenTool aria-hidden />], ["home.jSix", "home.jSixS", <RefreshCw aria-hidden />],
  ["home.jSeven", "home.jSevenS", <ClipboardList aria-hidden />], ["home.jEight", "home.jEightS", <BarChart3 aria-hidden />], ["home.jNine", "home.jNineS", <TrendingUp aria-hidden />],
  ["home.jTen", "home.jTenS", <Trophy aria-hidden />],
];

export function LandingPage() {
  const { t } = useI18n();
  return (
    <div className="landing">
      <header className="land-nav">
        <Link to="/" className="logo-link"><Logo /></Link>
        <nav aria-label={t("home.siteNav")}><a href="#exams">{t("home.navExams")}</a><a href="#features">{t("home.navFeatures")}</a><a href="#parents">{t("home.navParents")}</a><a href="#faq">{t("home.navFaq")}</a></nav>
        <div className="row"><Link to="/login" className="btn quiet"><LogIn aria-hidden />{t("home.login")}</Link></div>
      </header>
      <main id="main">
        <section className="land-hero">
          <div>
            <p className="pill"><Sparkles aria-hidden />{t("home.pill")}</p>
            <h1>{t("home.titleOne")}<br />{t("home.titleTwo")}</h1>
            <p className="lede">{t("home.lede")}</p>
            <div className="row"><Link to="/login" className="btn lg">{t("home.cta")}<ArrowRight aria-hidden /></Link><a href="#features" className="btn quiet lg">{t("home.explore")}</a></div>
            <p className="small muted" style={{ marginTop: "1rem" }}><Check aria-hidden style={{ width: "1rem", verticalAlign: "-3px" }} /> {t("home.ctaNote")}</p>
          </div>
          <div className="preview" aria-label={t("home.previewLabel")} role="img">
            <div className="preview-bar"><i /><i /><i /><span>{t("home.previewTitle")}</span></div>
            <div className="preview-body">
              <div className="q-card"><p className="eyebrow">{t("home.sampleTag")}</p><p className="stem" style={{ fontSize: ".95rem" }}>{t("home.sampleQ")}</p>
                <div className="opt sel"><b>A</b> (v² sin² θ) / 2g <Check aria-hidden /></div><div className="opt"><b>B</b> (v² sin θ) / g</div><div className="opt"><b>C</b> (v² cos² θ) / 2g</div></div>
              <div className="stack">
                <div className="mini"><p className="eyebrow">{t("home.mastery")}</p><Ring value={78} label={t("home.mastered")} small /></div>
                <div className="mini"><p className="eyebrow">{t("home.formula")}</p><MathBlock latex={"\\int_a^b f(x)\\,dx = F(b) - F(a)"} plain="∫ f(x) dx = F(b) − F(a)" /></div>
              </div>
            </div>
          </div>
        </section>

        <section id="exams" className="land-sec"><p className="eyebrow">{t("home.examsEyebrow")}</p>
          <div className="grid three">
            {[["NEET-UG", "home.neetSub", ["BOTANY", "ZOOLOGY", "CHEMISTRY", "PHYSICS"]], ["JEE Main", "home.jeeMainSub", ["PHYSICS", "CHEMISTRY", "MATHEMATICS"]], ["JEE Advanced", "home.jeeAdvSub", ["PHYSICS", "CHEMISTRY", "MATHEMATICS"]]].map(([n, sub, subs]) => (
              <div className="panel exam-card" key={n as string}><div className="row" style={{ gap: ".75rem" }}><span className="ic blue kpi-ic"><GraduationCap aria-hidden /></span><div><h2 style={{ margin: 0 }}>{n as string}</h2><p className="small muted" style={{ margin: 0 }}>{t(sub as Key)}</p></div></div>
                <div className="row" style={{ gap: ".4rem", marginTop: "1rem" }}>{(subs as string[]).map((s) => <SubjectBadge key={s} subject={s} label={SUBJECT_NAME[s] ?? s} />)}</div></div>))}
          </div>
        </section>

        <section id="features" className="land-sec"><h2 className="sec-title">{t("home.journeyTitle")}</h2><p className="lede">{t("home.journeyLede")}</p>
          <ol className="journey">{JOURNEY.map(([a, b, ic], i) => <li key={a}><span className="j-ic">{ic}</span><b>{i + 1}. {t(a)}</b><span>{t(b)}</span></li>)}</ol>
        </section>

        <section className="land-sec grid two">
          <div className="panel"><p className="eyebrow">{t("home.fOneEyebrow")}</p><h2>{t("home.fOneTitle")}</h2><p className="muted">{t("home.fOneBody")}</p>
            <div className="equation"><MathBlock latex={"\\int (3x^2 + \\sin x)\\,dx = x^3 - \\cos x + C"} plain="∫(3x² + sin x) dx = x³ − cos x + C" /><MathBlock latex={"F = G\\,\\dfrac{m_1 m_2}{r^2}"} plain="F = G·m₁m₂/r²" /></div>
            <ul className="ticks"><li>{t("home.fOneA")}</li><li>{t("home.fOneB")}</li><li>{t("home.fOneC")}</li></ul></div>
          <div className="panel"><p className="eyebrow">{t("home.fTwoEyebrow")}</p><h2>{t("home.fTwoTitle")}</h2><p className="muted">{t("home.fTwoBody")}</p>
            <div className="chat"><p className="bubble ai"><Bot aria-hidden />{t("home.chatOne")}</p><p className="bubble me">{t("home.chatTwo")}</p><p className="bubble ai"><Bot aria-hidden />{t("home.chatThree")}</p></div>
            <p className="small muted">{t("home.fTwoNote")}</p></div>
        </section>

        <section id="parents" className="land-sec"><h2 className="sec-title">{t("home.whyTitle")}</h2>
          <div className="grid three">
            {([[<Languages aria-hidden />, "home.wOne", "home.wOneS"], [<WifiOff aria-hidden />, "home.wTwo", "home.wTwoS"], [<HeartHandshake aria-hidden />, "home.wThree", "home.wThreeS"], [<Users aria-hidden />, "home.wFour", "home.wFourS"], [<ShieldCheck aria-hidden />, "home.wFive", "home.wFiveS"], [<Smartphone aria-hidden />, "home.wSix", "home.wSixS"]] as [React.ReactNode, Key, Key][]).map(([ic, a, b]) => (
              <div className="kpi" key={a}><span className="ic blue">{ic}</span><div><b style={{ fontSize: "1rem" }}>{t(a)}</b><span>{t(b)}</span></div></div>))}
          </div>
        </section>

        <section id="faq" className="land-sec"><h2 className="sec-title">{t("home.faqTitle")}</h2>
          <div className="faq">{(["One", "Two", "Three", "Four"] as const).map((n) => <details key={n} className="check"><summary>{t(`home.q${n}` as Key)}</summary><p>{t(`home.a${n}` as Key)}</p></details>)}</div>
        </section>

        <section className="land-cta"><h2>{t("home.ctaTitle")}</h2><p>{t("home.ctaBody")}</p><Link to="/login" className="btn lg">{t("home.cta")}<ArrowRight aria-hidden /></Link></section>
      </main>
      <footer className="land-foot"><Logo sub={t("home.tagline")} /><p className="small">© {new Date().getFullYear()} NEETIITPro</p></footer>
    </div>
  );
}

// ------------------------------------------------------------------ sign in
const DEMO: [string, Key, React.ReactNode][] = [
  ["student@demo.neetiitpro.local", "home.roleStudent", <GraduationCap aria-hidden />], ["parent@demo.neetiitpro.local", "home.roleParent", <HeartHandshake aria-hidden />],
  ["teacher@demo.neetiitpro.local", "home.roleTeacher", <UserRound aria-hidden />], ["admin@demo.neetiitpro.local", "home.roleAdmin", <ShieldCheck aria-hidden />],
  ["author@neetiitpro.local", "home.roleAuthor", <PenTool aria-hidden />], ["reviewer@neetiitpro.local", "home.roleReviewer", <Eye aria-hidden />],
  ["approver@neetiitpro.local", "home.roleApprover", <Check aria-hidden />],
  ["platform.admin@neetiitpro.local", "home.rolePlatform", <Settings2 aria-hidden />],
];
const DEV_PW = "NEETIITPro#Dev2026";

function AuthFrame({ children }: { children: React.ReactNode }) {
  const { t } = useI18n();
  return (
    <div className="login">
      <div className="login-art">
        <Link to="/" className="logo-link light"><span className="logo"><Mark /><b>Neet<em>IIT</em>Pro</b></span></Link>
        <div>
          <h1>{t("home.tagline")}</h1>
          <ul className="ticks light"><li>{t("home.loginPOne")}</li><li>{t("home.loginPTwo")}</li><li>{t("home.loginPThree")}</li></ul>
        </div>
        <div className="row" style={{ gap: ".5rem" }}>{["PHYSICS", "CHEMISTRY", "MATHEMATICS", "BOTANY", "ZOOLOGY"].map((s) => <span key={s} className="art-chip">{subjectIcon(s)}{SUBJECT_NAME[s] ?? s}</span>)}</div>
      </div>
      <main className="login-form" id="main">{children}</main>
    </div>
  );
}

export function LoginPage() {
  const { signIn, completeMfa } = useAuth();
  const { t } = useI18n();
  const [email, setEmail] = useState(""); const [password, setPassword] = useState("");
  const [error, setError] = useState<unknown>(); const [busy, setBusy] = useState(false);
  const [challenge, setChallenge] = useState<string | null>(null); const [code, setCode] = useState("");
  const go = async (em: string, pw: string) => {
    setBusy(true); setError(undefined);
    try { const ch = await signIn(em, pw); if (ch) { setChallenge(ch); setBusy(false); } else if (location.pathname === "/login") navigate("/"); } catch (err) { setError(err); setBusy(false); }
  };
  const submit = (e: React.FormEvent) => { e.preventDefault(); go(email, password); };
  const submitCode = async (e: React.FormEvent) => {
    e.preventDefault(); setBusy(true); setError(undefined);
    try { await completeMfa(challenge!, code.trim()); if (location.pathname === "/login") navigate("/"); } catch (err) {
      setError(err); setBusy(false); setCode("");
      if (err instanceof ApiError && (err.code === "MFA_CHALLENGE_INVALID" || err.status === 429)) setChallenge(null); // expired or locked: start again
    }
  };
  if (challenge) return (
    <AuthFrame>
      <div className="auth-card">
        <h2 style={{ marginTop: 0 }}>{t("dash.enterYourCode")}</h2>
        <p className="muted">{t("dash.openYourAuthenticatorAppAnd")}</p>
        <form onSubmit={submitCode} noValidate>
          <div className="field"><label htmlFor="otp">{t("dash.code")}</label><input id="otp" inputMode="numeric" autoComplete="one-time-code" value={code} onChange={(e) => setCode(e.target.value)} autoFocus /></div>
          <ErrorNote error={error} />
          <div className="row"><button className="btn" type="submit" disabled={busy || code.trim().length < 6}>{busy ? t("dash.checking") : t("dash.continue")}</button>
            <button className="btn quiet" type="button" onClick={() => { setChallenge(null); setError(undefined); setPassword(""); }}>{t("dash.startAgain")}</button></div>
        </form>
        <p className="small muted" style={{ marginTop: "1rem" }}>{t("dash.twoStepSignInKeeps")}</p>
      </div>
    </AuthFrame>
  );
  const dev = import.meta.env.DEV || location.hostname === "localhost";
  return (
    <AuthFrame>
      <div className="auth-card">
        <h2 style={{ marginTop: 0 }}>{t("dash.signIn")}</h2>
        <p className="muted" style={{ marginTop: 0 }}>{t("home.loginLede")}</p>
        <form onSubmit={submit} noValidate>
          <div className="field"><label htmlFor="email">{t("dash.email")}</label><input id="email" type="email" autoComplete="username" value={email} onChange={(e) => setEmail(e.target.value)} required /></div>
          <div className="field"><label htmlFor="pw">{t("dash.password")}</label><input id="pw" type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} required /></div>
          <ErrorNote error={error} />
          <button className="btn lg" style={{ width: "100%" }} type="submit" disabled={busy || !email || !password}>{busy ? t("dash.signingIn") : t("dash.signIn")}</button>
        </form>
        <p style={{ textAlign: "center" }}><Link to="/forgot">{t("dash.forgotYourPassword")}</Link></p>
      </div>
      {dev ? (
        <section className="demo-accounts" aria-labelledby="demo-h">
          <h3 id="demo-h">{t("dash.localDevelopmentAccounts")}</h3>
          <p className="small muted">{t("home.demoHint")} <code>{DEV_PW}</code>. {t("home.demoNever")}</p>
          <ul className="acct-grid">{DEMO.map(([e, r, ic]) => (
            <li key={e}><button type="button" className="acct" disabled={busy} onClick={() => { setEmail(e); setPassword(DEV_PW); go(e, DEV_PW); }}>
              <span className="ic blue">{ic}</span><span><b>{t(r)}</b><span className="small muted">{e}</span></span></button></li>))}</ul>
        </section>
      ) : null}
    </AuthFrame>
  );
}

// ------------------------------------------------------------------ student dashboard
interface Mastery { conceptCode: string; title?: string; subject?: string; state: string; distinctQuestions: number; ci95Low: number; ci95High: number; explanation: string; algorithmVersion: string }
const STATE: Record<string, [string, Key]> = {
  NOT_STARTED: ["neutral", "home.stNotStarted"], INSUFFICIENT_EVIDENCE: ["neutral", "home.stTooEarly"], NEEDS_REPAIR: ["bad", "home.stRepair"],
  DEVELOPING: ["demo", "home.stDeveloping"], SECURE: ["ok", "home.stSecure"], REVIEW_DUE: ["demo", "home.stReview"],
};
const greetingKey = (h: number): Key => (h < 12 ? "home.morning" : h < 17 ? "home.afternoon" : "home.evening");
const pct = (a: number, b: number) => (b ? Math.round((a / b) * 100) : 0);

function MiniCalendar({ marked }: { marked: Set<string> }) {
  const { lang } = useI18n();
  const now = new Date(); const y = now.getFullYear(), m = now.getMonth();
  const first = new Date(y, m, 1); const start = (first.getDay() + 6) % 7; // weeks start on Monday
  const days = new Date(y, m + 1, 0).getDate();
  const cells: { d: number; out?: boolean; key: string }[] = [];
  for (let i = 0; i < start; i++) cells.push({ d: new Date(y, m, i - start + 1).getDate(), out: true, key: "p" + i });
  for (let d = 1; d <= days; d++) cells.push({ d, key: `${y}-${String(m + 1).padStart(2, "0")}-${String(d).padStart(2, "0")}` });
  const dow = Array.from({ length: 7 }, (_, i) => new Date(2024, 0, 1 + i).toLocaleDateString(lang, { weekday: "narrow" }));
  return (
    <div>
      <p style={{ margin: "0 0 .5rem", fontWeight: 600 }}>{now.toLocaleDateString(lang, { month: "long", year: "numeric" })}</p>
      <div className="mini-cal" role="presentation">
        {dow.map((d, i) => <span className="dow" key={"w" + i}>{d}</span>)}
        {cells.map((c) => <span key={c.key} className={"d" + (c.out ? " out" : "") + (!c.out && c.d === now.getDate() ? " today" : "") + (marked.has(c.key) ? " has" : "")}>{c.d}</span>)}
      </div>
    </div>
  );
}

export function DashboardPage() {
  const { me } = useAuth();
  const { t } = useI18n();
  const [d, error] = useLoad(() => get<any>("/dashboard"), []);
  const [sessions] = useLoad(() => get<any>("/me/study-sessions").catch(() => null), []);
  const [plan, setPlan] = useState<any>(undefined);
  useEffect(() => { get<any>("/plan/today").then(setPlan).catch((e) => setPlan(e instanceof ApiError && e.code === "ONBOARDING_REQUIRED" ? "setup" : null)); }, []);
  if (error) return <ErrorNote error={error} />;
  if (!d) return <Loading what={t("dash.loadingYourDashboard")} />;
  const mastery: Mastery[] = d.mastery;
  const weak = mastery.filter((m) => m.state === "NEEDS_REPAIR" || m.state === "REVIEW_DUE" || m.state === "DEVELOPING");
  const lessons = d.subjects.reduce((a: number, s: any) => a + s.lessons, 0), read = d.subjects.reduce((a: number, s: any) => a + s.lessonsRead, 0);
  const secure = mastery.filter((m) => m.state === "SECURE").length;
  const focus = sessions?.weekFocusMinutes ?? 0;
  const marked = new Set<string>((sessions?.sessions ?? []).map((s: any) => String(s.startedAt ?? s.date ?? "").slice(0, 10)));
  const first = me?.displayName.split(" ")[0] ?? "";
  const track = me?.studentProfile ? `${me.studentProfile.examTrack.replace(/_/g, " ").replace("AND", "&")} ${me.studentProfile.targetYear}` : "";
  return (
    <div className="page">
      <div className="page-head">
        <div><h1>{t(greetingKey(new Date().getHours()))}, {first} 👋</h1>
          <p className="lede">{track ? t("home.preparingFor", { track }) + " " : ""}{t("dash.hereIsWhereYouLeft")}</p></div>
        <Link to="/tests" className="btn quiet"><ClipboardList aria-hidden />{t("dash.takeAShortTest")}</Link>
      </div>
      {d.pendingParentRequests ? <div className="notice"><p>{t("dash.aParentHasAskedTo")}{" "}<Link to="/family">{t("dash.reviewTheRequest")}</Link>.</p></div> : null}

      <div className="stats grid" style={{ gridTemplateColumns: "repeat(auto-fit, minmax(13rem, 1fr))" }}>
        <div className="kpi"><span className="ic blue"><Clock aria-hidden /></span><div><b>{Math.floor(focus / 60)}h {focus % 60}m</b><span>{t("home.kStudy")}</span></div></div>
        <div className="kpi"><span className="ic teal"><BookOpen aria-hidden /></span><div><b>{read}/{lessons}</b><span>{t("home.kLessons")}</span></div></div>
        <div className="kpi"><span className="ic green"><Target aria-hidden /></span><div><b>{secure}</b><span>{t("home.kSecure")}</span></div></div>
        <div className="kpi"><span className="ic amber"><Flame aria-hidden /></span><div><b>{sessions?.weekSessions ?? 0}</b><span>{t("home.kSessions")}</span></div></div>
      </div>

      <div className="grid dash">
        <div className="grid">
          <section className="hero-card" aria-labelledby="today-h">
            <Brain className="glyph" aria-hidden />
            <p className="eyebrow" style={{ color: "#c7d6ff" }}>{t("home.continueEyebrow")}</p>
            <h2 id="today-h">{t("dash.today")}</h2>
            <p>{d.continueLearning ? t("home.continueBody", { title: d.continueLearning.title }) : t("home.startBody")}</p>
            <div className="row">
              {d.continueLearning ? <Link className="btn" to={`/lessons/${d.continueLearning.lessonId}`}>{t("dash.continueB")}{" "}{d.continueLearning.title}</Link> : <Link className="btn" to="/lessons">{t("dash.startALesson")}</Link>}
              {weak[0] ? <Link className="btn quiet" to={`/practice?concept=${encodeURIComponent(weak[0].conceptCode)}`}>{t("dash.repair")}{" "}{weak[0].title ?? weak[0].conceptCode}</Link> : <Link className="btn quiet" to="/practice">{t("dash.mixedPractice")}</Link>}
            </div>
          </section>

          <section className="panel" aria-labelledby="subj-h">
            <div className="panel-head"><h2 id="subj-h">{t("dash.lessonsBySubject")}</h2><Link to="/lessons" className="small">{t("home.viewAll")}</Link></div>
            <div className="grid three">{d.subjects.map((s: any) => (
              <Link key={s.subject} to={`/lessons?subject=${s.subject}`} className="course-card">
                <div className="cover subject-cover" data-s={s.subject}>{subjectIcon(s.subject)}</div>
                <SubjectBadge subject={s.subject} label={SUBJECT_NAME[s.subject] ?? s.subject} />
                <span className="small muted">{t("home.lessonsRead", { read: s.lessonsRead, total: s.lessons })} · {t("home.recall", { n: s.recallChecksPassed })}</span>
                <div className="bar" role="img" aria-label={`${pct(s.lessonsRead, s.lessons)}%`}><i style={{ width: pct(s.lessonsRead, s.lessons) + "%" }} /></div>
              </Link>))}</div>
          </section>

          <section className="panel" aria-labelledby="mastery-h">
            <div className="panel-head"><h2 id="mastery-h">{t("dash.mastery")}</h2><Link to="/reports" className="small">{t("home.viewAll")}</Link></div>
            <p className="small muted" style={{ marginTop: 0 }}>{d.note}</p>
            {mastery.length === 0 ? <p className="empty">{t("dash.answerAFewPracticeQuestions")}</p> : (
              <ul className="list">{mastery.map((m) => (
                <li key={m.conceptCode}><div style={{ maxWidth: "36rem" }}><div className="title">{m.title ?? m.conceptCode}</div><div className="small muted">{m.explanation}</div>
                  {m.distinctQuestions >= 3 ? <div className="small muted">{t("dash.likelyRangeOfYourTrue")}{" "}{Math.round(m.ci95Low * 100)}{t("dash.to")}{" "}{Math.round(m.ci95High * 100)}{t("dash.intervalFrom")}{" "}{m.distinctQuestions} {t("dash.questions")}</div> : null}</div>
                  <span className={"tag " + STATE[m.state][0]}>{t(STATE[m.state][1])}</span></li>))}</ul>)}
          </section>

          <section className="panel" aria-labelledby="recent-h">
            <div className="panel-head"><h2 id="recent-h">{t("dash.recentTests")}</h2><Link to="/tests" className="small">{t("home.viewAll")}</Link></div>
            {d.recentAttempts.length === 0 ? <p className="empty">{t("dash.noTestsYet")}{" "}<Link to="/tests">{t("dash.seeAvailableTests")}</Link>.</p> : (
              <ul className="list">{d.recentAttempts.map((a: any) => <li key={a.id}><Link to={`/attempts/${a.id}`}>{a.title}</Link><span className={"tag " + (a.status === "IN_PROGRESS" ? "warn" : "info")}>{a.status === "IN_PROGRESS" ? t("dash.inProgress") : `${a.score} / ${a.maxScore}`}</span></li>)}</ul>)}
          </section>
        </div>

        <aside className="grid">
          <section className="panel" aria-labelledby="prog-h"><div className="panel-head"><h2 id="prog-h">{t("home.progressTitle")}</h2></div>
            <Ring value={pct(read, lessons)} label={t("home.lessonsReadShort")} />
            <p className="small muted" style={{ textAlign: "center", margin: ".5rem 0 0" }}>{t("home.lessonsRead", { read, total: lessons })}</p></section>
          <section className="panel" aria-labelledby="plan-h">
            <div className="panel-head"><h2 id="plan-h">{t("home.todaysPlan")}</h2><Link to="/plan" className="small">{t("home.openPlan")}</Link></div>
            {plan === undefined ? <Loading /> : plan === "setup" ? <div><p className="muted small">{t("home.planSetup")}</p><Link to="/plan" className="btn"><CalendarDays aria-hidden />{t("home.planSetupBtn")}</Link></div>
              : !plan || plan.items.length === 0 ? <p className="empty">{t("plan.nothing")}</p> : (
              <ul className="plan-list">{plan.items.slice(0, 5).map((it: any) => <li key={it.id} className={it.status === "DONE" ? "done" : ""}><span className="tick">{it.status === "DONE" ? <Check aria-hidden style={{ width: ".9rem" }} /> : null}</span>
                <span><b>{it.title}</b><br /><span className="small muted">{it.startTime ? it.startTime + " · " : ""}{t("home.minutes", { n: it.minutes })}</span></span></li>)}</ul>)}
          </section>
          <section className="panel" aria-label={t("home.calendar")}><MiniCalendar marked={marked} /></section>
          <AiStudentCard />
        </aside>
      </div>
    </div>
  );
}

