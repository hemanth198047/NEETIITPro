"""Exact, reproducible SVG figures for the Phase 1 demo packages.

Every coordinate is computed from the stated physics/maths, not hand-drawn, so the figure stays consistent
with the numbers in its caption. Run via build_demo_seed.py. Output: content/seed/figures/*.svg
"""
import math

INK = "#1f2a37"; MUTED = "#5b6675"; ACCENT = "#1d5fa8"; ACCENT2 = "#b4461e"; GRID = "#e3e7ec"
FONT = "font-family='Inter, Segoe UI, Arial, sans-serif'"

def svg(fid, w, h, title, desc, body):
    return (f"<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 {w} {h}' width='100%' role='img' "
            f"aria-labelledby='{fid}-t {fid}-d' {FONT}>"
            f"<title id='{fid}-t'>{esc(title)}</title><desc id='{fid}-d'>{esc(desc)}</desc>"
            f"<defs><marker id='{fid}-arr' viewBox='0 0 10 10' refX='9' refY='5' markerWidth='7' markerHeight='7' orient='auto-start-reverse'>"
            f"<path d='M0,0 L10,5 L0,10 z' fill='{INK}'/></marker>"
            f"<marker id='{fid}-arrA' viewBox='0 0 10 10' refX='9' refY='5' markerWidth='7' markerHeight='7' orient='auto-start-reverse'>"
            f"<path d='M0,0 L10,5 L0,10 z' fill='{ACCENT}'/></marker>"
            f"<marker id='{fid}-arrB' viewBox='0 0 10 10' refX='9' refY='5' markerWidth='7' markerHeight='7' orient='auto-start-reverse'>"
            f"<path d='M0,0 L10,5 L0,10 z' fill='{ACCENT2}'/></marker></defs>"
            f"<rect width='{w}' height='{h}' fill='#ffffff'/>{body}</svg>")

