import { useEffect, useState } from "react";

// Minimal history router: avoids a routing dependency for a handful of screens.
export function navigate(to: string) {
  if (to === location.pathname + location.search) return;
  history.pushState(null, "", to);
  window.dispatchEvent(new Event("neetiitpro:navigate"));
  window.scrollTo(0, 0);
}

export function usePath(): string {
  const [path, setPath] = useState(location.pathname + location.search);
  useEffect(() => {
    const on = () => setPath(location.pathname + location.search);
    window.addEventListener("popstate", on);
    window.addEventListener("neetiitpro:navigate", on);
    return () => { window.removeEventListener("popstate", on); window.removeEventListener("neetiitpro:navigate", on); };
  }, []);
  return path;
}

export function Link(props: { to: string; className?: string; children: React.ReactNode; "aria-current"?: "page" | undefined }) {
  return (
    <a href={props.to} className={props.className} aria-current={props["aria-current"]}
       onClick={(e) => { if (e.metaKey || e.ctrlKey || e.shiftKey || e.button !== 0) return; e.preventDefault(); navigate(props.to); }}>
      {props.children}
    </a>
  );
}

/** Matches "/lessons/:id" style patterns. */
export function match(pattern: string, path: string): Record<string, string> | null {
  const [p] = path.split("?");
  const a = pattern.split("/"), b = p.split("/");
  if (a.length !== b.length) return null;
  const out: Record<string, string> = {};
  for (let i = 0; i < a.length; i++) {
    if (a[i].startsWith(":")) out[a[i].slice(1)] = decodeURIComponent(b[i]);
    else if (a[i] !== b[i]) return null;
  }
  return out;
}

export function query(name: string): string | null { return new URLSearchParams(location.search).get(name); }
