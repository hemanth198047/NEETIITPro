import { useMemo, useState } from "react";
import { get, SUBJECT_NAME } from "../api";
import { Ring, SubjectBadge, subjectIcon } from "../components/Brand";
import { DemoTag, ErrorNote, Loading, useLoad } from "../components/ui";
import { Link } from "../router";
import { useI18n } from "../i18n";

/** Update 11: the complete syllabus of each exam as a study map. Units hold chapters (Biology, JEE Advanced) or topics directly;
 *  each chapter links to its notes and shows the student's progress. Built from /exam-profiles/{id}/syllabus and /lessons. */
interface Node { id: string; parentId: string | null; level: string; subject: string; title: string; verification: string; conceptCodes: string | null }
interface LessonRow { id: string; title: string; subject: string; conceptCode: string; academicStatus: string; provenance?: string; progress: string | null }
interface Profile { id: string; label: string; examCode: string; syllabusNodes: number }
interface Chapter { node: Node; topics: Node[]; lessons: LessonRow[] }
interface Unit { node: Node; chapters: Chapter[] }

const EXAM: Record<string, string> = { NEET_UG: "NEET-UG", JEE_MAIN_P1: "JEE Main", JEE_ADVANCED: "JEE Advanced" };
const ORDER = ["NEET_UG", "JEE_MAIN_P1", "JEE_ADVANCED"];
const DONE = new Set(["READ", "RECALL_CHECKED", "COMPLETED"]);
const KEY = "neetiitpro.syllabus.exam";

function remembered(): string | null { try { return localStorage.getItem(KEY); } catch { return null; } }
function remember(v: string) { try { localStorage.setItem(KEY, v); } catch { /* storage unavailable: choice lasts for this visit */ } }

export function SyllabusPage() {
  const { t } = useI18n();
  const [profiles, e1] = useLoad(() => get<{ profiles: Profile[] }>("/exam-profiles"), []);
  const [lessons, e2] = useLoad(() => get<{ lessons: LessonRow[] }>("/lessons"), []);
  const [pick, setPick] = useState<string | null>(remembered());
  const list = useMemo(() => (profiles?.profiles ?? []).filter((p) => p.syllabusNodes > 0)
    .sort((a, b) => (ORDER.indexOf(a.examCode) + 1 || 9) - (ORDER.indexOf(b.examCode) + 1 || 9) || a.id.localeCompare(b.id)), [profiles]);
  const name = (p: Profile) => (EXAM[p.examCode] ?? p.examCode) + (list.filter((x) => x.examCode === p.examCode).length > 1 ? ` (${p.id.split("-").pop()})` : "");
  const pid = list.find((p) => p.id === pick)?.id ?? list[0]?.id;
  const current = list.find((p) => p.id === pid);
  const [syl, e3] = useLoad(() => (pid ? get<{ nodes: Node[] }>(`/exam-profiles/${pid}/syllabus`) : Promise.resolve(null)), [pid]);
  const [subj, setSubj] = useState<string | null>(null);
  const [q, setQ] = useState("");

  const tree = useMemo(() => {
    if (!syl || !lessons) return null;
    const byConcept = new Map<string, LessonRow[]>();
    lessons.lessons.forEach((l) => byConcept.set(l.conceptCode, [...(byConcept.get(l.conceptCode) ?? []), l]));
    const kids = new Map<string, Node[]>();
    syl.nodes.forEach((n) => { if (n.parentId) kids.set(n.parentId, [...(kids.get(n.parentId) ?? []), n]); });
    const lessonsFor = (n: Node) => (n.conceptCodes ?? "").split(",").filter(Boolean).flatMap((c) => byConcept.get(c) ?? [])
      .sort((a, b) => (a.provenance === "AI_DRAFT" ? -1 : 0) - (b.provenance === "AI_DRAFT" ? -1 : 0));
    const subjects = new Map<string, Unit[]>();
    syl.nodes.filter((n) => n.level === "SUBJECT").forEach((s) => {
      const units = (kids.get(s.id) ?? []).filter((u) => u.level === "UNIT").map((u) => {
        const under = kids.get(u.id) ?? [];
        const chapters = under.some((x) => x.level === "CHAPTER")
          ? under.filter((x) => x.level === "CHAPTER").map((c) => ({ node: c, topics: kids.get(c.id) ?? [], lessons: lessonsFor(c) }))
          : [{ node: u, topics: under, lessons: lessonsFor(u) }];
        return { node: u, chapters };
      });
      subjects.set(s.subject, units);
    });
    return subjects;
  }, [syl, lessons]);

  const error = e1 ?? e2 ?? e3;
  if (error) return <ErrorNote error={error} />;
  if (!profiles || !lessons || !tree) return <Loading what={t("common.loading")} />;
  const subjects = [...tree.keys()];
  const active = subj && tree.has(subj) ? subj : subjects[0];
  const units = tree.get(active) ?? [];
  const needle = q.trim().toLowerCase();
  const matches = (u: Unit) => !needle || u.node.title.toLowerCase().includes(needle)
    || u.chapters.some((c) => c.node.title.toLowerCase().includes(needle) || c.topics.some((x) => x.title.toLowerCase().includes(needle)));
  const shown = units.filter(matches);
  const allChapters = units.flatMap((u) => u.chapters);
  const withNotes = allChapters.filter((c) => c.lessons.length);
  const done = withNotes.filter((c) => c.lessons.some((l) => l.progress && DONE.has(l.progress))).length;
  const topicCount = allChapters.reduce((n, c) => n + c.topics.length, 0);
  const pct = withNotes.length ? Math.round((done / withNotes.length) * 100) : 0;

  return (
    <div className="page">
      <div className="page-head"><div><h1>{t("syl.title")}</h1><p className="lede">{t("syl.lede")}</p></div></div>
      <div className="filter-bar">
        <div className="chips" role="group" aria-label={t("syl.exam")}>
          {list.map((p) => (
            <button key={p.id} type="button" className="chip" aria-pressed={p.id === pid} onClick={() => { setPick(p.id); remember(p.id); setSubj(null); }}>{name(p)}</button>
          ))}
        </div>
        <div className="field" style={{ margin: 0 }}><label htmlFor="syl-q" className="visually-hidden">{t("syl.find")}</label>
          <input id="syl-q" type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder={t("syl.find")} /></div>
      </div>
      <div className="chips" role="group" aria-label={t("lessons.filterSubject")} style={{ marginBottom: "1rem" }}>
        {subjects.map((s) => <button key={s} type="button" className="chip" aria-pressed={s === active} onClick={() => setSubj(s)}>{subjectIcon(s)}{SUBJECT_NAME[s] ?? s}</button>)}
      </div>

      <div className="syl-summary panel">
        <Ring value={pct} label={t("syl.notesRead", { n: done, total: withNotes.length })} />
        <div>
          <h2 className="row" style={{ gap: ".5rem", margin: 0 }}><SubjectBadge subject={active} label={SUBJECT_NAME[active] ?? active} /> {current ? name(current) : ""}</h2>
          <p className="small muted" style={{ margin: ".35rem 0 0" }}>{t("syl.counts", { units: units.length, chapters: allChapters.length, topics: topicCount })}</p>
        </div>
      </div>
      <div className="notice"><p>{t("syl.provenance")} <Link to="/curriculum">{t("syl.sources")}</Link></p></div>

      {shown.length === 0 ? <p className="empty">{t("syl.noMatch")}</p> : null}
      <ol className="unit-list">
        {shown.map((u) => {
          const unitDone = u.chapters.filter((c) => c.lessons.some((l) => l.progress && DONE.has(l.progress))).length;
          const single = u.chapters.length === 1 && u.chapters[0].node.id === u.node.id;
          return (
            <li key={u.node.id}>
              <details className="unit-card" open={!!needle}>
                <summary>
                  <span className="unit-title">{u.node.title}</span>
                  <span className="row" style={{ gap: ".4rem" }}>
                    {!single ? <span className="tag neutral">{t("syl.chapters", { n: u.chapters.length })}</span> : null}
                    <span className="tag neutral">{t("syl.topics", { n: u.chapters.reduce((n, c) => n + c.topics.length, 0) })}</span>
                    <span className={"tag " + (unitDone === u.chapters.length ? "ok" : unitDone ? "info" : "neutral")}>{t("syl.read", { n: unitDone, total: u.chapters.length })}</span>
                  </span>
                </summary>
                {u.chapters.map((c) => <ChapterBlock key={c.node.id} c={c} single={single} needle={needle} />)}
              </details>
            </li>
          );
        })}
      </ol>
    </div>
  );
}

