/**
 * CNT-05 on mobile: a small LaTeX subset parsed into a tree that src/math.tsx draws with plain React Native views
 * (fractions stacked, powers raised, roots with a bar), so equations work offline with no web view or extra package.
 * Anything outside the subset makes the parser give up, and the screen shows the author's plain-text reading instead:
 * a wrong-looking equation is worse than a plain one.
 */
export type MathNode =
  | { k: "text"; s: string; italic?: boolean }
  | { k: "row"; c: MathNode[] }
  | { k: "frac"; n: MathNode; d: MathNode; small?: boolean }
  | { k: "sup"; base: MathNode; sup: MathNode }
  | { k: "sub"; base: MathNode; sub: MathNode }
  | { k: "subsup"; base: MathNode; sub: MathNode; sup: MathNode }
  | { k: "sqrt"; body: MathNode; index?: MathNode }
  | { k: "accent"; body: MathNode; mark: string };

const SYMBOLS: Record<string, string> = {
  alpha: "α", beta: "β", gamma: "γ", delta: "δ", epsilon: "ε", varepsilon: "ε", zeta: "ζ", eta: "η", theta: "θ", vartheta: "ϑ", iota: "ι", kappa: "κ",
  lambda: "λ", mu: "μ", nu: "ν", xi: "ξ", pi: "π", rho: "ρ", sigma: "σ", tau: "τ", upsilon: "υ", phi: "φ", varphi: "φ", chi: "χ", psi: "ψ", omega: "ω",
  Gamma: "Γ", Delta: "Δ", Theta: "Θ", Lambda: "Λ", Xi: "Ξ", Pi: "Π", Sigma: "Σ", Phi: "Φ", Psi: "Ψ", Omega: "Ω",
  times: "×", cdot: "·", pm: "±", mp: "∓", div: "÷", le: "≤", leq: "≤", ge: "≥", geq: "≥", ne: "≠", neq: "≠", approx: "≈", sim: "∼", propto: "∝", equiv: "≡",
  to: "→", rightarrow: "→", leftarrow: "←", Rightarrow: "⇒", leftrightarrow: "↔", rightleftharpoons: "⇌", infty: "∞", partial: "∂", nabla: "∇",
  int: "∫", oint: "∮", sum: "Σ", prod: "Π", degree: "°", circ: "°", angle: "∠", perp: "⊥", parallel: "∥", ldots: "…", cdots: "⋯", hbar: "ħ", ell: "ℓ",
  in: "∈", subset: "⊂", cup: "∪", cap: "∩", forall: "∀", exists: "∃", therefore: "∴", because: "∵", prime: "′",
  ",": "\u2009", ";": "\u2005", ":": "\u2005", "!": "", " ": " ", quad: "\u2003", qquad: "\u2003\u2003", "{": "{", "}": "}", "%": "%", "$": "$", "_": "_", "#": "#", "&": "&", "\\": " ",
};
const FUNCTIONS = new Set(["sin", "cos", "tan", "cot", "sec", "csc", "log", "ln", "exp", "lim", "max", "min", "sinh", "cosh", "tanh", "arcsin", "arccos", "arctan", "det"]);
const ACCENTS: Record<string, string> = { vec: "→", hat: "^", bar: "‾", overline: "‾", dot: "˙", ddot: "¨", tilde: "~" };
const IGNORED = new Set(["left", "right", "displaystyle", "textstyle", "big", "Big", "bigg", "Bigg", "limits"]);

class GiveUp extends Error {}

