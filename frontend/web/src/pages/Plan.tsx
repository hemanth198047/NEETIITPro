import { CircleCheck, NotebookPen, PenLine, Trophy } from "lucide-react";
import { useId, useState } from "react";
import { client, get, post, put, uuid } from "../api";
import { Answer, ClientQuestion, ErrorNote, Loading, QuestionInputs, useLoad } from "../components/ui";
import { Link } from "../router";
import { applyAccessibility } from "../auth";
import { PlanCalendar, TimetableEditor } from "../components/PlanCalendar";
import { Tabs } from "../components/kit";
import { Key, useI18n, tx } from "../i18n";

const KIND: Record<string, Key> = { REVISION: "plan.kindRevise", REPAIR: "plan.kindRepair", LESSON: "plan.kindLesson", TEST: "plan.kindTest" };
const CAUSE: Record<string, string> = { KNOWLEDGE_GAP: "I did not know it", MISCONCEPTION: "I believed something wrong", CALCULATION: "Calculation slip", READING: "Misread the question", TIME_PRESSURE: "Ran out of time", GUESSING: "I guessed" };

function Field({ label, children }: { label: string; children: (id: string) => React.ReactNode }) { const id = useId(); return <div className="field"><label htmlFor={id}>{label}</label>{children(id)}</div>; }

