package app.neetiitpro.content;

import java.util.*;

/**
 * [CNT-10] Author-side checks for numeric and symbolic answers. Units: parses expressions such as "m/s^2", "kg m s^-2", "kJ/mol",
 * "N", "mol L^-1" into an SI dimension vector and factor, so a key in one unit can be compared with a value in another.
 * Expressions: compares two formulas (e.g. "2*(x+1)" and "2x+2") by evaluating both at many random points.
 * These are checks that help reviewers; they do not replace a reviewer and are not used to mark learners.
 */
public final class MathCheck {
  private MathCheck() {}

  // ------------------------------------------------------------------ units
  /** Dimension exponents in the order m, kg, s, A, K, mol, cd; factor converts to SI base units. */
  public record Unit(double factor, int[] dims) {
    public boolean sameDimension(Unit o) { return Arrays.equals(dims, o.dims); }
  }
  static final String[] BASE = {"m", "kg", "s", "A", "K", "mol", "cd"};
  static final Map<String, Unit> UNITS = new HashMap<>();
  static final Map<String, Double> PREFIX = Map.ofEntries(Map.entry("G", 1e9), Map.entry("M", 1e6), Map.entry("k", 1e3), Map.entry("h", 1e2), Map.entry("c", 1e-2),
      Map.entry("m", 1e-3), Map.entry("u", 1e-6), Map.entry("µ", 1e-6), Map.entry("n", 1e-9), Map.entry("p", 1e-12));
  static void def(String name, double f, int... d) { UNITS.put(name, new Unit(f, Arrays.copyOf(d, 7))); }
  static {
    def("m", 1, 1); def("g", 1e-3, 0, 1); def("s", 1, 0, 0, 1); def("A", 1, 0, 0, 0, 1); def("K", 1, 0, 0, 0, 0, 1); def("mol", 1, 0, 0, 0, 0, 0, 1); def("cd", 1, 0, 0, 0, 0, 0, 0, 1);
    def("N", 1, 1, 1, -2); def("J", 1, 2, 1, -2); def("W", 1, 2, 1, -3); def("Pa", 1, -1, 1, -2); def("C", 1, 0, 0, 1, 1); def("V", 1, 2, 1, -3, -1);
    def("ohm", 1, 2, 1, -3, -2); def("Ω", 1, 2, 1, -3, -2); def("F", 1, -2, -1, 4, 2); def("T", 1, 0, 1, -2, -1); def("Hz", 1, 0, 0, -1); def("Wb", 1, 2, 1, -2, -1); def("H", 1, 2, 1, -2, -2);
    def("L", 1e-3, 3); def("min", 60, 0, 0, 1); def("h", 3600, 0, 0, 1); def("eV", 1.602176634e-19, 2, 1, -2); def("atm", 101325, -1, 1, -2); def("bar", 1e5, -1, 1, -2);
    def("cal", 4.184, 2, 1, -2); def("M", 1000, -3, 0, 0, 0, 0, 1); def("rad", 1); def("deg", Math.PI / 180); def("°", Math.PI / 180); def("amu", 1.66053906660e-27, 0, 1); def("u", 1.66053906660e-27, 0, 1);
  }
  static Unit lookup(String sym) {
    if (UNITS.containsKey(sym)) return UNITS.get(sym);
    for (var p : PREFIX.entrySet()) if (sym.startsWith(p.getKey()) && sym.length() > p.getKey().length()) {
      Unit u = UNITS.get(sym.substring(p.getKey().length()));
      if (u != null) return new Unit(u.factor() * p.getValue(), u.dims());
    }
    throw new IllegalArgumentException("Unknown unit: " + sym);
  }
  /** Parses "kg m s^-2", "m/s^2", "kJ mol^-1", "mol/L". Everything after a single '/' is divided. Empty means dimensionless. */
  public static Unit parseUnit(String text) {
    String t = text == null ? "" : text.trim().replace("·", " ").replace("*", " ").replace("²", "^2").replace("³", "^3").replace("⁻¹", "^-1");
    double f = 1; int[] d = new int[7]; if (t.isEmpty()) return new Unit(1, d);
    String[] parts = t.split("/", -1); if (parts.length > 2) throw new IllegalArgumentException("Use at most one '/' in a unit");
    for (int side = 0; side < parts.length; side++) for (String tok : parts[side].trim().split("\\s+")) {
      if (tok.isEmpty()) { if (side == 1) throw new IllegalArgumentException("Nothing after '/'"); continue; }
      String sym = tok; int exp = 1; int caret = tok.indexOf('^');
      if (caret >= 0) { sym = tok.substring(0, caret); try { exp = Integer.parseInt(tok.substring(caret + 1).replace("(", "").replace(")", "")); } catch (NumberFormatException e) { throw new IllegalArgumentException("Bad exponent in " + tok); } }
      else { int k = sym.length(); while (k > 0 && Character.isDigit(sym.charAt(k - 1))) k--; if (k < sym.length() && k > 0) { exp = Integer.parseInt(sym.substring(k)); sym = sym.substring(0, k); } }
      if (side == 1) exp = -exp; Unit u = lookup(sym);
      f *= Math.pow(u.factor(), exp); for (int i = 0; i < 7; i++) d[i] += u.dims()[i] * exp;
    }
    return new Unit(f, d);
  }
  public static String describe(Unit u) {
    StringBuilder b = new StringBuilder(); for (int i = 0; i < 7; i++) if (u.dims()[i] != 0) b.append(b.length() == 0 ? "" : " ").append(BASE[i]).append(u.dims()[i] == 1 ? "" : "^" + u.dims()[i]);
    return b.length() == 0 ? "dimensionless" : b.toString();
  }
  /** Converts value from one unit to another; throws if the dimensions differ. */
  public static double convert(double value, String from, String to) {
    Unit a = parseUnit(from), b = parseUnit(to);
    if (!a.sameDimension(b)) throw new IllegalArgumentException("'" + from + "' (" + describe(a) + ") and '" + to + "' (" + describe(b) + ") measure different things");
    return value * a.factor() / b.factor();
  }

