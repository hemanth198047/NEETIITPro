import { get } from "../api";
import { ErrorNote, Loading, useLoad } from "../components/ui";

const STATUS: Record<string, string> = { OPEN: "Waiting for a reviewer", ACKNOWLEDGED: "A reviewer has seen it", FIXED: "Fixed", DISMISSED: "Closed without a change" };

export function MyReportsPage() {
  const [d, e] = useLoad(() => get<{ reports: any[] }>("/me/feedback"), []);
  if (e) return <ErrorNote error={e} />;
  if (!d) return <Loading />;
  return (
    <div className="page"><h1>My reports</h1>
      <p className="lede">Problems you reported in lessons and questions, and what happened to them.</p>
      {d.reports.length === 0 ? <p className="empty">You haven't reported anything. Use “Report a problem” under a lesson or after a practice question.</p> : (
        <ul className="list">{d.reports.map((r) => (
          <li key={r.id} style={{ display: "block" }}>
            <div className="title">{r.itemType === "LESSON" ? "Lesson" : "Question"} {r.itemId}: {r.category.replace(/_/g, " ").toLowerCase()}</div>
            <p style={{ margin: ".25rem 0" }}>{r.message}</p>
            <div className="small"><span className={"tag " + (r.status === "FIXED" ? "ok" : "neutral")}>{STATUS[r.status]}</span> {r.resolutionNote ? `Reviewer's note: ${r.resolutionNote}` : ""}</div>
          </li>))}</ul>)}
    </div>
  );
}