// ------------------------------------------------------------------ onboarding / study profile
export function ProfileForm({ initial, onSaved }: { initial?: any; onSaved(): void }) {
  const [f, setF] = useState<any>({ examTrack: initial?.examTrack ?? "NEET_UG", targetYear: initial?.targetYear ?? 2027, classLevel: initial?.classLevel ?? "CLASS_12", preferredLanguage: initial?.preferredLanguage ?? "en",
    weeklyStudyHours: initial?.weeklyStudyHours ?? 20, studyDaysPerWeek: initial?.studyDaysPerWeek ?? 6, goalNote: initial?.goalNote ?? "", targetExamDate: initial?.targetExamDate ?? "", quietStart: initial?.quietStart?.slice(0, 5) ?? "", quietEnd: initial?.quietEnd?.slice(0, 5) ?? "",
    accessibility: initial?.accessibility ?? {}, studyFrom: initial?.studyFrom ?? "", studyTo: initial?.studyTo ?? "" });
  const [err, setErr] = useState<unknown>(); const u = (k: string, v: any) => setF({ ...f, [k]: v });
  const save = async (e: React.FormEvent) => {
    e.preventDefault(); setErr(undefined);
    try { const saved = await put<any>("/me/study-profile", { ...f, targetYear: Number(f.targetYear), weeklyStudyHours: Number(f.weeklyStudyHours), studyDaysPerWeek: Number(f.studyDaysPerWeek), goalNote: f.goalNote || null, targetExamDate: f.targetExamDate || null, quietStart: f.quietStart || null, quietEnd: f.quietEnd || null, studyFrom: f.studyFrom || null, studyTo: f.studyTo || null }); applyAccessibility(saved.accessibility); onSaved(); }
    catch (x) { setErr(x); }
  };
  return (
    <form onSubmit={save} aria-labelledby="pf-h"><h2 id="pf-h">{tx("plan.yourStudyProfile")}</h2>
      <p className="lede">{tx("plan.thisLetsThePlanFit")}</p>
      <div className="row">
        <Field label={tx("plan.examYouArePreparingFor")}>{(id) => <select id={id} value={f.examTrack} onChange={(e) => u("examTrack", e.target.value)}><option value="NEET_UG">{tx("plan.neetUg")}</option><option value="JEE_MAIN_P1">{tx("plan.jeeMainBEB")}</option><option value="JEE_ADVANCED">{tx("plan.jeeAdvanced")}</option><option value="NEET_AND_JEE">{tx("plan.bothNeetAndJee")}</option></select>}</Field>
        <Field label={tx("plan.examYear")}>{(id) => <input id={id} type="text" inputMode="numeric" value={f.targetYear} onChange={(e) => u("targetYear", e.target.value)} style={{ maxWidth: "7rem" }} />}</Field>
        <Field label={tx("plan.whereAreYouNow")}>{(id) => <select id={id} value={f.classLevel} onChange={(e) => u("classLevel", e.target.value)}><option value="CLASS_11">{tx("plan.class")}</option><option value="CLASS_12">{tx("plan.classB")}</option><option value="DROP_YEAR">{tx("plan.repeatingDropYear")}</option></select>}</Field>
        <Field label={tx("plan.language")}>{(id) => <select id={id} value={f.preferredLanguage} onChange={(e) => u("preferredLanguage", e.target.value)}><option value="en">{tx("plan.english")}</option><option value="hi">{tx("plan.hindi")}</option><option value="te">{tx("plan.telugu")}</option></select>}</Field>
      </div>
      <div className="row">
        <Field label={tx("plan.hoursYouCanStudyIn")}>{(id) => <input id={id} type="text" inputMode="numeric" value={f.weeklyStudyHours} onChange={(e) => u("weeklyStudyHours", e.target.value)} style={{ maxWidth: "7rem" }} />}</Field>
        <Field label={tx("plan.studyDaysPerWeek")}>{(id) => <input id={id} type="text" inputMode="numeric" value={f.studyDaysPerWeek} onChange={(e) => u("studyDaysPerWeek", e.target.value)} style={{ maxWidth: "7rem" }} />}</Field>
        <Field label={tx("plan.yourExamDateOptional")}>{(id) => <input id={id} type="date" value={f.targetExamDate} onChange={(e) => u("targetExamDate", e.target.value)} />}</Field>
      </div>
      <p className="hint-text">{tx("plan.enterTheDateYourselfAnd")}</p>
      <Field label={tx("plan.yourGoalInYourOwn")}>{(id) => <textarea id={id} rows={2} value={f.goalNote} onChange={(e) => u("goalNote", e.target.value)} style={{ maxWidth: "36rem" }} />}</Field>
      <div className="row"><Field label={tx("plan.iUsuallyStudyFromOptional")}>{(id) => <input id={id} type="time" value={f.studyFrom} onChange={(e) => u("studyFrom", e.target.value)} />}</Field><Field label={tx("plan.until")}>{(id) => <input id={id} type="time" value={f.studyTo} onChange={(e) => u("studyTo", e.target.value)} />}</Field></div>
      <p className="hint-text">{tx("plan.withStudyHoursAndA")}</p>
      <div className="row"><Field label={tx("plan.quietHoursStartOptional")}>{(id) => <input id={id} type="time" value={f.quietStart} onChange={(e) => u("quietStart", e.target.value)} />}</Field><Field label={tx("plan.quietHoursEnd")}>{(id) => <input id={id} type="time" value={f.quietEnd} onChange={(e) => u("quietEnd", e.target.value)} />}</Field></div>
      <fieldset className="options"><legend>{tx("plan.accessibilityPreferencesOptional")}</legend>
        {[["largeText", "Larger text"], ["reducedMotion", "Reduce motion"], ["highContrast", "Higher contrast"], ["textFirst", "Text-first, lighter pages"]].map(([k, t]) => <label key={k} className="opt" style={{ maxWidth: "24rem" }}><input type="checkbox" checked={!!f.accessibility[k]} onChange={(e) => u("accessibility", { ...f.accessibility, [k]: e.target.checked })} /><span>{t}</span></label>)}
        <p className="hint-text">{tx("plan.theseApplyAsSoonAs")}</p></fieldset>
      <button className="btn">{tx("plan.saveProfile")}</button><ErrorNote error={err} />
    </form>
  );
}