  // ------------------------------------------------------------------ expressions
  /** Recursive-descent parser for + - * / ^, unary minus, parentheses, numbers, variables and sin cos tan sqrt ln log exp abs; "2x" means 2*x. */
  static final class Parser {
    final String s; int i; final Map<String, Double> vars;
    Parser(String s, Map<String, Double> vars) { this.s = s.replace(" ", "").replace("×", "*").replace("−", "-").replace("π", "pi"); this.vars = vars; }
    double parse() { double v = expr(); if (i != s.length()) throw new IllegalArgumentException("Unexpected '" + s.charAt(i) + "' at position " + (i + 1)); return v; }
    double expr() { double v = term(); while (i < s.length() && (s.charAt(i) == '+' || s.charAt(i) == '-')) { char op = s.charAt(i++); double r = term(); v = op == '+' ? v + r : v - r; } return v; }
    double term() {
      double v = factor();
      while (i < s.length()) {
        char ch = s.charAt(i);
        if (ch == '*' || ch == '/') { i++; double r = factor(); v = ch == '*' ? v * r : v / r; }
        else if (ch == '(' || Character.isLetter(ch)) v *= factor(); // implicit multiplication: 2x, 3(x+1), x y
        else break;
      }
      return v;
    }
    /** Unary minus binds looser than '^' (so -x^2 is -(x^2)); the exponent itself may carry a sign (2^-1). */
    double factor() {
      if (i < s.length() && s.charAt(i) == '-') { i++; return -factor(); }
      if (i < s.length() && s.charAt(i) == '+') { i++; return factor(); }
      double b = atom(); if (i < s.length() && s.charAt(i) == '^') { i++; return Math.pow(b, factor()); } return b;
    }
    double atom() {
      if (i >= s.length()) throw new IllegalArgumentException("Expression ends too early");
      char ch = s.charAt(i);
      if (ch == '(') { i++; double v = expr(); if (i >= s.length() || s.charAt(i) != ')') throw new IllegalArgumentException("Missing ')'"); i++; return v; }
      if (Character.isDigit(ch) || ch == '.') { int st = i; while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
        if (i < s.length() && (s.charAt(i) == 'e' || s.charAt(i) == 'E') && i + 1 < s.length() && (Character.isDigit(s.charAt(i + 1)) || s.charAt(i + 1) == '-')) { i++; if (s.charAt(i) == '-') i++; while (i < s.length() && Character.isDigit(s.charAt(i))) i++; }
        return Double.parseDouble(s.substring(st, i)); }
      if (Character.isLetter(ch)) {
        int st = i; while (i < s.length() && Character.isLetter(s.charAt(i))) i++; String name = s.substring(st, i);
        for (String fn : new String[] {"sqrt", "sin", "cos", "tan", "ln", "log", "exp", "abs"}) if (name.equals(fn) && i < s.length() && s.charAt(i) == '(') {
          double a = atom(); return switch (fn) { case "sqrt" -> Math.sqrt(a); case "sin" -> Math.sin(a); case "cos" -> Math.cos(a); case "tan" -> Math.tan(a); case "ln" -> Math.log(a); case "log" -> Math.log10(a); case "exp" -> Math.exp(a); default -> Math.abs(a); };
        }
        if (name.equals("pi")) return Math.PI;
        if (name.length() > 1 && !vars.containsKey(name)) { i = st + 1; name = name.substring(0, 1); } // "xy" means x*y
        Double v = vars.get(name); if (v == null) throw new IllegalArgumentException("Unknown variable " + name); return v;
      }
      throw new IllegalArgumentException("Unexpected '" + ch + "'");
    }
  }
  public static Set<String> variables(String expr) {
    Set<String> out = new TreeSet<>(); String t = expr.replaceAll("(sqrt|sin|cos|tan|ln|log|exp|abs|pi)", " ");
    for (char ch : t.toCharArray()) if (Character.isLetter(ch)) out.add(String.valueOf(ch)); return out;
  }
  public static double eval(String expr, Map<String, Double> vars) { return new Parser(expr, vars).parse(); }
  /** True when both expressions agree (relative 1e-9) at 40 random points where both are defined; at least 20 such points are required. */
  public static boolean equivalent(String a, String b) {
    Set<String> vs = new TreeSet<>(variables(a)); vs.addAll(variables(b)); Random r = new Random(42); int agreed = 0;
    for (int k = 0; k < 40; k++) {
      Map<String, Double> m = new HashMap<>(); for (String v : vs) m.put(v, 0.1 + r.nextDouble() * 3);
      double x = eval(a, m), y = eval(b, m); if (Double.isNaN(x) || Double.isNaN(y) || Double.isInfinite(x) || Double.isInfinite(y)) continue;
      if (Math.abs(x - y) > 1e-9 * Math.max(1, Math.max(Math.abs(x), Math.abs(y)))) return false; agreed++;
    }
    if (agreed < 20) throw new IllegalArgumentException("Could not evaluate the expressions at enough points to compare them");
    return true;
  }
}
