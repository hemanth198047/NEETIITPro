import { useEffect, useId, useRef, useState } from "react";

/** Lesson media blocks. Every one has a text form (alt text, transcript, text alternative) so nothing depends on seeing or hearing. */
export function ImageBlock({ b }: { b: any }) {
  if (b.missing || !b.src) return <p className="notice warn">An image in this lesson is unavailable.</p>;
  return <figure className="media"><img src={b.src} alt={b.alt ?? ""} loading="lazy" />{b.caption ? <figcaption className="small">{b.caption}</figcaption> : null}</figure>;
}

export function VideoBlock({ b }: { b: any }) {
  return (
    <figure className="media">
      <figcaption><strong>{b.title}</strong></figcaption>
      <video controls preload="metadata" src={b.url}>
        {b.captionsUrl ? <track kind="captions" src={b.captionsUrl} srcLang="en" label="English" default /> : null}
        Your browser can't play this video. The transcript below has everything it says.
      </video>
      <details><summary>Transcript</summary><p style={{ whiteSpace: "pre-wrap" }}>{b.transcript}</p></details>
    </figure>
  );
}

export function AudioBlock({ b }: { b: any }) {
  if (b.missing || !b.src) return <p className="notice warn">An audio clip in this lesson is unavailable.</p>;
  return (
    <figure className="media">
      {b.title ? <figcaption><strong>{b.title}</strong></figcaption> : null}
      <audio controls preload="none" src={b.src} />
      <details><summary>Transcript</summary><p style={{ whiteSpace: "pre-wrap" }}>{b.transcript}</p></details>
    </figure>
  );
}

/** Projectile on level ground (no air resistance). Numbers are shown as text; the drawing only illustrates them. */
export function ProjectileSim({ b }: { b: any }) {
  const p = b.params ?? {};
  const [u, setU] = useState<number>(p.speed ?? 20), [ang, setAng] = useState<number>(p.angleDeg ?? 45), [g, setG] = useState<number>(p.g ?? 9.8);
  const canvas = useRef<HTMLCanvasElement>(null); const ids = [useId(), useId(), useId()];
  const th = (ang * Math.PI) / 180, T = (2 * u * Math.sin(th)) / g, R = (u * u * Math.sin(2 * th)) / g, H = (u * Math.sin(th)) ** 2 / (2 * g);
  useEffect(() => {
    const cv = canvas.current; const ctx = cv?.getContext("2d"); if (!cv || !ctx) return;
    const W = cv.width, Hh = cv.height, pad = 24, maxR = (u * u) / g, maxH = (u * u) / (2 * g); // fixed scale for this speed and g, so angles compare fairly
    const sx = (W - 2 * pad) / Math.max(maxR, 1e-6), sy = (Hh - 2 * pad) / Math.max(maxH, 1e-6), s = Math.min(sx, sy);
    const style = getComputedStyle(cv); const ink = style.getPropertyValue("--ink").trim() || "#1a2530", teal = style.getPropertyValue("--teal").trim() || "#0e5c61";
    ctx.clearRect(0, 0, W, Hh); ctx.strokeStyle = ink; ctx.lineWidth = 1; ctx.beginPath(); ctx.moveTo(pad, Hh - pad); ctx.lineTo(W - pad, Hh - pad); ctx.stroke();
    ctx.strokeStyle = teal; ctx.lineWidth = 2.5; ctx.beginPath();
    for (let i = 0; i <= 80; i++) { const t = (T * i) / 80, x = u * Math.cos(th) * t, y = u * Math.sin(th) * t - 0.5 * g * t * t; const X = pad + x * s, Y = Hh - pad - Math.max(0, y) * s; i ? ctx.lineTo(X, Y) : ctx.moveTo(X, Y); }
    ctx.stroke();
  }, [u, th, g, T]);
  const slider = (i: number, label: string, v: number, set: (n: number) => void, min: number, max: number, step: number, unit: string) => (
    <div className="field"><label htmlFor={ids[i]}>{label}: {v} {unit}</label><input id={ids[i]} type="range" min={min} max={max} step={step} value={v} onChange={(e) => set(Number(e.target.value))} /></div>);
  return (
    <figure className="sim">
      <figcaption><strong>{b.title ?? "Projectile simulation"}</strong><br /><span className="small">{b.textAlternative}</span></figcaption>
      <canvas ref={canvas} width={640} height={300} role="img" aria-label={`Path of a projectile launched at ${u} m/s and ${ang} degrees: range ${R.toFixed(1)} m, highest point ${H.toFixed(1)} m.`} />
      <div className="row">
        {slider(0, "Launch speed", u, setU, 1, 60, 1, "m/s")}
        {slider(1, "Angle", ang, setAng, 5, 85, 1, "degrees")}
        {slider(2, "Gravity", g, setG, 1.6, 25, 0.1, "m/s²")}
      </div>
      <p aria-live="polite">Time of flight <strong>{T.toFixed(2)} s</strong>, range <strong>{R.toFixed(1)} m</strong>, highest point <strong>{H.toFixed(1)} m</strong>.</p>
      <p className="small muted">Level ground, no air resistance. Notice the range is greatest near 45 degrees and the same for angles that add up to 90.</p>
    </figure>
  );
}