// ------------------------------------------------------------------ baseline diagnostic through normal practice
export function DiagnosticPage() {
  const [d, e, reload] = useLoad(() => get<any>("/diagnostic"), []);
  const [answer, setAnswer] = useState<Answer>(null); const [conf, setConf] = useState(""); const [fb, setFb] = useState<any>(null); const [err, setErr] = useState<unknown>(); const [t0] = useState(Date.now());
  if (e) return <ErrorNote error={e} />;
  if (!d) return <Loading what={tx("plan.preparingYourBaselineCheck")} />;
  if (d.complete) return <div className="page"><h1>{tx("plan.baselineCheck")}</h1><div className="notice ok"><p>{tx("plan.youHaveAnsweredOneQuestion")}{" "}{d.total} {tx("plan.topicsYourPlanNowUses")}</p></div><p><Link className="btn" to="/plan">{tx("plan.goToTodaySPlan")}</Link></p><p className="small muted">{d.note}</p></div>;
  const q: ClientQuestion = d.question;
  const submit = async () => { setErr(undefined); try { setFb(await post("/practice/answer", { questionId: q.id, clientEventId: uuid(), answer, confidence: conf || null, hintsUsed: 0, timeMs: Date.now() - t0 })); } catch (x) { setErr(x); } };
  return (
    <div className="page"><h1>{tx("plan.baselineCheck")}</h1>
      <p className="lede">{tx("plan.oneQuestionPerTopic")}{" "}{d.done} {tx("plan.of")}{" "}{d.total} {tx("plan.doneThereIsNoPass")}{" "}{d.note}</p>
      <ErrorNote error={err} />
      <section className="question" aria-labelledby="dq"><p className="stem" id="dq">{q.stem}</p>
        <QuestionInputs q={q} answer={answer} onChange={setAnswer} disabled={!!fb} feedback={fb ? { key: new Set(fb.optionFeedback.filter((o: any) => o.isCorrect).map((o: any) => o.id)), notes: Object.fromEntries(fb.optionFeedback.map((o: any) => [o.id, o.explanation])) } : undefined} />
        {!fb ? <><fieldset className="options"><legend>{tx("plan.howSureAreYou")}</legend><div className="confidence">{[["LOW", "Guessing"], ["MEDIUM", "Fairly sure"], ["HIGH", "Certain"]].map(([v, t]) => <label key={v}><input type="radio" name="dc" checked={conf === v} onChange={() => setConf(v)} />{t}</label>)}</div></fieldset>
          <button className="btn" disabled={answer === null} onClick={submit}>{tx("plan.checkAnswer")}</button></> :
          <div aria-live="polite"><p><strong>{fb.outcome.includes("CORRECT") ? tx("plan.correct") : tx("plan.notCorrect")}</strong> {fb.solution}</p><button className="btn" onClick={() => { setFb(null); setAnswer(null); setConf(""); reload(); }}>{tx("plan.nextTopic")}</button></div>}
      </section>
    </div>
  );
}

