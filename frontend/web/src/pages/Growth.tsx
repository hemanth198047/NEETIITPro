import { get } from "../api";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { Link } from "../router";
import { useI18n } from "../i18n";

/** Growth (27 Dec 2026): how far she has come, from her own answers only. Students see it at /growth; parents see it inside the
 *  child summary when progress is shared. Nothing here is estimated: an empty week shows zero. */
export interface GrowthCounts { strong: number; shaky: number; weak: number; tooFew: number; misconceptions: number; answered: number }
export interface Growth {
  then: GrowthCounts; now: GrowthCounts; comparedWith: string; message: string; fixedThisWeek: number;
  skillsGained: { code: string; title: string; chapter: string }[]; misconceptionsCleared: { code: string; title: string }[];
  chapters: { concept: string; title: string; skills: number; strongNow: number; strongThen: number }[];
  weeks: { weekStart: string; answered: number; correct: number; accuracy?: number; mistakesFixed: number; minutes?: number }[];
  notShared?: boolean; note?: string;
}

const weekLabel = (iso: string) => new Date(iso + "T00:00:00+05:30").toLocaleDateString("en-IN", { day: "numeric", month: "short", timeZone: "Asia/Kolkata" });

export function GrowthView({ g, student = true }: { g: Growth; student?: boolean }) {
  const { t } = useI18n();
  if (g.notShared) return <div className="notice"><p>{g.note}</p></div>;
  const most = Math.max(1, ...g.weeks.map((w) => w.answered));
  return (
    <div className="growth">
      <div className="notice ok"><p style={{ margin: 0 }}><strong>{g.message}</strong></p></div>
      <div className="stats">
        <div className="stat"><b>{g.then.strong} → {g.now.strong}</b><span>{t("growth.strongSkills")}</span></div>
        <div className="stat"><b>{g.then.misconceptions} → {g.now.misconceptions}</b><span>{t("growth.misconceptionsShown")}</span></div>
        <div className="stat"><b>{g.fixedThisWeek}</b><span>{t("growth.fixedThisWeek")}</span></div>
      </div>
      <p className="small muted">{t("growth.comparedWith", { date: new Date(g.comparedWith).toLocaleDateString("en-IN", { day: "numeric", month: "long", timeZone: "Asia/Kolkata" }) })}</p>

      <h2>{t("growth.weeks")}</h2>
      <ol className="week-bars" aria-label={t("growth.weeks")}>
        {g.weeks.map((w) => (
          <li key={w.weekStart}>
            <span className="small">{weekLabel(w.weekStart)}</span>
            <span className="progress-track" aria-hidden><span style={{ width: `${Math.round((w.answered / most) * 100)}%` }} /></span>
            <span className="small">
              {t("growth.weekLine", { n: w.answered, fixed: w.mistakesFixed })}
              {w.accuracy !== undefined ? " · " + t("growth.accuracy", { p: w.accuracy }) : ""}
              {w.minutes !== undefined ? " · " + t("growth.minutes", { m: w.minutes }) : ""}
            </span>
          </li>
        ))}
      </ol>

      {g.skillsGained.length ? (
        <>
          <h2>{t("growth.becameStrong")}</h2>
          <ul className="list">{g.skillsGained.map((s) => <li key={s.code}><div><div className="title">{s.title}</div><div className="small muted">{s.chapter}</div></div><span className="tag ok">{t("gaps.statusStrong")}</span></li>)}</ul>
        </>
      ) : null}
      {g.misconceptionsCleared.length ? (
        <>
          <h2>{t("growth.cleared")}</h2>
          <ul className="list">{g.misconceptionsCleared.map((m) => <li key={m.code}><div className="title">{m.title}</div><span className="tag ok">{t("growth.fixed")}</span></li>)}</ul>
        </>
      ) : null}
      {g.chapters.length ? (
        <>
          <h2>{t("growth.byChapter")}</h2>
          <table className="table">
            <thead><tr><th scope="col">{t("growth.chapter")}</th><th scope="col">{t("growth.strongThen")}</th><th scope="col">{t("growth.strongNow")}</th></tr></thead>
            <tbody>{g.chapters.map((c) => <tr key={c.concept}><td>{c.title}</td><td>{c.strongThen} / {c.skills}</td><td><strong>{c.strongNow} / {c.skills}</strong></td></tr>)}</tbody>
          </table>
        </>
      ) : null}
      {student ? <div className="row" style={{ marginTop: "1rem" }}><Link className="btn" to="/gaps">{t("growth.nextGaps")}</Link><Link className="btn quiet" to="/notebook">{t("growth.nextJournal")}</Link></div> : null}
    </div>
  );
}

export function GrowthPage() {
  const { t } = useI18n();
  const [g, err] = useLoad(() => get<Growth>("/me/growth"), []);
  return (
    <div className="page">
      <h1>{t("growth.title")}</h1>
      <p className="lede">{t("growth.lede")}</p>
      <ErrorNote error={err} />
      {g ? <GrowthView g={g} /> : err ? null : <Loading what={t("common.loading")} />}
    </div>
  );
}

export function ChildGrowth({ id }: { id: string }) {
  const { t } = useI18n();
  const [g, err] = useLoad(() => get<Growth>(`/parent/children/${id}/growth`), [id]);
  return (
    <section aria-labelledby="growth-h">
      <h3 id="growth-h">{t("growth.parentTitle")}</h3>
      <ErrorNote error={err} />
      {g ? <GrowthView g={g} student={false} /> : err ? null : <Loading what={t("common.loading")} />}
    </section>
  );
}
