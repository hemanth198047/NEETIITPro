import { useState } from "react";
import { del, get, post } from "../api";
import { ErrorNote, Loading, useLoad } from "./ui";
import { useAct } from "./kit";
import { useI18n, tx } from "../i18n";

/** LRN-01/03: the next days as time blocks around school, coaching and the student's own blocks, with pinning and an .ics export. */
const DAYS = ["", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"];
const dayName = (iso: string) => new Date(iso + "T00:00:00").toLocaleDateString("en-IN", { weekday: "long", day: "numeric", month: "short" });

export function PlanCalendar() {
  const { t } = useI18n();
  const [cal, err, reload] = useLoad(() => get<any>("/plan/calendar?days=7"), []);
  const [act, aerr, busy] = useAct(reload);
  const [pin, setPin] = useState<{ id: number; time: string } | null>(null);
  if (err) return <ErrorNote error={err} />;
  if (!cal) return <Loading what={t("common.loading")} />;
  return (
    <section aria-labelledby="cal-h">
      <h2 id="cal-h">{t("plan.calendar")}</h2>
      <p className="small muted">{cal.note} {cal.forecastNote}</p>
      <p><a className="btn quiet" href="/api/v1/plan/calendar.ics" download="neetiitpro-plan.ics">{t("plan.exportIcs")}</a></p>
      <ErrorNote error={aerr} />
      {cal.days.map((d: any) => (
        <section key={d.date} className="card cal-day" aria-label={dayName(d.date)}>
          <h3>{dayName(d.date)} {d.forecast ? <span className="tag neutral">{t("plan.forecast")}</span> : null}</h3>
          <p className="small muted">{t("plan.studyHours", { from: d.studyFrom, to: d.studyTo })}{d.studyHoursSet ? "" : " " + t("plan.defaultHours")} · {t("plan.freeMinutes", { n: d.freeMinutes })}</p>
          <ol className="cal-list">
            {[...d.busy.map((b: any) => ({ ...b, busy: true })), ...d.slots].sort((a: any, b: any) => a.start.localeCompare(b.start)).map((x: any, i: number) => (
              <li key={i} className={x.busy ? "busy" : "slot"}>
                <span className="time">{x.start}–{x.end}</span>{" "}
                {x.busy ? <span>{x.label} <span className="small muted">({x.kind === "BLOCK" ? t("plan.block") : x.kind.toLowerCase()})</span></span> : <span><b>{x.title}</b> {x.pinned ? <span className="tag ok">{t("plan.pinned")}</span> : null}</span>}
                {!x.busy && x.id && !d.forecast ? <span className="row small" style={{ display: "inline-flex", marginLeft: ".5rem" }}>
                  {pin?.id === x.id ? <>
                    <label>{t("plan.startAt")} <input type="time" value={pin!.time} onChange={(e) => setPin({ id: x.id, time: e.target.value })} /></label>
                    <button className="btn quiet" disabled={busy} onClick={() => act(async () => { await post(`/plan/items/${x.id}/schedule`, { startTime: pin!.time }); setPin(null); })}>{t("common.save")}</button>
                    <button className="btn quiet" onClick={() => setPin(null)}>{t("common.cancel")}</button></>
                    : <button className="btn quiet" onClick={() => setPin({ id: x.id, time: x.start })}>{t("plan.pin")}</button>}
                  {x.pinned ? <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/plan/items/${x.id}/schedule`, { startTime: null }))}>{t("plan.unpin")}</button> : null}
                </span> : null}
              </li>))}
          </ol>
          {d.unscheduled.length ? <p className="small">{t("plan.noRoom")} {d.unscheduled.map((u: any) => u.title).join("; ")}</p> : null}
        </section>))}
    </section>
  );
}

export function TimetableEditor() {
  const { t } = useI18n();
  const [d, err, reload] = useLoad(() => get<any>("/me/timetable"), []);
  const [act, aerr, busy] = useAct(reload);
  const [f, setF] = useState({ dayOfWeek: "1", start: "08:00", end: "14:00", kind: "SCHOOL", label: "" });
  const [b, setB] = useState({ date: "", start: "18:00", end: "20:00", label: "" });
  if (err) return <ErrorNote error={err} />;
  if (!d) return <Loading what={t("common.loading")} />;
  return (
    <section aria-labelledby="tt-h">
      <h2 id="tt-h">{t("plan.timetable")}</h2>
      <p className="small muted">{t("plan.timetableHelp")} {d.note}</p>
      <ErrorNote error={aerr} />
      <div className="card">
        <div className="row">
          <div className="field"><label htmlFor="tt-d">{t("plan.day")}</label><select id="tt-d" value={f.dayOfWeek} onChange={(e) => setF({ ...f, dayOfWeek: e.target.value })}>{DAYS.slice(1).map((n, i) => <option key={n} value={i + 1}>{n}</option>)}</select></div>
          <div className="field"><label htmlFor="tt-s">{t("plan.from")}</label><input id="tt-s" type="time" value={f.start} onChange={(e) => setF({ ...f, start: e.target.value })} /></div>
          <div className="field"><label htmlFor="tt-e">{t("plan.to")}</label><input id="tt-e" type="time" value={f.end} onChange={(e) => setF({ ...f, end: e.target.value })} /></div>
          <div className="field"><label htmlFor="tt-k">{t("plan.kind")}</label><select id="tt-k" value={f.kind} onChange={(e) => setF({ ...f, kind: e.target.value })}><option value="SCHOOL">{tx("cal.school")}</option><option value="COACHING">{tx("cal.coaching")}</option><option value="TRAVEL">{tx("cal.travel")}</option><option value="OTHER">{tx("cal.other")}</option></select></div>
          <div className="field"><label htmlFor="tt-l">{t("plan.label")}</label><input id="tt-l" type="text" maxLength={60} value={f.label} onChange={(e) => setF({ ...f, label: e.target.value })} /></div>
        </div>
        <button className="btn" disabled={busy || !f.label.trim()} onClick={() => act(async () => { await post("/me/timetable", { ...f, dayOfWeek: Number(f.dayOfWeek) }); setF({ ...f, label: "" }); })}>{t("plan.addWeekly")}</button>
      </div>
      {d.timetable.length === 0 ? <p className="empty">{t("plan.noTimetable")}</p> : (
        <div className="table-wrap"><table><thead><tr><th scope="col">{t("plan.day")}</th><th scope="col">{t("plan.time")}</th><th scope="col">{t("plan.label")}</th><th scope="col"><span className="visually-hidden">{t("common.delete")}</span></th></tr></thead>
          <tbody>{d.timetable.map((r: any) => <tr key={r.id}><th scope="row">{DAYS[r.dayOfWeek]}</th><td>{r.start}–{r.end}</td><td>{r.label} <span className="small muted">({r.kind.toLowerCase()})</span></td>
            <td><button className="btn quiet" disabled={busy} onClick={() => act(() => del(`/me/timetable/${r.id}`))}>{t("common.delete")}</button></td></tr>)}</tbody></table></div>)}
      <h3>{t("plan.oneOff")}</h3>
      <div className="card"><div className="row">
        <div className="field"><label htmlFor="bk-d">{t("plan.date")}</label><input id="bk-d" type="date" value={b.date} onChange={(e) => setB({ ...b, date: e.target.value })} /></div>
        <div className="field"><label htmlFor="bk-s">{t("plan.from")}</label><input id="bk-s" type="time" value={b.start} onChange={(e) => setB({ ...b, start: e.target.value })} /></div>
        <div className="field"><label htmlFor="bk-e">{t("plan.to")}</label><input id="bk-e" type="time" value={b.end} onChange={(e) => setB({ ...b, end: e.target.value })} /></div>
        <div className="field"><label htmlFor="bk-l">{t("plan.label")}</label><input id="bk-l" type="text" maxLength={60} value={b.label} onChange={(e) => setB({ ...b, label: e.target.value })} /></div>
      </div><button className="btn" disabled={busy || !b.date || !b.label.trim()} onClick={() => act(async () => { await post("/me/calendar-blocks", b); setB({ ...b, label: "" }); })}>{t("plan.addBlock")}</button></div>
      {d.blocks.length ? <ul className="list">{d.blocks.map((x: any) => <li key={x.id}><span>{dayName(x.date)} {x.start}–{x.end}: {x.label}</span><button className="btn quiet" disabled={busy} onClick={() => act(() => del(`/me/calendar-blocks/${x.id}`))}>{t("common.delete")}</button></li>)}</ul> : null}
    </section>
  );
}