export function parseMath(src: string): MathNode | null {
  if (src.length > 2000) return null;
  let i = 0;
  const peek = () => src[i];
  const readName = () => { let n = ""; if (/[a-zA-Z]/.test(src[i] ?? "")) { while (/[a-zA-Z]/.test(src[i] ?? "")) n += src[i++]; } else n = src[i++] ?? ""; return n; };
  const readText = () => { // \text{...}: taken literally, braces nested
    if (peek() !== "{") throw new GiveUp(); i++; let depth = 1, s = "";
    while (i < src.length) { const ch = src[i++]; if (ch === "{") depth++; else if (ch === "}" && --depth === 0) return s; if (ch === "\\" && src[i] && "{}%$&#_ ".includes(src[i])) { s += src[i++]; continue; } s += ch; }
    throw new GiveUp();
  };
  const group = (): MathNode => { // a {…} group, or one token
    while (peek() === " ") i++;
    if (peek() === "{") { i++; const r = row("}"); if (src[i++] !== "}") throw new GiveUp(); return r; }
    if (peek() === "\\") return atom();
    const ch = src[i++]; if (ch === undefined) throw new GiveUp();
    return { k: "text", s: ch, italic: /[a-zA-Z]/.test(ch) };
  };
  const atom = (): MathNode => {
    const ch = src[i];
    if (ch === "\\") {
      i++; const name = readName();
      if (name === "frac" || name === "dfrac" || name === "tfrac") { const n = group(), d = group(); return { k: "frac", n, d, small: name === "tfrac" }; }
      if (name === "sqrt") { let index: MathNode | undefined; if (peek() === "[") { i++; index = row("]"); if (src[i++] !== "]") throw new GiveUp(); } return { k: "sqrt", body: group(), index }; }
      if (name === "text" || name === "mathrm" || name === "textrm" || name === "operatorname" || name === "mbox") return { k: "text", s: readText() };
      if (name === "mathbf" || name === "boldsymbol" || name === "mathit") return group();
      if (ACCENTS[name]) return { k: "accent", body: group(), mark: ACCENTS[name] };
      if (FUNCTIONS.has(name)) return { k: "text", s: name };
      if (IGNORED.has(name)) { if (name === "left" || name === "right") { const d = src[i++]; return { k: "text", s: d === "." ? "" : d === "\\" ? readName() === "{" ? "{" : "}" : d }; } return { k: "text", s: "" }; }
      if (name in SYMBOLS) return { k: "text", s: SYMBOLS[name] };
      throw new GiveUp(); // unknown command: fall back to the plain reading
    }
    if (ch === "{") { i++; const r = row("}"); if (src[i++] !== "}") throw new GiveUp(); return r; }
    if (ch === "}" || ch === "]") throw new GiveUp();
    if (ch === "^" || ch === "_") throw new GiveUp(); // a script with nothing before it
    i++;
    if (ch === "-") return { k: "text", s: "−" };
    if (ch === "*") return { k: "text", s: "∗" };
    if (ch === "'") return { k: "text", s: "′" };
    return { k: "text", s: ch, italic: /[a-zA-Z]/.test(ch) };
  };
  const row = (end?: string): MathNode => {
    const c: MathNode[] = [];
    while (i < src.length && src[i] !== end) {
      if (src[i] === " ") { i++; continue; }
      if (src[i] === "&") throw new GiveUp(); // alignment environments are not supported
      let base = atom();
      for (;;) {
        while (peek() === " ") i++;
        if (peek() === "^" || peek() === "_") {
          const kind = src[i++]; const arg = group();
          if (kind === "^") base = base.k === "sub" ? { k: "subsup", base: base.base, sub: base.sub, sup: arg } : base.k === "sup" ? (() => { throw new GiveUp(); })() : { k: "sup", base, sup: arg };
          else base = base.k === "sup" ? { k: "subsup", base: base.base, sub: arg, sup: base.sup } : base.k === "sub" ? (() => { throw new GiveUp(); })() : { k: "sub", base, sub: arg };
        } else break;
      }
      c.push(base);
    }
    return c.length === 1 ? c[0] : { k: "row", c };
  };
  try {
    const r = row();
    if (i !== src.length) return null;
    return r;
  } catch (e) {
    if (e instanceof GiveUp) return null;
    throw e;
  }
}
