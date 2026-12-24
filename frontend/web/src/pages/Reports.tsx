import { get } from "../api";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { tx } from "../i18n";

const STATUS: Record<string, string> = { OPEN: "Waiting for a reviewer", ACKNOWLEDGED: "A reviewer has seen it", FIXED: "Fixed", DISMISSED: "Closed without a change" };

export function MyReportsPage() {
  const [d, e] = useLoad(() => get<{ reports: any[] }>("/me/feedback"), []);
  if (e) return <ErrorNote error={e} />;
  if (!d) return <Loading />;
  return (
    <div className="page"><h1>{tx("reports.myReports")}</h1>
      <p className="lede">{tx("reports.problemsYouReportedInLessons")}</p>
      {d.reports.length === 0 ? <p className="empty">{tx("reports.youHavenTReportedAnything")}</p> : (
        <ul className="list">{d.reports.map((r) => (
          <li key={r.id} style={{ display: "block" }}>
            <div className="title">{r.itemType === "LESSON" ? tx("reports.lesson") : tx("reports.question")} {r.itemId}: {r.category.replace(/_/g, " ").toLowerCase()}</div>
            <p style={{ margin: ".25rem 0" }}>{r.message}</p>
            <div className="small"><span className={"tag " + (r.status === "FIXED" ? "ok" : "neutral")}>{STATUS[r.status]}</span> {r.resolutionNote ? `Reviewer's note: ${r.resolutionNote}` : ""}</div>
          </li>))}</ul>)}
    </div>
  );
}