def esc(s):
    return str(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

def text(x, y, s, size=13, fill=INK, anchor="start", weight="normal", italic=False):
    s = esc(s)
    st = " font-style='italic'" if italic else ""
    return f"<text x='{x:.1f}' y='{y:.1f}' font-size='{size}' fill='{fill}' text-anchor='{anchor}' font-weight='{weight}'{st}>{s}</text>"

def line(x1, y1, x2, y2, stroke=INK, w=1.5, marker=None, dash=None):
    m = f" marker-end='url(#{marker})'" if marker else ""
    d = f" stroke-dasharray='{dash}'" if dash else ""
    return f"<line x1='{x1:.1f}' y1='{y1:.1f}' x2='{x2:.1f}' y2='{y2:.1f}' stroke='{stroke}' stroke-width='{w}'{m}{d}/>"

def polyline(pts, stroke=ACCENT, w=2.5, dash=None):
    d = f" stroke-dasharray='{dash}'" if dash else ""
    return "<polyline fill='none' stroke='%s' stroke-width='%s'%s points='%s'/>" % (stroke, w, d, " ".join(f"{x:.1f},{y:.1f}" for x, y in pts))

# ------------------------------------------------------------------ Physics
def projectile_trajectory():
    fid = "fig-phy-traj"; u, th, g = 20.0, math.radians(45), 10.0
    T = 2*u*math.sin(th)/g; R = u*u*math.sin(2*th)/g; H = (u*math.sin(th))**2/(2*g)
    s = 12.0; ox, oy = 60, 230  # equal scales on both axes: 12 px per metre, so the 45 degree angle is true
    X = lambda x: ox + x*s; Y = lambda y: oy - y*s
    b = []
    for xm in range(0, 45, 5):
        b.append(line(X(xm), Y(0), X(xm), Y(12), GRID, 1)); b.append(text(X(xm), Y(0)+18, str(xm), 11, MUTED, "middle"))
    for ym in range(0, 13, 2):
        b.append(line(X(0), Y(ym), X(44), Y(ym), GRID, 1)); b.append(text(X(0)-8, Y(ym)+4, str(ym), 11, MUTED, "end"))
    b.append(line(X(0), Y(0), X(45), Y(0), INK, 1.5, f"{fid}-arr")); b.append(line(X(0), Y(0), X(0), Y(13), INK, 1.5, f"{fid}-arr"))
    b.append(text(X(45), Y(0)+34, "x (m)", 12, INK, "end")); b.append(text(X(0)+6, Y(13)+4, "y (m)", 12))
    pts = [(X(u*math.cos(th)*t), Y(u*math.sin(th)*t - 0.5*g*t*t)) for t in [T*i/120 for i in range(121)]]
    b.append(polyline(pts))
    b.append(line(X(0), Y(0), X(7), Y(7), ACCENT2, 2, f"{fid}-arrB")); b.append(text(X(7)+4, Y(7)-4, "u = 20 m/s", 12, ACCENT2, weight="bold"))
    b.append(f"<path d='M{X(3):.1f},{Y(0):.1f} A{3*s:.1f},{3*s:.1f} 0 0 0 {X(3*math.cos(th)):.1f},{Y(3*math.sin(th)):.1f}' fill='none' stroke='{INK}'/>")
    b.append(text(X(3.4), Y(0.9), "θ = 45°", 12))
    b.append(line(X(R/2), Y(0), X(R/2), Y(H), MUTED, 1.2, None, "5 4")); b.append(text(X(R/2)+6, Y(H/2), f"H = {H:.0f} m", 12, INK, weight="bold"))
    b.append(f"<circle cx='{X(R/2):.1f}' cy='{Y(H):.1f}' r='4' fill='{ACCENT}'/>"); b.append(text(X(R/2), Y(H)-10, "highest point", 11, MUTED, "middle"))
    b.append(line(X(0), Y(-1.6), X(R), Y(-1.6), INK, 1.2, f"{fid}-arr")); b.append(line(X(R), Y(-1.6), X(0), Y(-1.6), INK, 1.2, f"{fid}-arr"))
    b.append(text(X(R/2), Y(-1.6)+16, f"R = {R:.0f} m   (time of flight T = {T:.2f} s)", 12, INK, "middle", "bold"))
    return fid, svg(fid, 620, 300, "Projectile trajectory for u = 20 m/s at 45 degrees",
        "Parabolic path drawn to scale with equal axis scales. Launch speed 20 m/s at 45 degrees, g = 10 m/s squared. "
        "Maximum height H = 10 m at x = 20 m; horizontal range R = 40 m; time of flight 2.83 s.", "".join(b))

def projectile_components():
    fid = "fig-phy-comp"; u, th, g = 20.0, math.radians(45), 10.0
    T = 2*u*math.sin(th)/g; R = u*u*math.sin(2*th)/g; H = (u*math.sin(th))**2/(2*g)
    s = 12.0; ox, oy = 70, 175; vs = 3.0  # velocity arrows: 3 px per m/s
    X = lambda x: ox + x*s; Y = lambda y: oy - y*s
    ux = u*math.cos(th); uy = u*math.sin(th)
    b = [line(X(-1), Y(0), X(44), Y(0), MUTED, 1)]
    pts = [(X(ux*t), Y(uy*t - 0.5*g*t*t)) for t in [T*i/120 for i in range(121)]]
    b.append(polyline(pts, "#9db8d8", 2, "6 4"))
    for (t, label) in [(0, "launch"), (T/2, "top"), (T, "landing")]:
        x = ux*t; y = uy*t - 0.5*g*t*t; vy = uy - g*t
        px, py = X(x), Y(y)
        b.append(f"<circle cx='{px:.1f}' cy='{py:.1f}' r='4' fill='{INK}'/>")
        b.append(line(px, py, px + ux*vs, py, ACCENT, 2.2, f"{fid}-arrA"))
        if abs(vy) > 0.01: b.append(line(px, py, px, py - vy*vs, ACCENT2, 2.2, f"{fid}-arrB"))
        b.append(line(px - 18, py + 8, px - 18, py + 8 + 30, INK, 1.4, f"{fid}-arr")); b.append(text(px - 22, py + 34, "g", 12, INK, "end", italic=True))
        vyl = "vᵧ = 0" if abs(vy) < 0.01 else f"vᵧ = {vy:+.1f} m/s"
        if label == "landing": b.append(text(px - 8, py + 58, f"{label}: {vyl}", 11, INK, "end"))
        else: b.append(text(px + 8, py - (vy*vs if vy > 0 else 0) - 8, f"{label}: {vyl}", 11, INK))
    b.append(text(20, 262, f"Blue arrows: horizontal component vₓ = {ux:.1f} m/s (same everywhere). Orange arrows: vertical component vᵧ.", 11, MUTED))
    b.append(text(20, 280, "Black arrows: acceleration g = 10 m/s² downward at every point, including the top.", 11, MUTED))
    return fid, svg(fid, 640, 292, "Velocity components and acceleration along a projectile path",
        "Same 45 degree, 20 m/s projectile. At launch the vertical component is +14.1 m/s, at the top it is zero, at landing it is "
        "-14.1 m/s. The horizontal component stays 14.1 m/s. Acceleration g points straight down at all three points.", "".join(b))

# ------------------------------------------------------------------ Chemistry
def mole_map():
    fid = "fig-chem-molemap"; b = []
    def box(x, y, w, h, t1, t2):
        return (f"<rect x='{x}' y='{y}' width='{w}' height='{h}' rx='10' fill='#f3f6fa' stroke='{INK}' stroke-width='1.5'/>"
                + text(x + w/2, y + 26, t1, 14, INK, "middle", "bold") + text(x + w/2, y + 46, t2, 12, MUTED, "middle"))
    b.append(box(20, 90, 160, 60, "Mass", "m in grams (g)"))
    b.append(box(250, 90, 160, 60, "Amount", "n in moles (mol)"))
    b.append(box(480, 90, 160, 60, "Particles", "N (atoms, molecules, ions)"))
    b.append(box(250, 230, 160, 60, "Gas volume", "V in litres (L)"))
    b.append(line(180, 108, 248, 108, INK, 1.5, f"{fid}-arr")); b.append(text(214, 100, "÷ M", 13, ACCENT, "middle", "bold"))
    b.append(line(250, 134, 182, 134, INK, 1.5, f"{fid}-arr")); b.append(text(214, 150, "× M", 13, ACCENT, "middle", "bold"))
    b.append(line(410, 108, 478, 108, INK, 1.5, f"{fid}-arr")); b.append(text(444, 100, "× Nₐ", 13, ACCENT, "middle", "bold"))
    b.append(line(480, 134, 412, 134, INK, 1.5, f"{fid}-arr")); b.append(text(444, 150, "÷ Nₐ", 13, ACCENT, "middle", "bold"))
    b.append(line(316, 150, 316, 228, INK, 1.5, f"{fid}-arr")); b.append(text(308, 194, "× Vₘ", 13, ACCENT2, "end", "bold"))
    b.append(line(344, 230, 344, 152, INK, 1.5, f"{fid}-arr")); b.append(text(352, 194, "÷ Vₘ", 13, ACCENT2, "start", "bold"))
    b.append(text(20, 30, "The mole is the hub: convert to moles first, then to anything else.", 14, INK, weight="bold"))
    b.append(text(20, 52, "M = molar mass (g/mol);  Nₐ = 6.022 × 10²³ mol⁻¹ (Avogadro constant).", 12, MUTED))
    b.append(text(430, 250, "Vₘ = molar volume of an ideal gas.", 12, MUTED))
    b.append(text(430, 268, "It depends on temperature and pressure:", 12, MUTED))
    b.append(text(430, 286, "22.7 L at 273.15 K, 1 bar;", 12, MUTED))
    b.append(text(430, 304, "22.4 L at 273.15 K, 1 atm.", 12, MUTED))
    return fid, svg(fid, 660, 320, "Mole conversion map",
        "Flow diagram with amount in moles at the centre. Mass converts to moles by dividing by molar mass M. Moles convert to "
        "number of particles by multiplying by the Avogadro constant 6.022 times 10 to the 23 per mole. Moles of an ideal gas "
        "convert to volume by multiplying by the molar volume, which is 22.7 L at 273.15 K and 1 bar, or 22.4 L at 273.15 K and 1 atm.", "".join(b))

def limiting_reagent():
    fid = "fig-chem-limiting"; b = []
    def h2(x, y): return (f"<circle cx='{x}' cy='{y}' r='11' fill='#ffffff' stroke='{INK}' stroke-width='1.5'/>"
                          f"<circle cx='{x+18}' cy='{y}' r='11' fill='#ffffff' stroke='{INK}' stroke-width='1.5'/>"
                          + text(x, y+4, "H", 11, INK, "middle") + text(x+18, y+4, "H", 11, INK, "middle"))
    def o2(x, y): return (f"<circle cx='{x}' cy='{y}' r='14' fill='#f6d5c8' stroke='{ACCENT2}' stroke-width='1.5'/>"
                          f"<circle cx='{x+24}' cy='{y}' r='14' fill='#f6d5c8' stroke='{ACCENT2}' stroke-width='1.5'/>"
                          + text(x, y+4, "O", 12, INK, "middle") + text(x+24, y+4, "O", 12, INK, "middle"))
    def h2o(x, y): return (f"<circle cx='{x}' cy='{y}' r='14' fill='#f6d5c8' stroke='{ACCENT2}' stroke-width='1.5'/>"
                           f"<circle cx='{x-17}' cy='{y+13}' r='10' fill='#ffffff' stroke='{INK}' stroke-width='1.5'/>"
                           f"<circle cx='{x+17}' cy='{y+13}' r='10' fill='#ffffff' stroke='{INK}' stroke-width='1.5'/>"
                           + text(x, y+4, "O", 12, INK, "middle") + text(x-17, y+17, "H", 10, INK, "middle") + text(x+17, y+17, "H", 10, INK, "middle"))
    b.append(text(20, 28, "2 H₂ + O₂ → 2 H₂O    (mole ratio 2 : 1 : 2)", 15, INK, weight="bold"))
    b.append(f"<rect x='20' y='45' width='270' height='200' rx='10' fill='#f8fafc' stroke='{GRID}'/>")
    b.append(f"<rect x='370' y='45' width='270' height='200' rx='10' fill='#f8fafc' stroke='{GRID}'/>")
    b.append(text(155, 68, "Before: 4 H₂ and 1 O₂", 13, INK, "middle", "bold"))
    for i, (x, y) in enumerate([(60, 105), (150, 105), (60, 160), (150, 160)]): b.append(h2(x, y))
    b.append(o2(225, 205))
    b.append(line(300, 145, 360, 145, INK, 2, f"{fid}-arr"))
    b.append(text(505, 68, "After: 2 H₂O formed, 2 H₂ left", 13, INK, "middle", "bold"))
    b.append(h2o(430, 110)); b.append(h2o(530, 110))
    b.append(h2(420, 195)); b.append(h2(520, 195))
    b.append(text(505, 236, "O₂ is used up: it is the limiting reagent", 12, ACCENT2, "middle", "bold"))
    b.append(text(20, 270, "Each drawn molecule stands for 0.5 mol: 2 mol H₂ (4 g) and 0.5 mol O₂ (16 g)", 12, MUTED))
    b.append(text(20, 288, "give 1 mol H₂O (18 g), with 1 mol H₂ (2 g) left over.", 12, MUTED))
    return fid, svg(fid, 660, 300, "Particle diagram of a limiting-reagent reaction",
        "Left panel shows four hydrogen molecules and one oxygen molecule before reaction. Right panel shows two water molecules and "
        "two unreacted hydrogen molecules after reaction. Oxygen is completely consumed, so it is the limiting reagent. Each drawn "
        "molecule represents 0.5 mol.", "".join(b))

# ------------------------------------------------------------------ Biology
def leader(x1, y1, x2, y2, label, anchor):
    return line(x1, y1, x2, y2, MUTED, 1) + f"<circle cx='{x1:.1f}' cy='{y1:.1f}' r='2.5' fill='{INK}'/>" + text(x2 + (4 if anchor == "start" else -4), y2 + 4, label, 12, INK, anchor)

def animal_cell():
    fid = "fig-bio-animal"; b = []
    b.append(f"<ellipse cx='320' cy='190' rx='200' ry='150' fill='#fbf7ef' stroke='{INK}' stroke-width='2.5'/>")
    b.append(f"<circle cx='300' cy='190' r='58' fill='#eef1f8' stroke='{INK}' stroke-width='1.6'/>")
    b.append(f"<circle cx='300' cy='190' r='52' fill='none' stroke='{INK}' stroke-width='1.2'/>")
    b.append(f"<circle cx='310' cy='182' r='16' fill='#c9d3e6' stroke='{INK}'/>")
    for k in range(5):  # rough ER with ribosome dots
        y = 115 + k*9
        b.append(f"<path d='M350,{y} q12,-6 24,0 t24,0 t24,0' fill='none' stroke='{ACCENT}' stroke-width='1.6'/>")
        for dx in range(352, 422, 10): b.append(f"<circle cx='{dx}' cy='{y-2}' r='1.6' fill='{INK}'/>")
    for k in range(3):  # smooth ER: tubules, no ribosomes
        y = 268 + k*10
        b.append(f"<path d='M330,{y} q14,-8 28,0 t28,0 t28,0' fill='none' stroke='#6f8f3a' stroke-width='1.6'/>")
    for k in range(4):  # Golgi stack
        b.append(f"<path d='M{190+k*0},{250+k*9} q30,-14 60,0' fill='none' stroke='{ACCENT2}' stroke-width='2.2'/>")
    b.append(f"<ellipse cx='430' cy='215' rx='34' ry='16' fill='#f4e1d6' stroke='{INK}' stroke-width='1.5'/>")
    b.append(f"<path d='M404,215 l6,-9 l6,15 l6,-15 l6,15 l6,-15 l6,15 l6,-15 l6,9' fill='none' stroke='{INK}' stroke-width='1'/>")
    b.append(f"<circle cx='200' cy='150' r='13' fill='#e9dff3' stroke='{INK}' stroke-width='1.4'/>")
    b.append(f"<rect x='224' y='290' width='16' height='6' fill='{INK}'/><rect x='246' y='282' width='6' height='16' fill='{INK}'/>")
    for (x, y) in [(170, 200), (180, 214), (420, 280), (440, 268), (260, 110)]: b.append(f"<circle cx='{x}' cy='{y}' r='2' fill='{INK}'/>")
    b.append(leader(305, 175, 560, 70, "Nucleolus", "start"))
    b.append(leader(354, 172, 560, 100, "Nucleus (double-membrane envelope)", "start"))
    b.append(leader(400, 118, 560, 130, "Rough ER (ribosomes on surface)", "start"))
    b.append(leader(462, 214, 560, 190, "Mitochondrion (inner membrane folded into cristae)", "start"))
    b.append(leader(440, 268, 560, 250, "Free ribosome", "start"))
    b.append(leader(400, 288, 560, 290, "Smooth ER (no ribosomes)", "start"))
    b.append(leader(122, 230, 40, 340, "Plasma membrane", "start"))
    b.append(leader(200, 150, 70, 90, "Lysosome", "end"))
    b.append(leader(215, 260, 70, 220, "Golgi apparatus (stacked cisternae)", "end"))
    b.append(leader(240, 292, 70, 300, "Centrioles (perpendicular pair)", "end"))
    inner = "".join(b)
    b = ["<g transform='translate(200,0)'>" + inner + "</g>", text(20, 30, "Generalised animal cell: schematic, not to scale", 14, INK, weight="bold")]
    return fid, svg(fid, 1100, 360, "Labelled schematic of a generalised animal cell",
        "Schematic animal cell, not to scale. Labelled parts: plasma membrane; nucleus with double-membrane envelope and a nucleolus; "
        "rough endoplasmic reticulum with ribosomes; smooth endoplasmic reticulum without ribosomes; Golgi apparatus as stacked "
        "cisternae; mitochondrion with cristae; lysosome; free ribosomes; a pair of centrioles at right angles.", "".join(b))

def prokaryote():
    fid = "fig-bio-prokaryote"; b = []
    b.append(f"<rect x='150' y='90' width='360' height='150' rx='75' fill='#eef4ea' stroke='{INK}' stroke-width='5'/>")
    b.append(f"<rect x='158' y='98' width='344' height='134' rx='67' fill='#f7fbf4' stroke='{ACCENT}' stroke-width='1.6'/>")
    b.append(f"<path d='M260,150 c20,-30 50,20 70,-5 s40,30 60,0 s-30,40 -60,25 s-50,10 -70,-20z' fill='#dfe6f5' stroke='{INK}' stroke-width='1.2'/>")
    b.append(f"<path d='M270,160 q15,-12 30,0 t30,0 t30,0 t30,0' fill='none' stroke='{INK}' stroke-width='1.2'/>")
    b.append(f"<circle cx='440' cy='130' r='11' fill='none' stroke='{ACCENT2}' stroke-width='2'/>")
    for (x, y) in [(200, 130), (215, 200), (240, 120), (420, 200), (455, 185), (230, 175), (400, 115)]:
        b.append(f"<circle cx='{x}' cy='{y}' r='2.6' fill='{INK}'/>")
    b.append(f"<path d='M510,165 c30,-20 50,20 80,0 s50,20 70,0' fill='none' stroke='{INK}' stroke-width='2'/>")
    b.append(leader(330, 150, 330, 40, "Nucleoid (DNA, no nuclear membrane)", "middle" if False else "start"))
    b.append(leader(440, 130, 560, 60, "Plasmid (small circular DNA)", "start"))
    b.append(leader(215, 200, 110, 290, "Ribosomes (70S)", "start"))
    b.append(leader(160, 165, 40, 120, "Plasma membrane", "start"))
    b.append(leader(152, 205, 40, 250, "Cell wall", "start"))
    b.append(leader(600, 160, 600, 230, "Flagellum", "start"))
    b.append(text(20, 30, "Generalised bacterial (prokaryotic) cell: schematic, not to scale", 14, INK, weight="bold"))
    b.append(text(20, 320, "No membrane-bound organelles: no nucleus, mitochondria, ER or Golgi.", 12, MUTED))
    return fid, svg(fid, 830, 335, "Labelled schematic of a generalised bacterial cell",
        "Rod-shaped prokaryotic cell, schematic and not to scale. Labelled parts: cell wall; plasma membrane; nucleoid region "
        "containing DNA without a nuclear membrane; plasmid; 70S ribosomes; flagellum. There are no membrane-bound organelles.", "".join(b))

# ------------------------------------------------------------------ Mathematics
def plot_frame(fid, X, Y, xr, yr, xstep=1, ystep=1):
    b = []
    for xv in range(math.ceil(xr[0]), math.floor(xr[1]) + 1, xstep):
        b.append(line(X(xv), Y(yr[0]), X(xv), Y(yr[1]), GRID, 1))
        if xv != 0: b.append(text(X(xv), Y(0) + 16, str(xv), 11, MUTED, "middle"))
    for yv in range(math.ceil(yr[0]), math.floor(yr[1]) + 1, ystep):
        b.append(line(X(xr[0]), Y(yv), X(xr[1]), Y(yv), GRID, 1))
        if yv != 0: b.append(text(X(0) - 6, Y(yv) + 4, str(yv), 11, MUTED, "end"))
    b.append(line(X(xr[0]), Y(0), X(xr[1]), Y(0), INK, 1.4, f"{fid}-arr")); b.append(line(X(0), Y(yr[0]), X(0), Y(yr[1]), INK, 1.4, f"{fid}-arr"))
    b.append(text(X(xr[1]) - 4, Y(0) - 8, "x", 13, INK, "end", italic=True)); b.append(text(X(0) + 8, Y(yr[1]) + 12, "y", 13, INK, italic=True))
    b.append(text(X(0) - 6, Y(0) + 16, "0", 11, MUTED, "end"))
    return b

def discriminant_cases():
    fid = "fig-math-disc"; s = 50; ox, oy = 90, 300
    X = lambda x: ox + x*s; Y = lambda y: oy - y*s
    b = plot_frame(fid, X, Y, (-1, 5.2), (-1.4, 5.2))
    curves = [(3, ACCENT, "y = x² − 4x + 3   (D = 4 > 0): two real roots, x = 1 and x = 3", None),
              (4, INK, "y = x² − 4x + 4   (D = 0): one repeated root, x = 2", "6 4"),
              (5, ACCENT2, "y = x² − 4x + 5   (D = −4 < 0): no real roots", "2 4")]
    for i, (c, col, lab, dash) in enumerate(curves):
        pts = []
        for k in range(161):
            x = -0.3 + 4.6*k/160; y = x*x - 4*x + c
            if -1.4 <= y <= 5.2: pts.append((X(x), Y(y)))
        b.append(polyline(pts, col, 2.6, dash))
        b.append(line(410, 40 + i*24, 440, 40 + i*24, col, 2.6, None, dash)); b.append(text(448, 44 + i*24, lab, 12, INK))
    for xv in (1, 3): b.append(f"<circle cx='{X(xv):.1f}' cy='{Y(0):.1f}' r='4.5' fill='{ACCENT}'/>")
    b.append(f"<circle cx='{X(2):.1f}' cy='{Y(0):.1f}' r='5' fill='#ffffff' stroke='{INK}' stroke-width='2'/>")
    b.append(text(410, 130, "Real roots are where the graph meets the x-axis.", 12, MUTED))
    b.append(text(410, 148, "Line styles (solid, dashed, dotted) distinguish curves without colour.", 12, MUTED))
    return fid, svg(fid, 900, 380, "How the discriminant decides the number of real roots",
        "Three upward parabolas with the same axis x = 2. y = x squared minus 4x plus 3 crosses the x-axis at 1 and 3 (discriminant 4). "
        "y = x squared minus 4x plus 4 touches the x-axis only at 2 (discriminant 0). y = x squared minus 4x plus 5 stays above the "
        "x-axis (discriminant minus 4), so it has no real roots.", "".join(b))

def vertex_roots():
    fid = "fig-math-vertex"; s = 52; ox, oy = 70, 395
    X = lambda x: ox + x*s; Y = lambda y: oy - y*s
    b = plot_frame(fid, X, Y, (-0.6, 5.6), (-1, 6.6))
    pts = []
    for k in range(201):
        x = -0.2 + 5.4*k/200; y = x*x - 5*x + 6
        if -1 <= y <= 6.6: pts.append((X(x), Y(y)))
    b.append(polyline(pts, ACCENT, 2.8))
    b.append(line(X(2.5), Y(-1), X(2.5), Y(6.5), MUTED, 1.3, None, "6 4")); b.append(text(X(2.5) + 6, Y(6.2), "axis of symmetry x = 5/2", 12, MUTED))
    for xv in (2, 3): b.append(f"<circle cx='{X(xv):.1f}' cy='{Y(0):.1f}' r='5' fill='{ACCENT2}'/>")
    b.append(text(X(2) - 10, Y(0) - 12, "root x = 2", 12, ACCENT2, "end", "bold")); b.append(text(X(3) + 10, Y(0) - 12, "root x = 3", 12, ACCENT2, "start", "bold"))
    b.append(f"<circle cx='{X(2.5):.1f}' cy='{Y(-0.25):.1f}' r='5' fill='{INK}'/>"); b.append(text(X(2.5) + 10, Y(-0.25) + 18, "vertex (5/2, −1/4)", 12, INK, weight="bold"))
    b.append(f"<circle cx='{X(0):.1f}' cy='{Y(6):.1f}' r='5' fill='{INK}'/>"); b.append(text(X(0) + 10, Y(6) + 4, "y-intercept (0, 6)", 12, INK))
    b.append(text(420, 200, "y = x² − 5x + 6 = (x − 2)(x − 3)", 14, INK, weight="bold"))
    b.append(text(420, 222, "Sum of roots = 2 + 3 = 5 = −b/a", 12, MUTED))
    b.append(text(420, 240, "Product of roots = 2 × 3 = 6 = c/a", 12, MUTED))
    return fid, svg(fid, 700, 460, "Graph of y = x squared minus 5x plus 6 with roots and vertex",
        "Upward parabola crossing the x-axis at x = 2 and x = 3, with vertex at (5/2, minus 1/4) on the axis of symmetry x = 5/2 and "
        "y-intercept (0, 6). Sum of roots 5 equals minus b over a; product 6 equals c over a.", "".join(b))

ALL = [projectile_trajectory, projectile_components, mole_map, limiting_reagent, animal_cell, prokaryote, discriminant_cases, vertex_roots]