// ------------------------------------------------------------------ today's plan
function ItemRow({ it, onChanged }: { it: any; onChanged(): void }) {
  const { t } = useI18n();
  const [mode, setMode] = useState<"" | "SKIP" | "MOVE_TOMORROW" | "CHANGE_MINUTES">(""); const [reason, setReason] = useState(""); const [mins, setMins] = useState("15"); const [err, setErr] = useState<unknown>();
  const act = async (action: string) => { setErr(undefined); try { await post(`/plan/items/${it.id}/override`, { action, reason, minutes: Number(mins) }); setMode(""); setReason(""); onChanged(); } catch (x) { setErr(x); } };
  const link = it.kind === "LESSON" ? `/lessons/${it.ref}` : it.kind === "TEST" ? "/tests" : `/practice?concept=${encodeURIComponent(it.ref)}`;
  return (
    <li style={{ display: "block", opacity: it.status === "PLANNED" ? 1 : 0.7 }}>
      <div className="row" style={{ justifyContent: "space-between" }}>
        <div style={{ maxWidth: "40rem" }}><span className="tag neutral">{t(KIND[it.kind])}</span> <span className="title">{it.title}</span> <span className="small muted">{t("plan.minutes", { n: it.minutes })}{it.startTime ? " · " + t("plan.at", { time: it.startTime }) : ""}</span>
          <div className="small">{it.why}</div>{it.overrideReason ? <div className="small muted">{t("plan.changed")} {it.overrideReason}</div> : null}</div>
        {it.status === "PLANNED" ? <div className="row"><Link className="btn quiet" to={link}>{t("plan.open")}</Link><button className="btn quiet" onClick={() => act("DONE")}>{t("plan.markDone")}</button>
          <button className="btn quiet" onClick={() => setMode("SKIP")}>{t("plan.skip")}</button><button className="btn quiet" onClick={() => setMode("MOVE_TOMORROW")}>{t("plan.tomorrow")}</button><button className="btn quiet" onClick={() => setMode("CHANGE_MINUTES")}>{t("plan.changeTime")}</button></div>
          : <span className={"tag " + (it.status === "DONE" ? "ok" : "neutral")}>{it.status === "DONE" ? t("plan.done") : it.status === "SKIPPED" ? t("plan.skipped") : t("plan.moved")}</span>}
      </div>
      {mode ? <div className="field" style={{ marginTop: ".5rem" }}>
        {mode === "CHANGE_MINUTES" ? <><label htmlFor={`m-${it.id}`}>{t("plan.newLength")}</label><input id={`m-${it.id}`} type="text" inputMode="numeric" value={mins} onChange={(e) => setMins(e.target.value)} style={{ maxWidth: "6rem" }} /></> : null}
        <label htmlFor={`r-${it.id}`}>{t("plan.why")}</label><input id={`r-${it.id}`} type="text" value={reason} onChange={(e) => setReason(e.target.value)} style={{ maxWidth: "26rem" }} />
        <div className="row" style={{ marginTop: ".5rem" }}><button className="btn" disabled={reason.trim().length < 5} onClick={() => act(mode)}>{t("plan.confirm")}</button><button className="btn quiet" onClick={() => setMode("")}>{t("common.cancel")}</button></div></div> : null}
      <ErrorNote error={err} />
    </li>
  );
}

