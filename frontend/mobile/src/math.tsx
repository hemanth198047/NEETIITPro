import { Text, View } from "react-native";
import { MathNode, parseMath } from "./mathparse";

/**
 * CNT-05: equations drawn with native views (no web view, works offline). Screen readers hear the author's plain-text
 * reading, never the LaTeX. When the LaTeX is outside the supported subset, the plain reading is shown instead.
 */
export function Equation({ latex, plain, color, size = 18 }: { latex?: string; plain: string; color: string; size?: number }) {
  const tree = latex ? parseMath(latex) : null;
  return (
    <View accessible accessibilityRole="text" accessibilityLabel={`Equation: ${plain}`} style={{ flexDirection: "row", flexWrap: "wrap", alignItems: "center" }}>
      {tree ? <Node n={tree} color={color} size={size} /> : <Text style={{ color, fontSize: size - 2 }}>{plain}</Text>}
    </View>
  );
}

function Node({ n, color, size }: { n: MathNode; color: string; size: number }) {
  const small = Math.max(10, Math.round(size * 0.68));
  switch (n.k) {
    case "text":
      return <Text style={{ color, fontSize: size, fontStyle: n.italic ? "italic" : "normal", fontFamily: n.italic ? "serif" : undefined }}>{n.s}</Text>;
    case "row":
      return <View style={{ flexDirection: "row", flexWrap: "wrap", alignItems: "center" }}>{n.c.map((c, i) => <Node key={i} n={c} color={color} size={size} />)}</View>;
    case "frac": {
      const s = n.small ? small : Math.max(12, Math.round(size * 0.9));
      return (
        <View style={{ alignItems: "center", marginHorizontal: 3 }}>
          <Node n={n.n} color={color} size={s} />
          <View style={{ alignSelf: "stretch", height: 1.5, backgroundColor: color, marginVertical: 1 }} />
          <Node n={n.d} color={color} size={s} />
        </View>
      );
    }
    case "sup":
      return <View style={{ flexDirection: "row", alignItems: "flex-start" }}><Node n={n.base} color={color} size={size} /><View style={{ marginTop: -size * 0.15 }}><Node n={n.sup} color={color} size={small} /></View></View>;
    case "sub":
      return <View style={{ flexDirection: "row", alignItems: "flex-end" }}><Node n={n.base} color={color} size={size} /><View style={{ marginBottom: -size * 0.2 }}><Node n={n.sub} color={color} size={small} /></View></View>;
    case "subsup":
      return (
        <View style={{ flexDirection: "row", alignItems: "center" }}>
          <Node n={n.base} color={color} size={size} />
          <View style={{ justifyContent: "space-between" }}><Node n={n.sup} color={color} size={small} /><Node n={n.sub} color={color} size={small} /></View>
        </View>
      );
    case "sqrt":
      return (
        <View style={{ flexDirection: "row", alignItems: "flex-end" }}>
          {n.index ? <View style={{ marginRight: -4, marginBottom: size * 0.4 }}><Node n={n.index} color={color} size={Math.max(9, Math.round(size * 0.5))} /></View> : null}
          <Text style={{ color, fontSize: size * 1.15 }}>√</Text>
          <View style={{ borderTopWidth: 1.5, borderTopColor: color, paddingHorizontal: 2, paddingTop: 1 }}><Node n={n.body} color={color} size={size} /></View>
        </View>
      );
    case "accent":
      return <View style={{ alignItems: "center" }}><Text style={{ color, fontSize: small, lineHeight: small }}>{n.mark}</Text><Node n={n.body} color={color} size={size} /></View>;
  }
}
