import { useState } from "react";
import { client, get, SUBJECT_NAME } from "../api";
import { ErrorNote, Loading, useLoad } from "./ui";
import { SelectField, TextField, useAct } from "./kit";
import { tx } from "../i18n";

const VERDICT: Record<string, string> = { TOO_FEW: "Too few answers to judge", OK: "About right", OVERCONFIDENT: "Often wrong when certain: slow down and check", UNDERCONFIDENT: "Usually right when guessing: trust yourself more" };
const LEVEL: Record<string, string> = { LOW: "Guessing", MEDIUM: "Fairly sure", HIGH: "Certain" };
export const CAUSE: Record<string, string> = { CONCEPT_GAP: "Didn't know the idea", CALCULATION: "Calculation slip", MISREAD: "Misread the question", TIME_PRESSURE: "Ran out of time",
  GUESSED: "Guessed", CARELESS: "Careless (rushed)", OTHER: "Something else" };
const OUT: Record<string, string> = { WRONG: "Wrong", PARTIAL: "Partly correct", UNANSWERED: "Not answered", CORRECT: "Correct" };
const mins = (s: number | null) => (s === null ? "—" : s < 60 ? `${s} s` : `${Math.floor(s / 60)} min ${s % 60} s`);

export function CalibrationTable({ levels, caption }: { levels: any[]; caption: string }) {
  return (
    <div className="table-wrap"><table><caption>{caption}</caption>
      <thead><tr><th scope="col">{tx("score.whenYouSaid")}</th><th scope="col" className="num">{tx("score.answered")}</th><th scope="col" className="num">{tx("score.right")}</th><th scope="col">{tx("score.whatItSuggests")}</th></tr></thead>
      <tbody>{levels.map((l) => <tr key={l.level}><th scope="row">{LEVEL[l.level]}</th><td className="num">{l.answered}</td><td className="num">{l.accuracy === null ? "—" : `${Math.round(l.accuracy * 100)}%`}</td><td>{VERDICT[l.verdict] ?? l.verdict}</td></tr>)}</tbody></table></div>
  );
}

/** ASM-05 deeper scorecard: estimated time per question, confidence calibration, and the student's own error causes. */
export function Scorecard({ attemptId, readOnly = false }: { attemptId: string; readOnly?: boolean }) {
  const [d, err, reload] = useLoad(() => get<any>(`/attempts/${attemptId}/scorecard`), [attemptId]);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("score.buildingYourScorecard")} />;
  if (!d.available) return null;
  const t = d.timing;
  return (
    <section aria-labelledby="sc-h"><h2 id="sc-h">{tx("score.scorecard")}</h2>
      <h3>{tx("score.time")}</h3>
      <p className="small muted">{t.note} {t.untrackedQuestions ? `${t.untrackedQuestions} question(s) have no time because no answer was saved.` : ""}</p>
      <div className="table-wrap"><table><caption>{tx("score.timeBySubject")}</caption>
        <thead><tr><th scope="col">{tx("score.subject")}</th><th scope="col" className="num">{tx("score.total")}</th><th scope="col" className="num">{tx("score.onCorrectAnswers")}</th><th scope="col" className="num">{tx("score.onLostQuestions")}</th></tr></thead>
        <tbody>{Object.entries(t.bySubject).map(([s, v]: [string, any]) => <tr key={s}><th scope="row">{SUBJECT_NAME[s] ?? s}</th><td className="num">{mins(v.seconds)}</td><td className="num">{mins(v.secondsOnCorrect)}</td><td className="num">{mins(v.secondsOnLost)}</td></tr>)}</tbody></table></div>
      {d.perQuestionReleased && t.items.length ? (
        <details><summary>{tx("score.timeOnEachQuestion")}</summary>
          <div className="table-wrap"><table><caption className="visually-hidden">{tx("score.timeOnEachQuestion")}</caption>
            <thead><tr><th scope="col">{tx("score.question")}</th><th scope="col">{tx("score.result")}</th><th scope="col" className="num">{tx("score.yourTime")}</th><th scope="col" className="num">{tx("score.typicalTime")}</th><th scope="col">{tx("score.note")}</th></tr></thead>
            <tbody>{t.items.map((i: any) => <tr key={i.questionId}><th scope="row">{i.position}</th><td>{OUT[i.outcome] ?? "—"}</td><td className="num">{mins(i.seconds)}</td><td className="num">{mins(i.expectedSeconds)}</td>
              <td>{i.slow ? tx("score.muchSlowerThanTypical") : i.rushed ? tx("score.muchFasterThanTypicalAnd") : ""}</td></tr>)}</tbody></table></div></details>) : null}
      <h3>{tx("score.howSureYouWere")}</h3>
      <p className="small muted">{d.calibration.note}</p>
      <CalibrationTable levels={d.calibration.levels} caption="Confidence and accuracy in this test" />
      <h3>{tx("score.whyMarksWereLost")}</h3>
      {d.errorCauses.withheld ? <p className="small muted">{tx("score.availableWhenQuestionByQuestion")}</p> : d.errorCauses.items.length === 0 ? <p className="notice ok">{tx("score.nothingLostWellDone")}</p> : <>
        <p className="small muted">{d.errorCauses.note}</p>
        {Object.keys(d.errorCauses.summary).length ? <p>{tx("score.soFar")}{" "}{Object.entries(d.errorCauses.summary).map(([k, v]) => `${CAUSE[k] ?? k} ${v}`).join(" · ")}</p> : null}
        <ul className="list">{d.errorCauses.items.map((i: any) => <CauseRow key={i.questionId} attemptId={attemptId} item={i} readOnly={readOnly} onDone={reload} />)}</ul></>}
    </section>
  );
}

function CauseRow({ attemptId, item, readOnly, onDone }: { attemptId: string; item: any; readOnly: boolean; onDone(): void }) {
  const [cause, setCause] = useState<string>(item.cause ?? item.suggestedCause ?? "CONCEPT_GAP"); const [note, setNote] = useState(item.note ?? ""); const [act, err, busy] = useAct(onDone);
  const ids = { id: attemptId, questionId: item.questionId }; // the client URL-encodes both
  return (
    <li style={{ display: "block" }}>
      <p className="title" style={{ margin: 0 }}>{tx("score.question")}{" "}{item.position}: {OUT[item.outcome]} <span className="small muted">({SUBJECT_NAME[item.subject] ?? item.subject})</span></p>
      {item.cause ? <p className="small">{tx("score.yourReason")}{" "}<strong>{CAUSE[item.cause]}</strong>{item.note ? ` — ${item.note}` : ""}</p> : item.suggestedCause ? <p className="small muted">{tx("score.suggestionFromYourTimingAnd")}{" "}{CAUSE[item.suggestedCause]}{tx("score.youDecide")}</p> : null}
      {readOnly ? null : <div className="row">
        <SelectField label={tx("score.reason")} value={cause} onChange={setCause} options={Object.entries(CAUSE) as [string, string][]} />
        <TextField label={tx("score.noteOptional")} value={note} onChange={setNote} maxLength={500} width="18rem" />
        <button className="btn quiet" disabled={busy} onClick={() => act(() => client.putAttemptsIdErrorCausesQuestionid(ids, { cause, note: note.trim() || null }))}>{tx("score.save")}</button>
        {item.cause ? <button className="btn quiet" disabled={busy} onClick={() => act(() => client.deleteAttemptsIdErrorCausesQuestionid(ids))}>{tx("score.clear")}</button> : null}
      </div>}
      <ErrorNote error={err} />
    </li>
  );
}