export function PlanPage() {
  const { t } = useI18n();
  const [tab, setTab] = useState<"today" | "calendar" | "timetable">("today");
  const [prof, pe, reloadProf] = useLoad(() => get<any>("/me/study-profile"), []);
  const [plan, e, reload] = useLoad(() => (prof?.onboarded ? get<any>("/plan/today") : Promise.resolve(null)), [prof?.onboarded]);
  const [diag] = useLoad(() => (prof?.onboarded ? get<any>("/diagnostic") : Promise.resolve(null)), [prof?.onboarded]);
  const [rev] = useLoad(() => (prof?.onboarded ? get<any>("/revision") : Promise.resolve(null)), [prof?.onboarded]);
  const [week] = useLoad(() => (prof?.onboarded ? get<any>("/plan/week") : Promise.resolve(null)), [prof?.onboarded, plan]);
  const [editing, setEditing] = useState(false);
  if (pe) return <ErrorNote error={pe} />;
  if (!prof) return <Loading />;
  if (!prof.onboarded || editing) return <div className="page"><h1>{t("plan.title")}</h1><ProfileForm initial={prof.onboarded ? prof : undefined} onSaved={() => { setEditing(false); reloadProf(); }} /></div>;
  const tabs: ["today" | "calendar" | "timetable", string][] = [["today", t("plan.tabToday")], ["calendar", t("plan.calendar")], ["timetable", t("plan.timetable")]];
  if (tab !== "today") return (
    <div className="page"><h1>{t("plan.title")}</h1>
      <Tabs<"today" | "calendar" | "timetable"> label={t("plan.title")} tabs={tabs} value={tab} onChange={setTab} />
      {tab === "calendar" ? <PlanCalendar /> : <TimetableEditor />}
    </div>);
  return (
    <div className="page"><h1>{t("plan.tabToday")}</h1>
      <Tabs<"today" | "calendar" | "timetable"> label={t("plan.title")} tabs={tabs} value={tab} onChange={setTab} />
      <p className="lede">{t("plan.lede")}</p>
      <ErrorNote error={e} />
      {diag && !diag.complete ? <div className="notice"><p><Link to="/diagnostic">{t("plan.baseline")}</Link> ({t("plan.baselineCount", { done: diag.done, total: diag.total })})</p></div> : null}
      {!plan ? <Loading what={t("common.loading")} /> : (
        <>
          {plan.messages.map((m: string, i: number) => <div key={i} className="notice"><p>{m}</p></div>)}
          <p className="small muted">{t("plan.budget", { daily: plan.dailyMinutes, usable: plan.usableMinutes, planned: plan.plannedMinutes, breaks: plan.breakMinutes })}{plan.daysToExam != null ? " " + t("plan.daysToExam", { n: plan.daysToExam }) + " " + plan.examDateNote : ""}</p>
          {plan.items.length === 0 ? <p className="empty">{t("plan.nothing")} {plan.note}</p> :
            <ul className="list">{plan.items.map((it: any) => <ItemRow key={it.id} it={it} onChanged={reload} />)}</ul>}
          {plan.deferred.length ? <details className="check"><summary>{t("plan.deferred", { n: plan.deferred.length })}</summary><ul>{plan.deferred.map((d: any, i: number) => <li key={i}>{d.title} ({d.minutes} {tx("plan.min")}{" "}{d.why}</li>)}</ul></details> : null}
          <p className="small muted">{t("plan.rules")} {plan.algorithmVersion}. {plan.note}</p>
        </>)}
      <h2>{t("plan.dueRevision")}</h2>
      {!rev ? <Loading /> : rev.items.length === 0 ? <p className="empty">{t("plan.noRevision", { days: rev.intervalsDays })}</p> :
        <ul className="list">{rev.items.map((r: any) => <li key={r.conceptCode}><div style={{ maxWidth: "38rem" }}><div className="title">{r.title}</div><div className="small muted">{r.why}</div></div><div className="row"><span className={"tag " + (r.overdue ? "demo" : "neutral")}>{r.overdue ? t("plan.dueNow") : t("plan.dueOn", { date: new Date(r.dueAt).toLocaleDateString("en-IN", { timeZone: "Asia/Kolkata" }) })}</span><Link className="btn quiet" to={`/practice?concept=${encodeURIComponent(r.conceptCode)}`}>{t("plan.practise")}</Link></div></li>)}</ul>}
      <h2>{t("plan.week")}</h2>
      {week ? <><div className="table-wrap"><table><thead><tr><th scope="col">{t("plan.day")}</th><th className="num" scope="col">{t("plan.plannedMinutes")}</th><th scope="col">{t("plan.items")}</th></tr></thead>
        <tbody>{week.days.map((d: any) => <tr key={d.date}><th scope="row">{new Date(d.date + "T00:00:00").toLocaleDateString("en-IN", { weekday: "short", day: "numeric", month: "short" })}{d.forecast ? <> <span className="tag neutral">{t("plan.forecast")}</span></> : null}</th><td className="num">{d.plannedMinutes}</td><td>{d.items.length ? d.items.map((i: any) => i.title).join("; ") : <span className="muted">{t("plan.nothingThatDay")}</span>}</td></tr>)}</tbody></table></div>
        <p className="small muted">{week.forecastNote}</p></> : <Loading />}
      <p style={{ marginTop: "1rem" }}><button className="btn quiet" onClick={() => setEditing(true)}>{t("plan.editProfile")}</button></p>
      <Outcomes />
    </div>
  );
}

// ------------------------------------------------------------------ four separate progress signals
function Outcomes() {
  const [o, e] = useLoad(() => get<any>("/progress/outcomes"), []);
  if (e) return <ErrorNote error={e} />;
  if (!o) return <Loading />;
  const rows: [string, string, string][] = [
    ["Topics secure", `${o.syllabusMastery.byState.SECURE ?? 0} of ${o.syllabusMastery.conceptsWithContent} topics with questions${o.syllabusMastery.secureShare ? ` (${o.syllabusMastery.secureShare})` : ""}`, o.syllabusMastery.meaning],
    ["Remembering after a week", o.recallRetention.rate ?? `${o.recallRetention.revisitsAfterAWeek} revisit(s) so far`, o.recallRetention.meaning],
    ["Accuracy under time pressure", `Timed tests: ${o.accuracyUnderTimePressure.timedTestAccuracy ?? "not enough yet"} (${o.accuracyUnderTimePressure.timedTestAnswers} answers). Practice: ${o.accuracyUnderTimePressure.practiceAccuracy ?? "not enough yet"} (${o.accuracyUnderTimePressure.practiceAnswers} answers).`, o.accuracyUnderTimePressure.meaning],
    ["Consistency across tests", o.consistencyAcrossMocks.meanPercentOfMarks != null ? `Average ${o.consistencyAcrossMocks.meanPercentOfMarks}% of marks, varying by about ${o.consistencyAcrossMocks.spreadPercentPoints} points` : `${o.consistencyAcrossMocks.testsCounted} test(s) so far`, o.consistencyAcrossMocks.meaning],
  ];
  return (
    <section aria-labelledby="out-h"><h2 id="out-h">{tx("plan.yourProgressSignals")}</h2>
      <div className="table-wrap"><table><thead><tr><th scope="col">{tx("plan.signal")}</th><th scope="col">{tx("plan.now")}</th><th scope="col">{tx("plan.whatItMeans")}</th></tr></thead><tbody>{rows.map(([a, b, c]) => <tr key={a}><th scope="row">{a}</th><td>{b}</td><td className="small">{c}</td></tr>)}</tbody></table></div>
      <p className="small muted">{o.caution}</p></section>
  );
}

// ------------------------------------------------------------------ error notebook
/** The mistake journal (the error notebook, merged with the learning engine's journal on 26 Dec 2026): wrong answers arrive by
 *  themselves; the student names the cause, sees her pattern, and redoes open mistakes until they are fixed. */
export function NotebookPage() {
  const [show, setShow] = useState("");
  const [d, e, reload] = useLoad(() => client.getNotebook<any>({ show: show || undefined }), [show]);
  const [err, setErr] = useState<unknown>(); const [drafts, setDrafts] = useState<Record<number, { cause: string; note: string }>>({});
  const save = async (id: number, entry: any) => { setErr(undefined); const dr = drafts[id] ?? { cause: entry.cause ?? "", note: entry.note ?? "" }; try { await post(`/notebook/${id}`, { cause: dr.cause || null, note: dr.note || null }); reload(); } catch (x) { setErr(x); } };
  const review = async (id: number) => { setErr(undefined); try { await post(`/notebook/${id}/review`); reload(); } catch (x) { setErr(x); } };
  const sum = d?.summary ?? { open: 0, loggedWeek: 0, fixedWeek: 0, fixedAll: 0, total: 0 };
  const causes = Object.entries((d?.openByCause ?? {}) as Record<string, number>);
  const maxN = Math.max(1, ...causes.map(([, n]) => n));
  return (
    <div className="page">
      <div className="page-head"><div><h1>{tx("nav.notebook")}</h1><p className="lede">{tx("mistakes.lede")}</p></div>
        {sum.open ? <Link className="btn" to="/practice?mode=mistakes">{tx("mistakes.redo", { n: sum.open })}</Link> : null}</div>
      <ErrorNote error={e ?? err} />
      {!d ? <Loading /> : (
        <>
          <div className="stats grid" style={{ gridTemplateColumns: "repeat(auto-fit, minmax(13rem, 1fr))", marginBottom: "1rem" }}>
            <div className="kpi"><span className="ic amber"><NotebookPen aria-hidden /></span><div><b>{sum.open}</b><span>{tx("mistakes.open")}</span></div></div>
            <div className="kpi"><span className="ic blue"><PenLine aria-hidden /></span><div><b>{sum.loggedWeek}</b><span>{tx("mistakes.loggedWeek")}</span></div></div>
            <div className="kpi"><span className="ic green"><CircleCheck aria-hidden /></span><div><b>{sum.fixedWeek}</b><span>{tx("mistakes.fixedWeek")}</span></div></div>
            <div className="kpi"><span className="ic teal"><Trophy aria-hidden /></span><div><b>{sum.fixedAll}/{sum.total}</b><span>{tx("mistakes.fixedAll")}</span></div></div>
          </div>
          <div className="notice"><p><strong>{tx("plan.yourPattern")}</strong> {d.pattern}</p></div>
          {causes.length ? (
            <>
              <h2>{tx("mistakes.byReason")}</h2>
              <ul className="skill-bars">{causes.map(([k, n]) => (
                <li key={k}><div className="row" style={{ justifyContent: "space-between" }}><span>{CAUSE[k] ?? k}</span><span className="small muted">{n}</span></div>
                  <div className="bar" aria-hidden><span className="bar-fill bad" style={{ width: `${(n / maxN) * 100}%` }} /></div></li>))}</ul>
            </>
          ) : null}
          <div className="field" style={{ maxWidth: "16rem" }}><label htmlFor="nbs">{tx("plan.show")}</label><select id="nbs" value={show} onChange={(x) => setShow(x.target.value)}><option value="">{tx("plan.all")}</option><option value="unfixed">{tx("mistakes.notFixed")}</option><option value="open">{tx("plan.notReviewedYet")}</option></select></div>
          {d.entries.length === 0 ? <p className="empty">{tx("plan.noWrongAnswersRecordedYet")}</p> :
            <ul className="list">{d.entries.map((n: any) => { const dr = drafts[n.id] ?? { cause: n.cause ?? "", note: n.note ?? "" }; return (
              <li key={n.id} style={{ display: "block" }}>
                <div className="title">{n.conceptTitle} <span className="small muted">({n.source === "TEST" ? tx("plan.fromATest") : tx("plan.fromPractice")}{n.outcome === "CONFIDENTLY_WRONG" ? tx("plan.youWereSure") : ""})</span>
                  {" "}{n.fixed ? <span className="tag ok">{tx("mistakes.fixedTag")}</span> : <span className="tag neutral">{tx("mistakes.notFixed")}</span>}</div>
                <p style={{ margin: ".25rem 0", maxWidth: "46rem" }}>{n.stem}</p>
                <div className="row" style={{ alignItems: "flex-end" }}>
                  <div className="field"><label htmlFor={`c-${n.id}`}>{tx("plan.whyDidItGoWrong")}{n.suggestedCause && !n.cause ? ` (suggested: ${CAUSE[n.suggestedCause]})` : ""}</label>
                    <select id={`c-${n.id}`} value={dr.cause} onChange={(x) => setDrafts({ ...drafts, [n.id]: { ...dr, cause: x.target.value } })}><option value="">{tx("plan.notSureYet")}</option>{Object.entries(CAUSE).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></div>
                  <div className="field"><label htmlFor={`n-${n.id}`}>{tx("plan.noteToYourself")}</label><input id={`n-${n.id}`} type="text" value={dr.note} onChange={(x) => setDrafts({ ...drafts, [n.id]: { ...dr, note: x.target.value } })} style={{ maxWidth: "22rem" }} /></div>
                  <button className="btn quiet" onClick={() => save(n.id, n)}>{tx("plan.save")}</button>
                  {!n.fixed ? <Link className="btn quiet" to={`/practice?q=${encodeURIComponent(n.questionId)}`}>{tx("mistakes.tryAgain")}</Link> : null}
                  <Link className="btn quiet" to={`/practice?concept=${encodeURIComponent(n.conceptCode)}`}>{tx("plan.tryFreshQuestions")}</Link>
                  {!n.reviewed ? <button className="btn quiet" onClick={() => review(n.id)}>{tx("plan.markReviewed")}</button> : <span className="tag ok">{tx("plan.reviewed")}</span>}
                </div></li>); })}</ul>}
        </>)}
    </div>
  );
}
