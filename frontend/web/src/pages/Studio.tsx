import { useState } from "react";
import { useAuth } from "../auth";
import { DashboardPanel, FeedbackPanel, GlossaryPanel, ImportPanel, RightsPanel } from "../components/studioTools";
import { StudioItems } from "./Other";

const TABS: { id: string; label: string; roles?: string[] }[] = [
  { id: "items", label: "Items" }, { id: "dashboard", label: "Dashboard" }, { id: "import", label: "Import questions", roles: ["CONTENT_AUTHOR"] },
  { id: "rights", label: "Rights" }, { id: "feedback", label: "Learner reports" }, { id: "glossary", label: "Glossary" },
];

export function StudioPage() {
  const { has } = useAuth();
  const [tab, setTab] = useState("items");
  const tabs = TABS.filter((t) => !t.roles || t.roles.some(has));
  return (
    <div className="page">
      <h1>Content studio</h1>
      <p className="lede">Every item moves from author to subject reviewer to approver. Nobody can review or publish their own work, and earlier versions are never overwritten.</p>
      <div className="modes" role="group" aria-label="Studio sections" style={{ flexWrap: "wrap" }}>
        {tabs.map((t) => <button key={t.id} type="button" aria-pressed={tab === t.id} onClick={() => setTab(t.id)}>{t.label}</button>)}
      </div>
      {tab === "items" ? <StudioItems /> : null}
      {tab === "dashboard" ? <DashboardPanel /> : null}
      {tab === "import" ? <ImportPanel /> : null}
      {tab === "rights" ? <RightsPanel /> : null}
      {tab === "feedback" ? <FeedbackPanel /> : null}
      {tab === "glossary" ? <GlossaryPanel /> : null}
    </div>
  );
}