function ChapterBlock({ c, single, needle }: { c: Chapter; single: boolean; needle: string }) {
  const { t } = useI18n();
  const learn = c.lessons.find((l) => l.id.startsWith("learn-"));
  const notes = c.lessons.find((l) => l.id.startsWith("notes-"));
  const more = c.lessons.filter((l) => l !== learn && l !== notes);
  const done = (l?: LessonRow) => !!l?.progress && DONE.has(l.progress);
  return (
    <div className="chapter">
      <div className="chapter-head">
        {!single ? <h3>{c.node.title}</h3> : null}
        <span className="row" style={{ gap: ".4rem" }}>
          {learn ? <Link className="btn sm" to={`/lessons/${learn.id}`}>{done(learn) ? t("syl.reviseLearn") : t("syl.learn")}</Link> : null}
          {notes ? <Link className={"btn sm" + (learn ? " quiet" : "")} to={`/lessons/${notes.id}`}>{done(notes) ? t("syl.reviseNotes") : t("syl.readNotes")}</Link> : null}
          {learn ? <Link className="btn quiet sm" to={`/diagnose/${encodeURIComponent(learn.conceptCode)}`}>{t("syl.findGaps")}</Link> : null}
          {learn || notes ? <DemoTag status={(learn ?? notes)!.academicStatus} provenance={(learn ?? notes)!.provenance} /> : <span className="small muted">{t("syl.noNotes")}</span>}
        </span>
      </div>
      <ul className="topic-list">
        {c.topics.map((x) => <li key={x.id} className={needle && x.title.toLowerCase().includes(needle) ? "hit" : undefined}>{x.title}</li>)}
      </ul>
      {more.length ? <p className="small">{t("syl.alsoLessons")} {more.map((l, i) => <span key={l.id}>{i ? ", " : ""}<Link to={`/lessons/${l.id}`}>{l.title}</Link></span>)}</p> : null}
    </div>
  );
}
