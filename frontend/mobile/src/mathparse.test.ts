// Run with: node --test frontend/mobile/src/mathparse.test.ts   (Node 23.6+ runs TypeScript files directly)
import assert from "node:assert/strict";
import { test } from "node:test";
import { readFileSync, readdirSync } from "node:fs";
import { parseMath, type MathNode } from "./mathparse.ts";

const flat = (n: MathNode | null): string => {
  if (!n) return "∅";
  switch (n.k) {
    case "text": return n.s;
    case "row": return n.c.map(flat).join("");
    case "frac": return `(${flat(n.n)})/(${flat(n.d)})`;
    case "sup": return `${flat(n.base)}^(${flat(n.sup)})`;
    case "sub": return `${flat(n.base)}_(${flat(n.sub)})`;
    case "subsup": return `${flat(n.base)}_(${flat(n.sub)})^(${flat(n.sup)})`;
    case "sqrt": return `√(${flat(n.body)})`;
    case "accent": return `${n.mark}(${flat(n.body)})`;
  }
};

test("fractions, roots, powers and scripts", () => {
  assert.equal(flat(parseMath("x = \\dfrac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}")), "x=(−b±√(b^(2)−4ac))/(2a)");
  assert.equal(flat(parseMath("\\tfrac12 g t^2")), "(1)/(2)gt^(2)");
  assert.equal(flat(parseMath("V_{\\text{solution}}")), "V_(solution)");
  assert.equal(flat(parseMath("x_1^2")), "x_(1)^(2)");
  assert.equal(flat(parseMath("\\vec{F} = m\\vec{a}")), "→(F)=m→(a)");
  assert.equal(flat(parseMath("\\sin^2\\theta")), "sin^(2)θ");
});

test("gives up instead of drawing something wrong", () => {
  for (const bad of ["\\begin{matrix} a & b \\end{matrix}", "\\frac{1}{", "x^", "\\unknowncommand{x}", "a}", "x^2^3"]) assert.equal(parseMath(bad), null, bad);
});

test("every equation in the seed content parses", () => {
  const dir = new URL("../../../content/seed/packages/", import.meta.url);
  let n = 0;
  for (const f of readdirSync(dir)) {
    if (!f.endsWith(".json")) continue;
    const walk = (x: unknown): void => {
      if (Array.isArray(x)) x.forEach(walk);
      else if (x && typeof x === "object") { const o = x as Record<string, unknown>; if (o.type === "equation" && typeof o.latex === "string") { n++; assert.notEqual(parseMath(o.latex), null, o.latex); } Object.values(o).forEach(walk); }
    };
    walk(JSON.parse(readFileSync(new URL(f, dir), "utf8")));
  }
  assert.ok(n >= 5, `found ${n} equations`);
});
