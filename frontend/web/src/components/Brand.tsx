import { Atom, Dna, FlaskConical, Leaf, Sigma } from "lucide-react";
import type { ReactNode } from "react";

/**
 * The NeetIITPro mark (brand sheet, December 2026): a blue N standing on an open book, with a teal orbit rising into an arrow.
 * Drawn here as SVG so it stays sharp at any size; colours follow the theme (the book uses the ink colour, so it shows in dark mode).
 */
export function Mark({ title }: { title?: string }) {
  return (
    <svg viewBox="0 0 64 64" role={title ? "img" : undefined} aria-hidden={title ? undefined : true} aria-label={title}>
      <path d="M6 36c1 17 38 24 48-17" fill="none" stroke="var(--teal-fill)" strokeWidth="4.5" strokeLinecap="round" />
      <path d="M48.5 20.5l6.5-14.5 6 15z" fill="var(--teal-fill)" />
      <path d="M14 43V11h8.5L38 32.5V11h9v32h-8.2L23 21.5V43z" fill="var(--primary)" />
      <path d="M8 45.5c8-3.6 15.5-3 23 2.2 7.5-5.2 15-5.8 23-2.2v6.3c-8-3.6-15.5-3-23 2.2-7.5-5.2-15-5.8-23-2.2z" fill="var(--ink)" />
      <path d="M31 47.7v6.3" stroke="var(--surface)" strokeWidth="1.4" />
    </svg>
  );
}

/** Mark and word mark. The name is written as text so screen readers and search read it. */
export function Logo({ sub }: { sub?: string }) {
  return (
    <span className="logo">
      <Mark />
      <span><b>Neet<em>IIT</em>Pro</b>{sub ? <span className="small muted" style={{ display: "block", marginTop: ".2rem" }}>{sub}</span> : null}</span>
    </span>
  );
}

const SUBJECT_ICON: Record<string, ReactNode> = {
  PHYSICS: <Atom aria-hidden />, CHEMISTRY: <FlaskConical aria-hidden />, MATHEMATICS: <Sigma aria-hidden />,
  BOTANY: <Leaf aria-hidden />, ZOOLOGY: <Dna aria-hidden />, BIOLOGY: <Leaf aria-hidden />,
};
export const subjectIcon = (s: string) => SUBJECT_ICON[s?.toUpperCase()] ?? <Atom aria-hidden />;

/** Subject identity badge (brand sheet): coloured pill with the subject's icon. */
export function SubjectBadge({ subject, label }: { subject: string; label: string }) {
  const s = (subject ?? "").toUpperCase();
  return <span className="subject" data-s={s}><span className="ic">{subjectIcon(s)}</span>{label}</span>;
}

/** Progress ring: a percentage drawn with a conic gradient; the number is real text. */
export function Ring({ value, label, small, color }: { value: number; label?: string; small?: boolean; color?: string }) {
  const v = Math.max(0, Math.min(100, Math.round(value)));
  return (
    <div className={small ? "ring sm" : "ring"} style={{ ["--p" as string]: v, ...(color ? { ["--c" as string]: color } : {}) }} role="img" aria-label={`${v}%${label ? " " + label : ""}`}>
      <div><div><b>{v}%</b>{label && !small ? <span>{label}</span> : null}</div></div>
    </div>
  );
}
