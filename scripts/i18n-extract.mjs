#!/usr/bin/env node
// CNT-09: moves the visible English text of web pages into the interface-string files so it can be translated.
// Usage: node scripts/i18n-extract.mjs <prefix> <file.tsx> [<prefix> <file.tsx> ...]
// What it changes (parsed with the TypeScript compiler, never with regular expressions):
//   - text between JSX tags                         ->  {tx("prefix.key")}
//   - string values of label, placeholder, aria-label, title, hint, alt and what attributes
//   - string literals rendered directly as children ({ok ? "Saved" : "Not saved"})
// It does not touch code, ids, class names, template strings, module-level constants or text inside <code>/<pre>.
// New keys are added to frontend/web/src/i18n/en.json and content/seed/ui/en.json (kept identical). Re-running is safe:
// text that is already {tx(...)} is not text any more.
import { createRequire } from "node:module";
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join, relative } from "node:path";
import { fileURLToPath } from "node:url";
const root = join(dirname(fileURLToPath(import.meta.url)), "..");
// the TypeScript compiler API (TypeScript 5.x, from the mobile project; the web project uses the native TypeScript 7 compiler, which has no JS API)
const require = createRequire(join(root, "frontend/mobile/package.json"));
const ts = require("typescript");
const EN_FILES = [join(root, "frontend/web/src/i18n/en.json"), join(root, "content/seed/ui/en.json")];
const en = JSON.parse(readFileSync(EN_FILES[0], "utf8"));
const byValue = new Map(); // prefix|text -> key, so the same text in one area shares a key
for (const [k, v] of Object.entries(en)) byValue.set(k.split(".")[0] + "|" + v, k);
const ATTRS = new Set(["label", "placeholder", "aria-label", "title", "hint", "alt", "what"]);
const ENT = { amp: "&", lt: "<", gt: ">", quot: '"', apos: "'", nbsp: "\u00a0", rarr: "→", larr: "←", hellip: "…", mdash: "—", ndash: "–", ldquo: "“", rdquo: "”", lsquo: "‘", rsquo: "’", middot: "·", times: "×" };
const decode = (s) => s.replace(/&(#x[0-9a-f]+|#\d+|[a-z]+);/gi, (m, e) => e[0] === "#" ? String.fromCodePoint(e[1] === "x" || e[1] === "X" ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10)) : ENT[e] ?? m);
const worth = (s) => /[A-Za-z]{2,}/.test(s) && s.length <= 600 && !/^NEETIITPro$/.test(s); // the product name is never translated
let added = 0;

function keyFor(prefix, text) {
  const hit = byValue.get(prefix + "|" + text); if (hit) return hit;
  const words = text.replace(/[^A-Za-z ]+/g, " ").trim().split(/\s+/).filter(Boolean).slice(0, 5);
  let base = words.map((w, i) => (i === 0 ? w.toLowerCase() : w[0].toUpperCase() + w.slice(1).toLowerCase())).join("") || "text";
  base = base.replace(/^[^a-z]+/, "") || "text";
  let k = `${prefix}.${base}`, n = 0;
  while (k in en) k = `${prefix}.${base}${String.fromCharCode(66 + n++)}`.replace(/[^a-zA-Z.]/g, "");
  en[k] = text; byValue.set(prefix + "|" + text, k); added++;
  return k;
}

function run(prefix, file) {
  if (!/^[a-z]+$/.test(prefix)) throw new Error("prefix must be lowercase letters: " + prefix);
  const src = readFileSync(file, "utf8");
  const sf = ts.createSourceFile(file, src, ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
  const edits = [];
  const insideCode = (n) => { for (let p = n.parent; p; p = p.parent) if (ts.isJsxElement(p) && ["code", "pre", "kbd", "style", "script"].includes(p.openingElement.tagName.getText(sf))) return true; return false; };
  const renderedLiteral = (n) => { // a string literal whose value ends up as a rendered child
    let p = n.parent;
    while (p && (ts.isConditionalExpression(p) || ts.isParenthesizedExpression(p) || (ts.isBinaryExpression(p) && [ts.SyntaxKind.AmpersandAmpersandToken, ts.SyntaxKind.BarBarToken, ts.SyntaxKind.QuestionQuestionToken].includes(p.operatorToken.kind)))) {
      if (ts.isConditionalExpression(p) && p.condition === n) return false;
      if (ts.isBinaryExpression(p) && p.left === n && p.operatorToken.kind === ts.SyntaxKind.AmpersandAmpersandToken) return false;
      n = p; p = p.parent;
    }
    return !!p && ts.isJsxExpression(p) && (ts.isJsxElement(p.parent) || ts.isJsxFragment(p.parent));
  };
  const visit = (n) => {
    if (ts.isJsxText(n) && !insideCode(n)) {
      const raw = n.getText(sf); const text = decode(raw).replace(/\s+/g, " ").trim();
      if (worth(text)) {
        const lead = /^[ \t]+\S/.test(raw) || (/^\s/.test(raw) && !/^\s*\n/.test(raw)), trail = /[^\s][ \t]+$/.test(raw) || (/\s$/.test(raw) && !/\n\s*$/.test(raw));
        edits.push([n.getStart(sf), n.getEnd(), (lead ? '{" "}' : "") + `{tx("${keyFor(prefix, text)}")}` + (trail ? '{" "}' : "")]);
      }
    } else if (ts.isJsxAttribute(n) && n.initializer && ts.isStringLiteral(n.initializer) && ATTRS.has(n.name.getText(sf))) {
      const text = n.initializer.text.replace(/\s+/g, " ").trim();
      if (worth(text)) edits.push([n.initializer.getStart(sf), n.initializer.getEnd(), `{tx("${keyFor(prefix, text)}")}`]);
    } else if (ts.isJsxAttribute(n) && n.initializer && ts.isJsxExpression(n.initializer) && n.initializer.expression && ts.isStringLiteral(n.initializer.expression) && ATTRS.has(n.name.getText(sf))) {
      const text = n.initializer.expression.text.replace(/\s+/g, " ").trim();
      if (worth(text)) edits.push([n.initializer.expression.getStart(sf), n.initializer.expression.getEnd(), `tx("${keyFor(prefix, text)}")`]);
    } else if ((ts.isStringLiteral(n) || ts.isNoSubstitutionTemplateLiteral(n)) && renderedLiteral(n) && !insideCode(n)) {
      const text = n.text.replace(/\s+/g, " ").trim();
      if (worth(text)) { // spaces at the ends of a rendered literal (" · new") are kept outside the translatable text
        const call = `tx("${keyFor(prefix, text)}")`, lead = /^\s/.test(n.text), trail = /\s$/.test(n.text);
        edits.push([n.getStart(sf), n.getEnd(), lead || trail ? `(${lead ? '" " + ' : ""}${call}${trail ? ' + " "' : ""})` : call]);
      }
      return;
    }
    ts.forEachChild(n, visit);
  };
  visit(sf);
  if (!edits.length) { console.log(relative(root, file) + ": nothing to extract"); return; }
  edits.sort((a, b) => b[0] - a[0]);
  let out = src; for (const [s, e, r] of edits) out = out.slice(0, s) + r + out.slice(e);
  // import tx from the i18n module (relative to the file)
  let rel = relative(dirname(file), join(root, "frontend/web/src/i18n")).replace(/\\/g, "/"); if (!rel.startsWith(".")) rel = "./" + rel;
  const imp = new RegExp(`import \\{([^}]*)\\} from "${rel.replace(/[.\/]/g, (c) => "\\" + c)}";`);
  if (imp.test(out)) { out = out.replace(imp, (m, names) => names.split(",").map((x) => x.trim()).includes("tx") ? m : `import {${names.trimEnd()}, tx } from "${rel}";`); }
  else { const last = [...out.matchAll(/^import .*;$/gm)].pop(); const at = last ? last.index + last[0].length : 0; out = out.slice(0, at) + `\nimport { tx } from "${rel}";` + out.slice(at); }
  writeFileSync(file, out);
  console.log(`${relative(root, file)}: ${edits.length} texts`);
}

const args = process.argv.slice(2);
if (args.length < 2 || args.length % 2) { console.error("usage: node scripts/i18n-extract.mjs <prefix> <file.tsx> [...]"); process.exit(1); }
for (let i = 0; i < args.length; i += 2) run(args[i], join(process.cwd(), args[i + 1]));
const text = JSON.stringify(en, null, 2) + "\n";
for (const f of EN_FILES) writeFileSync(f, text);
console.log(`${added} new interface strings; ${Object.keys(en).length} in total`);
