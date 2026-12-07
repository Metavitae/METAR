#!/usr/bin/env python3
"""
METAR kit author: writes app/src/main/assets/kits/<id>.json (kit file format v2) from the designs below.
Holes are written here where they are on the finished model; this tool turns them into each part's own
coordinates (what a maker blueprint needs). Units: mm, real size. y up, +z toward the player.
Run:  python3 tools/kitgen.py      (then: gradle :engine:test checks every kit)
"""
import json, math, os

def rx(a):
    c, s = math.cos(math.radians(a)), math.sin(math.radians(a)); return [[1, 0, 0], [0, c, -s], [0, s, c]]
def ry(a):
    c, s = math.cos(math.radians(a)), math.sin(math.radians(a)); return [[c, 0, s], [0, 1, 0], [-s, 0, c]]
def rz(a):
    c, s = math.cos(math.radians(a)), math.sin(math.radians(a)); return [[c, -s, 0], [s, c, 0], [0, 0, 1]]
def mm(a, b): return [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]
def euler(r): return mm(rz(r[2]), mm(ry(r[1]), rx(r[0])))     # x first, then y, then z (as Mat4.euler)
def tmul(m, v): return [sum(m[k][i] * v[k] for k in range(3)) for i in range(3)]   # transpose(m) * v
def rnd(v): return [round(x, 3) + 0.0 for x in v]

class Kit:
    def __init__(s, kid, en, es, family, height):
        s.d = {"id": kid, "version": 2, "units": "mm", "name": {"en": en, "es": es}, "family": family, "parts": 0, "height": height,
               "shapes": {}, "pieces": [], "steps": [], "motion": []}
        s.pl = {}; s.pieces = {}
    def shape(s, key, **kw): s.d["shapes"][key] = kw
    def piece(s, pid, en, es, shape, material, finish, pos, rot=(0, 0, 0), thickness=None):
        p = {"id": pid, "name": {"en": en, "es": es}, "shape": shape, "material": material, "finish": finish, "holes": []}
        if thickness: p["thickness"] = thickness
        s.d["pieces"].append(p); s.pieces[pid] = p; s.pl[pid] = (list(pos), list(rot))
    def hole(s, pid, hid, at, d, fits):
        """a hole given where it is on the finished model"""
        pos, rot = s.pl[pid]; r = euler(rot)
        local = tmul(r, [at[i] - pos[i] for i in range(3)]); ld = tmul(r, d)
        s.pieces[pid]["holes"].append({"id": hid, "at": rnd(local), "dir": rnd(ld), "fits": fits})
    def feat(s, pid, fid, kind, at, **dims):
        """a joining feature (tab / slot / peg / socket / notch), given where it is on the finished model"""
        pos, rot = s.pl[pid]; r = euler(rot)
        f = {"id": fid, "kind": kind, "at": rnd(tmul(r, [at[i] - pos[i] for i in range(3)]))}; f.update(dims)
        s.pieces[pid].setdefault("features", []).append(f)
    def step(s, parts, fixes, view, joints=()):
        st = {"place": [{"part": p, "pos": rnd(s.pl[p][0]), "rot": rnd(s.pl[p][1])} for p in parts], "fix": fixes, "view": view}
        if joints: st["joints"] = list(joints)
        s.d["steps"].append(st)
    def motion(s, **kw): s.d["motion"].append(kw)
    def write(s):
        s.d["parts"] = len(s.d["pieces"])
        out = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "kits", s.d["id"] + ".json")
        with open(out, "w") as f: json.dump(s.d, f, indent=1, ensure_ascii=False)
        print("wrote", os.path.normpath(out), s.d["parts"], "parts")

def screw(fast, *holes): return {"fastener": fast, "holes": list(holes)}
def J(kind, a, b): return {"kind": kind, "a": a, "b": b}
def push(part, slide, joint): return {"push": part, "slide": slide, "joint": joint}
def rect(w, h, cx=0, cy=0, r=0.1): return {"rect": [w, h, r, round(cx, 3), round(cy, 3)]}
def circ(r, cx=0, cy=0): return {"circle": [r, round(cx, 3), round(cy, 3)]}
def ellipse(rx_, ry_, n=64): return [[round(rx_ * math.cos(2 * math.pi * i / n), 3), round(ry_ * math.sin(2 * math.pi * i / n), 3)] for i in range(n)]
UP = [0, 1, 0]; FRONT = [0, 0, 1]
FLAT = (-90, 0, 0)   # a sheet lying on the table: its face looks up

# ================================================================== the kits hold together like real models:
# slots, tabs, notched crossings and press-fit pegs; the only metal fasteners are pins where something turns.

# ------------------------------------------------------------------ 1. Windmill (12 parts)
k = Kit("windmill", "Windmill", "Molino de viento", "real", 132)
# base: one laser-cut sheet; its four side flaps fold down into a plinth; four slots take the tower's feet
F = 42; L = 49
k.shape("base", type="sheet", bevel=0.3,
        outline={"points": [[-F, -L], [F, -L], [F, -F], [L, -F], [L, F], [F, F], [F, L], [-F, L], [-F, F], [-L, F], [-L, -F], [-F, -F]]},
        cutouts=[rect(6.3, 1.7, -16, 0), rect(6.3, 1.7, 16, 0), rect(1.7, 6.3, 0, -16), rect(1.7, 6.3, 0, 16)] + [circ(2.5, x, y) for x in (-33, 33) for y in (-33, 33)],
        folds=[{"a": [F, -F], "b": [-F, -F], "angle": -90}, {"a": [-F, F], "b": [F, F], "angle": -90}, {"a": [F, F], "b": [F, -F], "angle": -90}, {"a": [-F, -F], "b": [-F, F], "angle": -90}])
# tower: two tapered fins that slot together (one notched from the top, one from the bottom) into a cross
def fin(top):
    pts = [[-26, 0], [-19, 0], [-19, -3.5], [-13, -3.5], [-13, 0]]
    if not top: pts += [[-0.85, 0], [-0.85, 46], [0.85, 46], [0.85, 0]]
    pts += [[13, 0], [13, -3.5], [19, -3.5], [19, 0], [26, 0], [15, 92]]
    if top: pts += [[0.85, 92], [0.85, 46], [-0.85, 46], [-0.85, 92]]
    pts += [[-15, 92]]
    win = [rect(8, 18, sx * 11, 16, 1) for sx in (-1, 1)] + [rect(6, 16, sx * 8, 54, 1) for sx in (-1, 1)] + [rect(4, 10, sx * 5.5, 80, 1) for sx in (-1, 1)]
    return dict(type="sheet", bevel=0.25, outline={"points": pts}, cutouts=win)
k.shape("finA", **fin(True)); k.shape("finB", **fin(False))
# rings: discs with a cross cut-out; each slides down the tapering cross until it wedges tight
def ring(Lr, R, hr):
    h = 0.85
    cross = [[Lr, -h], [Lr, h], [h, h], [h, Lr], [-h, Lr], [-h, h], [-Lr, h], [-Lr, -h], [-h, -h], [-h, -Lr], [h, -Lr], [h, -h]]
    return dict(type="sheet", bevel=0.3, outline={"circle": [R]}, cutouts=[{"points": cross}] + [circ(hr[1], hr[0] * math.cos(math.radians(a)), hr[0] * math.sin(math.radians(a))) for a in (45, 135, 225, 315)])
y1 = round((26 - 22.5) * 92 / 11, 2); y2 = round((26 - 17.5) * 92 / 11, 2)
k.shape("ring1", **ring(22.5, 27, (13, 4))); k.shape("ring2", **ring(17.5, 21.5, (10.5, 3)))
k.shape("cap", type="cyl", r=19, r2=5, h=22, seg=64, bevel=0.6)
k.shape("hub", type="cyl", r=12, h=4, seg=64, bevel=0.4)
sail_windows = []
for (x0, x1) in ((-4.6, -0.9), (0.9, 5.0), (6.3, 10.4)):
    y = 22.6
    for r_ in range(6):
        sail_windows.append(rect(round(x1 - x0, 3), 4.9, (x0 + x1) / 2, y + 2.45, 0.35)); y += 4.9 + 1.2
k.shape("sail", type="sheet", bevel=0.25, cutouts=sail_windows,
        outline={"points": [[-2, 8], [2, 8], [2, 12], [2.5, 12], [2.5, 19], [12, 21], [12, 61], [10, 64], [7, 65.5], [-6, 65.5], [-6, 21], [-2.5, 19], [-2.5, 12], [-2, 12]]})
k.shape("nose", type="dome", rx=6, ry=7, rz=6)
k.piece("base", "plinth", "zócalo", "base", "blackened steel", {"type": "brushed", "dir": [1, 0, 0], "axis": [0, 0, 1], "pattern": "cotes"}, (0, 7.25, 0), FLAT, thickness=1.5)
k.piece("finA", "tower fin", "aleta de la torre", "finA", "polished steel", {"type": "brushed", "dir": UP, "axis": [0, 0, 1]}, (0, 8, 0), thickness=1.5)
k.piece("finB", "tower fin", "aleta de la torre", "finB", "polished steel", {"type": "brushed", "dir": UP, "axis": [0, 0, 1]}, (0, 8, 0), (0, 90, 0), thickness=1.5)
k.piece("ring1", "lower ring", "anillo inferior", "ring1", "brass", {"type": "brushed", "circular": True, "axis": [0, 0, 1], "pattern": "sunburst"}, (0, 8 + y1, 0), FLAT, thickness=1.5)
k.piece("ring2", "upper ring", "anillo superior", "ring2", "brass", {"type": "brushed", "circular": True, "axis": [0, 0, 1], "pattern": "sunburst"}, (0, 8 + y2, 0), FLAT, thickness=1.5)
k.piece("cap", "cap", "caperuza", "cap", "rose copper", {"type": "mirror"}, (0, 100, 0))
k.piece("hub", "hub", "maza", "hub", "brass", {"type": "brushed", "circular": True, "axis": UP, "pattern": "sunburst"}, (0, 111, 24), (90, 0, 0))
for i in range(4):
    k.piece(f"sail{i+1}", "sail", "aspa", "sail", "polished steel", {"type": "brushed", "dir": [0, 1, 0], "axis": [0, 0, 1]}, (0, 111, 26), (0, 0, 90 * i), thickness=1)
k.piece("nose", "nose", "nariz", "nose", "brass", {"type": "mirror"}, (0, 111, 28), (90, 0, 0))
for n, (fid, at) in enumerate((("finA", (-16, 6.25, 0)), ("finA", (16, 6.25, 0)), ("finB", (0, 6.25, 16)), ("finB", (0, 6.25, -16)))):
    k.feat(fid, f"t{n % 2 + 1}", "tab", at, w=6, t=1.5)
k.feat("base", "s1", "slot", (-16, 7.25, 0), len=6.3, w=1.7); k.feat("base", "s2", "slot", (16, 7.25, 0), len=6.3, w=1.7)
k.feat("base", "s3", "slot", (0, 7.25, 16), len=6.3, w=1.7); k.feat("base", "s4", "slot", (0, 7.25, -16), len=6.3, w=1.7)
k.feat("finA", "n", "notch", (0, 77, 0), w=1.7); k.feat("finB", "n", "notch", (0, 31, 0), w=1.7)
k.feat("finB", "top", "tab", (0, 99, 0), w=30, t=1.5); k.feat("cap", "x", "slot", (0, 100, 0), len=30.3, w=1.7)
k.feat("ring1", "x", "notch", (0, 8 + y1, 0), w=1.7); k.feat("ring2", "x", "notch", (0, 8 + y2, 0), w=1.7)
for i, (dx, dy) in enumerate(((0, 1), (-1, 0), (0, -1), (1, 0))):
    k.feat(f"sail{i+1}", "tab", "tab", (dx * 10, 111 + dy * 10, 26), w=4, t=1)
    k.feat("hub", f"s{i+1}", "slot", (dx * 10, 111 + dy * 10, 26), len=4.3, w=1.2)
k.feat("hub", "boss", "peg", (0, 111, 28), d=4); k.feat("nose", "socket", "socket", (0, 111, 28), d=4.05)
k.hole("hub", "c", (0, 111, 28), FRONT, "pin1.5"); k.hole("cap", "s", (0, 111, 12), FRONT, "pin1.5")
k.step(["base", "finA", "finB"], [], [25, 35], joints=[J("slot", "finA.t1", "base.s1"), J("slot", "finA.t2", "base.s2"), J("slot", "finB.t1", "base.s3"), J("slot", "finB.t2", "base.s4"), J("cross", "finA.n", "finB.n")])
k.step(["ring1", "ring2"], [push("ring1", [0, -24, 0], J("slide", "ring1.x", "finA")), push("ring2", [0, -24, 0], J("slide", "ring2.x", "finB"))], [30, 30])
k.step(["cap"], [], [25, 25], joints=[J("slot", "finB.top", "cap.x")])
k.step(["hub"], [screw("pin1.5x16-ISO2341", "hub.c", "cap.s")], [35, 15])
k.step(["sail1", "sail2", "sail3", "sail4"], [], [20, 10], joints=[J("slot", f"sail{i+1}.tab", f"hub.s{i+1}") for i in range(4)])
k.step(["nose"], [push("nose", [0, 0, -10], J("peg", "hub.boss", "nose.socket"))], [25, 10])
k.motion(type="spin", parts=["hub", "sail1", "sail2", "sail3", "sail4", "nose"], pivot=[0, 111, 0], axis=[0, 0, 1], speed=60)
k.write()

# ------------------------------------------------------------------ 2. Ladybug (10 parts)
k = Kit("ladybug", "Ladybug", "Mariquita", "insects", 36)
# chassis: one laser-cut sheet; its six legs fold down 45° along two bend lines, so the bug stands on its own
cs = [[-14, -30], [14, -30], [22, -24]]
for c in (-20, -2, 16): cs += [[22, c - 2], [40, c - 2], [40, c + 2], [22, c + 2]]
cs += [[22, 24], [14, 30], [-14, 30], [-22, 24]]
for c in (16, -2, -20): cs += [[-22, c + 2], [-40, c + 2], [-40, c - 2], [-22, c - 2]]
cs += [[-22, -24]]
k.shape("chassis", type="sheet", bevel=0.25, outline={"points": cs},
        cutouts=[circ(1.525, -12, 0), circ(1.525, 12, 0), rect(6.3, 1.2, -8, 27), rect(6.3, 1.2, 8, 27)] + [circ(2.5, x, y) for x in (-12, 12) for y in (-14, 14)],
        folds=[{"a": [23, 50], "b": [23, -50], "angle": -45}, {"a": [-23, -50], "b": [-23, 50], "angle": -45}])
bh = [[-16, 0], [-11, 0], [-11, -1], [-5, -1], [-5, 0], [5, 0], [5, -1], [11, -1], [11, 0], [16, 0]] + \
     [[round(16 * math.cos(math.radians(a)), 3), round(11 * math.sin(math.radians(a)), 3)] for a in range(10, 180, 10)]
k.shape("bulkhead", type="sheet", bevel=0.2, outline={"points": bh}, cutouts=[circ(1.525, 0, 5)])
k.shape("body", type="dome", rx=24, ry=12, rz=30)
k.shape("head", type="dome", rx=14, ry=10, rz=11)
k.shape("caseL", type="dome", rx=29, ry=18, rz=34, side=-1)
k.shape("caseR", type="dome", rx=29, ry=18, rz=34, side=1)
k.shape("eye", type="ball", r=2.2)
k.shape("antenna", type="rod", r=0.8, h=20, tip=1.6)
Y = 13.5
k.piece("chassis", "chassis", "chasis", "chassis", "blackened steel", {"type": "mirror"}, (0, Y - 0.5, 0), FLAT, thickness=1)
k.piece("bulkhead", "collar plate", "placa del cuello", "bulkhead", "brass", {"type": "brushed", "circular": True, "axis": [0, 0, 1], "pattern": "perlage"}, (0, Y, 27), thickness=1)
k.piece("body", "body", "cuerpo", "body", "blackened steel", {"type": "mirror"}, (0, Y, 0))
k.piece("head", "head", "cabeza", "head", "blackened steel", {"type": "mirror"}, (0, Y, 33))
for side, sx in (("L", -1), ("R", 1)):
    k.piece("eye" + side, "eye", "ojo", "eye", "steel", {"type": "enamel", "colour": "#F2EEE4"}, (sx * 5, 18, 42))
for side, nm_en, nm_es in (("L", "left wing case", "élitro izquierdo"), ("R", "right wing case", "élitro derecho")):
    k.piece("case" + side, nm_en, nm_es, "case" + side, "steel", {"type": "enamel", "colour": "#9E1B22", "second": "#121212", "pattern": "spots", "axis": UP}, (0, Y, -2))
def ant_dir(sx):
    r = euler((60, 0, -25 * sx)); return [r[i][1] for i in range(3)]
for side, sx in (("L", -1), ("R", 1)):
    k.piece("ant" + side, "antenna", "antena", "antenna", "brass", {"type": "mirror"}, (sx * 4, 22, 38), (60, 0, -25 * sx))
k.feat("bulkhead", "t1", "tab", (-8, Y - 0.5, 27), w=6, t=1); k.feat("bulkhead", "t2", "tab", (8, Y - 0.5, 27), w=6, t=1)
k.feat("chassis", "s1", "slot", (-8, Y - 0.5, 27), len=6.3, w=1.2); k.feat("chassis", "s2", "slot", (8, Y - 0.5, 27), len=6.3, w=1.2)
k.feat("body", "p1", "peg", (-12, Y, 0), d=3); k.feat("body", "p2", "peg", (12, Y, 0), d=3)
k.feat("chassis", "h1", "socket", (-12, Y - 0.5, 0), d=3.05); k.feat("chassis", "h2", "socket", (12, Y - 0.5, 0), d=3.05)
k.feat("head", "peg", "peg", (0, Y + 5, 27), d=3); k.feat("bulkhead", "socket", "socket", (0, Y + 5, 27), d=3.05)
for side, sx in (("L", -1), ("R", 1)):
    k.feat("eye" + side, "peg", "peg", (sx * 5, 18, 41), d=1.5); k.feat("head", "e" + side, "socket", (sx * 5, 18, 41), d=1.55)
    k.feat("ant" + side, "peg", "peg", (sx * 4, 22, 38), d=1.6); k.feat("head", "a" + side, "socket", (sx * 4, 22, 38), d=1.65)
k.hole("caseL", "p", (0, 23.7, 26), UP, "pin1"); k.hole("caseR", "p", (0, 23.7, 26), UP, "pin1"); k.hole("body", "p", (0, 20.5, 26), UP, "pin1")
k.step(["chassis", "bulkhead"], [], [30, 40], joints=[J("slot", "bulkhead.t1", "chassis.s1"), J("slot", "bulkhead.t2", "chassis.s2")])
k.step(["body"], [push("body", [0, -10, 0], J("peg", "body.p1", "chassis.h1"))], [-30, 35], joints=[J("peg", "body.p2", "chassis.h2")])
k.step(["head"], [push("head", [0, 0, -8], J("peg", "head.peg", "bulkhead.socket"))], [35, 25])
k.step(["eyeL", "eyeR"], [push("eyeL", [5, 0, -5], J("peg", "eyeL.peg", "head.eL")), push("eyeR", [-5, 0, -5], J("peg", "eyeR.peg", "head.eR"))], [30, 15])
k.step(["caseL", "caseR"], [screw("pin1x8-ISO2341", "caseL.p", "caseR.p", "body.p")], [-30, 45])
k.step(["antL", "antR"], [push("ant" + s_, [round(-8 * v, 3) for v in ant_dir(sx)], J("peg", f"ant{s_}.peg", "head.a" + s_)) for s_, sx in (("L", -1), ("R", 1))], [40, 20])
k.motion(type="swing", parts=["caseL"], pivot=[-2, Y + 18, 0], axis=[0, 0, 1], angle=-55, period=3.5)
k.motion(type="swing", parts=["caseR"], pivot=[2, Y + 18, 0], axis=[0, 0, 1], angle=55, period=3.5)
k.write()

# ------------------------------------------------------------------ 3. Lighthouse (12 parts)
k = Kit("lighthouse", "Lighthouse", "Faro", "structures", 168)
k.shape("rock", type="cyl", r=46, r2=40, h=12, seg=10, bevel=1.0)
k.shape("lower", type="cyl", r=27, r2=22, h=56, seg=64, bevel=0.6, flange_r=31, flange_h=2)
k.shape("band", type="cyl", r=24, h=8, seg=64, inner=22.05, bevel=0.5)
k.shape("upper", type="cyl", r=22, r2=17, h=50, seg=64, bevel=0.6)
k.shape("deck", type="sheet", outline={"circle": [26]}, bevel=0.5,
        cutouts=[circ(1.5, 20.5 * math.cos(2 * math.pi * i / 18), 20.5 * math.sin(2 * math.pi * i / 18)) for i in range(18)] + [circ(6.025), rect(3.3, 1.2, 0, 24.3)])
k.shape("rail", type="cyl", r=25, h=7, seg=64, inner=24)
k.shape("lantern", type="cyl", r=13, h=22, seg=64, inner=12)
k.shape("lamp", type="box", w=18, h=7, d=7)
k.shape("roof", type="cyl", r=16, r2=0, h=15, seg=64)
k.shape("vane", type="sheet", bevel=0.2, outline={"points": [[-14, -0.8], [-1, -0.8], [-1, -6], [1, -6], [1, -0.8], [12, -0.8], [12, -4], [18, 0], [12, 4], [12, 0.8],
        [-8, 0.8], [-8, 5], [-14, 5], [-11, 0.8], [-11, -0.8], [-14, -5], [-8, -5], [-8, -0.8]]})
k.shape("door", type="sheet", bevel=0.25, outline={"points": [[-6, 0], [-4, 0], [-4, -2], [4, -2], [4, 0], [6, 0], [6, 13], [4, 17], [0, 19], [-4, 17], [-6, 13]]}, cutouts=[circ(2, 0, 13)])
k.shape("window", type="sheet", bevel=0.25, outline={"points": [[-4, 0], [-3, 0], [-3, -1.5], [-1, -1.5], [-1, 0], [1, 0], [1, -1.5], [3, -1.5], [3, 0], [4, 0], [4, 9], [0, 12], [-4, 9]]},
        cutouts=[rect(2.9, 3.3, cx, cy, 0.3) for cx in (-1.85, 1.85) for cy in (2.3, 6.4)])
k.piece("rock", "rock base", "base de roca", "rock", "gunmetal", {"type": "satin"}, (0, 0, 0))
k.piece("lower", "lower tower", "torre inferior", "lower", "polished steel", {"type": "mirror"}, (0, 12, 0))
k.piece("band", "coupling collar", "collarín de unión", "band", "brass", {"type": "mirror"}, (0, 64, 0))
k.piece("upper", "upper tower", "torre superior", "upper", "polished steel", {"type": "mirror"}, (0, 68, 0))
k.piece("deck", "gallery deck", "balcón", "deck", "brass", {"type": "brushed", "circular": True, "axis": [0, 0, 1], "pattern": "sunburst"}, (0, 119, 0), FLAT, thickness=2)
k.piece("rail", "railing", "barandilla", "rail", "brass", {"type": "mirror"}, (0, 120, 0), (0, 15, 0))
k.piece("lantern", "lantern room", "linterna", "lantern", "crystal", {"type": "mirror"}, (0, 120, 0))
k.piece("lamp", "lamp", "lámpara", "lamp", "brass", {"type": "mirror"}, (0, 128, 0))
k.piece("roof", "roof", "cúpula", "roof", "rose copper", {"type": "mirror"}, (0, 142, 0))
k.piece("vane", "weather vane", "veleta", "vane", "brass", {"type": "mirror"}, (0, 163, 0), thickness=0.8)
k.piece("door", "door", "puerta", "door", "rose copper", {"type": "brushed", "dir": UP, "axis": [0, 0, 1]}, (-6, 14, 33.5), (0, -90, 0), thickness=1)
k.piece("window", "window", "ventana", "window", "rose copper", {"type": "brushed", "dir": UP, "axis": [0, 0, 1]}, (0, 88, 20.1), thickness=1)
k.feat("lower", "l1", "peg", (-20, 12, 0), d=4); k.feat("lower", "l2", "peg", (20, 12, 0), d=4)
k.feat("rock", "r1", "socket", (-20, 12, 0), d=4.05); k.feat("rock", "r2", "socket", (20, 12, 0), d=4.05)
k.feat("lower", "top", "peg", (0, 66, 0), d=44.0); k.feat("band", "lo", "socket", (0, 66, 0), d=44.1)
k.feat("upper", "bot", "peg", (0, 70, 0), d=44.0); k.feat("band", "hi", "socket", (0, 70, 0), d=44.1)
k.feat("upper", "top", "peg", (0, 119, 0), d=12); k.feat("deck", "c", "socket", (0, 119, 0), d=12.05)
k.feat("rail", "lug", "tab", (0, 120, -24.3), w=3, t=1); k.feat("deck", "bay", "slot", (0, 119, -24.3), len=3.3, w=1.2)
k.feat("lantern", "foot", "peg", (0, 120, 0), d=26); k.feat("deck", "groove", "socket", (0, 120, 0), d=26.1)
k.feat("lantern", "top", "socket", (0, 142, 0), d=24.05); k.feat("roof", "sp", "peg", (0, 142, 0), d=24)
k.feat("door", "tab", "tab", (0, 13, 27.5), w=8, t=1); k.feat("lower", "ds", "slot", (0, 13, 27), len=8.3, w=1.2)
k.feat("window", "t1", "tab", (-2, 87.3, 20.1), w=2, t=1); k.feat("upper", "w1", "slot", (-2, 87.3, 20), len=2.3, w=1.2)
k.feat("window", "t2", "tab", (2, 87.3, 20.1), w=2, t=1); k.feat("upper", "w2", "slot", (2, 87.3, 20), len=2.3, w=1.2)
k.hole("lamp", "p", (0, 135, 0), UP, "pin1.5"); k.hole("upper", "c", (0, 120, 0), UP, "pin1.5")
k.hole("vane", "p", (0, 159.5, 0.4), FRONT, "pin1"); k.hole("roof", "a", (0, 157, 0), FRONT, "pin1")
k.step(["rock", "lower"], [push("lower", [0, -10, 0], J("peg", "lower.l1", "rock.r1"))], [25, 35], joints=[J("peg", "lower.l2", "rock.r2")])
k.step(["band", "upper"], [push("band", [0, -14, 0], J("peg", "lower.top", "band.lo"))], [25, 20], joints=[J("peg", "upper.bot", "band.hi")])
k.step(["deck", "rail"], [{"tab": "rail", "hinge": [0, 120, 0], "axis": [0, 1, 0], "angle": -15, "joint": J("slot", "rail.lug", "deck.bay")}], [30, 40], joints=[J("peg", "upper.top", "deck.c")])
k.step(["lantern", "lamp"], [screw("pin1.5x16-ISO2341", "lamp.p", "upper.c")], [30, 30], joints=[J("peg", "lantern.foot", "deck.groove")])
k.step(["roof", "vane"], [push("roof", [0, -8, 0], J("peg", "roof.sp", "lantern.top")), screw("pin1x8-ISO2341", "vane.p", "roof.a")], [25, 15])
k.step(["door", "window"], [{"tab": "door", "hinge": [-6, 14, 27.5], "axis": [0, 1, 0], "angle": 90, "joint": J("slot", "door.tab", "lower.ds")}], [15, 10],
       joints=[J("slot", "window.t1", "upper.w1"), J("slot", "window.t2", "upper.w2")])
k.motion(type="spin", parts=["lamp"], pivot=[0, 0, 0], axis=[0, 1, 0], speed=72)
k.motion(type="spin", parts=["vane"], pivot=[0, 0, 0], axis=[0, 1, 0], speed=12)
k.write()

# ------------------------------------------------------------------ 4. Skylark, a vintage high-wing monoplane (27 parts)
# built like a real flying-model airframe: two side panels held apart by slotted formers; a wing of eight ribs slotted
# across a main spar, a leading-edge dowel threaded through every rib nose and a trailing-edge strip the rib tails tab into;
# a tailplane that slides through both sides with the fin tabbed into it; one folded undercarriage sheet; wheels and
# propeller on pins (the only metal fasteners: things that turn).
k = Kit("skylark", "Skylark", "Alondra", "flight", 71)
def top(x): return 54 + (x - 60) * 0.025
def bot(x): return 26 + (60 - x) * 14 / 160
FORMERS = [("firewall", 58), ("f2", 35), ("f3", 0), ("f4", -30), ("tailpost", -60)]
SPAR_X = 20; RIBS = [-100, -72, -44, -16, 16, 44, 72, 100]
# sides (twins)
sp = [[-100, bot(-100)], [32, round(bot(32), 3)], [32, round(bot(35) - 1.5, 3)], [38, round(bot(35) - 1.5, 3)], [38, round(bot(38), 3)], [60, bot(60)], [60, top(60)],
      [SPAR_X + 0.85, round(top(SPAR_X + 0.85), 3)], [SPAR_X + 0.85, round(top(SPAR_X) - 3, 3)], [SPAR_X - 0.85, round(top(SPAR_X) - 3, 3)], [SPAR_X - 0.85, round(top(SPAR_X - 0.85), 3)],
      [-100, top(-100)]]
side_cuts = [rect(1.7, 6.3, x, (top(x) + bot(x)) / 2) for _, x in FORMERS] + [rect(28.3, 1.2, -83, 44)] + \
            [circ(3, x, (top(x) + bot(x)) / 2) for x in (47, 17, -15, -45)]
k.shape("side", type="sheet", bevel=0.25, outline={"points": [[round(a, 3), round(b, 3)] for a, b in sp]}, cutouts=side_cuts)
for name, x in FORMERS:
    b, t_ = bot(x), top(x); m = (b + t_) / 2; h = 11.25
    pts = [[-h, b], [h, b], [h, m - 3], [h + 1.5, m - 3], [h + 1.5, m + 3], [h, m + 3], [h, t_], [-h, t_], [-h, m + 3], [-h - 1.5, m + 3], [-h - 1.5, m - 3], [-h, m - 3]]
    if name == "tailpost": pts = [[-h, b], [-2, b], [-2, 0.6], [2, 0.6], [2, b]] + pts[1:]
    cuts = [circ(3.025, 0, m)] if name == "firewall" else [circ(min((t_ - b) / 2 - 3.5, 7), 0, m)]
    k.shape(name, type="sheet", bevel=0.25, outline={"points": [[round(a, 3), round(c, 3)] for a, c in pts]}, cutouts=cuts)
# spar
spar = [[-115, 50], [-12.85, 50], [-12.85, 53], [-11.15, 53], [-11.15, 50], [11.15, 50], [11.15, 53], [12.85, 53], [12.85, 50], [115, 50], [115, 57]]
for z in sorted(RIBS, reverse=True): spar += [[z + 0.6, 57], [z + 0.6, 53.5], [z - 0.6, 53.5], [z - 0.6, 57]]
spar += [[-115, 57]]
k.shape("spar", type="sheet", bevel=0.2, outline={"points": spar}, cutouts=[rect(10, 2.2, x, 54.6, 1) for x in (-86, -58, -30, 30, 58, 86)])
# rib: thick, flat-bottomed airfoil, chord 50 (LE x=35, TE x=-15)
def yt(u): return 45 * (0.2969 * math.sqrt(max(u, 0)) - 0.126 * u - 0.3516 * u * u + 0.2843 * u ** 3 - 0.1015 * u ** 4)
def up(x): return 50.5 + 1.6 * yt((35 - x) / 50)
def lo(x): return 50.5 - 0.4 * yt((35 - x) / 50)
rib = [[-15, round(lo(-15), 3)], [-12, round(lo(-12), 3)], [-12, 48.5], [-9, 48.5], [-9, round(lo(-9), 3)]]
for x in [-4, 2, 8, 14, 19.15]: rib.append([x, round(lo(x), 3)])
rib += [[19.15, 53.5], [20.85, 53.5], [20.85, round(lo(20.85), 3)]]
for x in [25, 29, 32, 34, 35]: rib.append([x, round(lo(x), 3)])
for x in [34.6, 34, 33, 31, 28, 24, 19, 13, 7, 1, -5, -10, -13.5]: rib.append([x, round(up(x), 3)])
k.shape("rib", type="sheet", bevel=0.15, outline={"points": rib}, cutouts=[circ(2.025, 32, 52), circ(2, 8, 52.5), circ(1.4, -3, 51.9)])
k.shape("dowel", type="cyl", r=2, h=230, seg=24)
k.shape("te", type="sheet", bevel=0.2, outline={"rect": [9, 230, 1, -10.5, 0]}, cutouts=[rect(3.3, 1.2, -10.5, -z) for z in RIBS])
k.shape("stab", type="sheet", bevel=0.2, outline={"points": [[-97, -45], [-80, -45], [-69, -14], [-69, 14], [-80, 45], [-97, 45]]}, cutouts=[rect(10.3, 1.2, -87, 0)])
k.shape("fin", type="sheet", bevel=0.2, outline={"points": [[-97, 0], [-92, 0], [-92, -1], [-82, -1], [-82, 0], [-75, 0], [-80, 14], [-88, 24], [-95, 26], [-97, 22]]}, cutouts=[circ(2.2, -89, 14)])
gy = bot(35) - 0.75
k.shape("gear", type="sheet", bevel=0.2, outline={"rect": [10, 65, 2]}, cutouts=[rect(6.3, 1.7, 0, 12), rect(6.3, 1.7, 0, -12)],
        folds=[{"a": [-10, 14], "b": [10, 14], "angle": -70}, {"a": [10, -14], "b": [-10, -14], "angle": -70}])
k.shape("wheel", type="cyl", r=11, h=5, seg=64, bevel=1.2)
k.shape("engine", type="cyl", r=12, h=10, seg=9, bevel=0.6)
k.shape("cowl", type="cyl", r=15, h=13, seg=64, inner=12.05, bevel=0.5)
k.shape("prop", type="sheet", bevel=0.4, outline={"points": [[-3, -35], [3, -35], [5, -6], [6, 0], [5, 6], [3, 35], [-3, 35], [-5, 6], [-6, 0], [-5, -6]]})
k.shape("spinner", type="dome", rx=7, ry=9, rz=7)
ST = (0, 0, 0); YZ = (0, 90, 0); NOSE = (0, 0, -90)
steel = {"type": "brushed", "dir": [1, 0, 0], "axis": [0, 0, 1]}
k.piece("sideL", "side panel", "panel lateral", "side", "polished steel", steel, (0, 0, -12), ST, thickness=1.5)
k.piece("sideR", "side panel", "panel lateral", "side", "polished steel", steel, (0, 0, 12), ST, thickness=1.5)
for name, x in FORMERS:
    en, es = {"firewall": ("firewall", "cortafuegos"), "tailpost": ("tail post", "poste de cola")}.get(name, ("former", "cuaderna"))
    k.piece(name, en, es, name, "brass", {"type": "brushed", "circular": True, "axis": [0, 0, 1], "pattern": "perlage"}, (x, 0, 0), YZ, thickness=1.5)
k.piece("spar", "main spar", "larguero", "spar", "blackened steel", {"type": "brushed", "dir": [1, 0, 0], "axis": [0, 0, 1]}, (SPAR_X, 0, 0), YZ, thickness=1.5)
for i, z in enumerate(RIBS):
    k.piece(f"rib{i+1}", "wing rib", "costilla", "rib", "polished steel", {"type": "brushed", "dir": [1, 0, 0], "axis": [0, 0, 1]}, (0, 0, z), ST, thickness=1)
k.piece("dowel", "leading edge", "borde de ataque", "dowel", "brass", {"type": "mirror"}, (32, 52, -115), (90, 0, 0))
k.piece("te", "trailing edge", "borde de salida", "te", "blackened steel", {"type": "brushed", "dir": [0, 1, 0], "axis": [0, 0, 1]}, (0, 49.25, 0), FLAT, thickness=1.5)
k.piece("stab", "tailplane", "estabilizador", "stab", "rose copper", {"type": "brushed", "dir": [1, 0, 0], "axis": [0, 0, 1]}, (0, 44, 0), FLAT, thickness=1)
k.piece("fin", "fin", "deriva", "fin", "rose copper", {"type": "brushed", "dir": [1, 0, 0], "axis": [0, 0, 1]}, (0, 44.5, 0), ST, thickness=1)
k.piece("gear", "undercarriage", "tren de aterrizaje", "gear", "blued steel", {"type": "mirror"}, (35, gy, 0), FLAT, thickness=1.5)
k.piece("wheelL", "wheel", "rueda", "wheel", "gunmetal", {"type": "satin"}, (35, 11.94, -26), (90, 0, 0))
k.piece("wheelR", "wheel", "rueda", "wheel", "gunmetal", {"type": "satin"}, (35, 11.94, 21), (90, 0, 0))
k.piece("engine", "engine", "motor", "engine", "gunmetal", {"type": "brushed", "circular": True, "axis": UP, "pattern": "sunburst"}, (59, 40, 0), NOSE)
k.piece("cowl", "cowling", "capó", "cowl", "brass", {"type": "mirror"}, (60, 40, 0), NOSE)
k.piece("prop", "propeller", "hélice", "prop", "rose copper", {"type": "mirror"}, (74, 40, 0), YZ, thickness=2)
k.piece("spinner", "spinner", "cono de hélice", "spinner", "brass", {"type": "mirror"}, (75, 40, 0), NOSE)
# features
for s_, zs in (("L", -12), ("R", 12)):
    for name, x in FORMERS:
        m = (top(x) + bot(x)) / 2
        k.feat("side" + s_, name, "slot", (x, m, zs), len=6.3, w=1.7)
        k.feat(name, "t" + s_, "tab", (x, m, zs), w=6, t=1.5)
    k.feat("side" + s_, "g", "tab", (35, bot(35) - 0.75, zs), w=6, t=1.5); k.feat("gear", "s" + s_, "slot", (35, gy, zs), len=6.3, w=1.7)
    k.feat("side" + s_, "n", "notch", (SPAR_X, top(SPAR_X) - 1.5, zs), w=1.7); k.feat("spar", "n" + s_, "notch", (SPAR_X, 51.5, zs), w=1.7)
    k.feat("side" + s_, "ts", "slot", (-83, 44, zs), len=28.3, w=1.2); k.feat("stab", "t" + s_, "tab", (-83, 44, zs), w=28, t=1)
for i, z in enumerate(RIBS):
    k.feat(f"rib{i+1}", "n", "notch", (SPAR_X, 51.7, z), w=1.7); k.feat("spar", f"r{i+1}", "notch", (SPAR_X, 55.2, z), w=1.2)
    k.feat(f"rib{i+1}", "le", "socket", (32, 52, z), d=4.05); k.feat("dowel", f"p{i+1}", "peg", (32, 52, z), d=4)
    k.feat(f"rib{i+1}", "tail", "tab", (-10.5, 49.2, z), w=3, t=1); k.feat("te", f"s{i+1}", "slot", (-10.5, 49.25, z), len=3.3, w=1.2)
k.feat("fin", "tab", "tab", (-87, 44, 0), w=10, t=1); k.feat("stab", "fs", "slot", (-87, 44, 0), len=10.3, w=1.2)
k.feat("engine", "peg", "peg", (58.75, 40, 0), d=6); k.feat("firewall", "socket", "socket", (58.75, 40, 0), d=6.05)
k.feat("engine", "rim", "peg", (65, 40, 0), d=24); k.feat("cowl", "bore", "socket", (65, 40, 0), d=24.1)
k.feat("prop", "boss", "peg", (75, 40, 0), d=5); k.feat("spinner", "socket", "socket", (75, 40, 0), d=5.05)
k.hole("wheelL", "c", (35, 11.94, -26), [0, 0, -1], "pin1.5"); k.hole("gear", "aL", (35, 11.94, -19.64), [0, 0, -1], "pin1.5")
k.hole("wheelR", "c", (35, 11.94, 26), FRONT, "pin1.5"); k.hole("gear", "aR", (35, 11.94, 19.64), FRONT, "pin1.5")
k.hole("prop", "c", (75, 40, 0), [1, 0, 0], "pin1.5"); k.hole("engine", "c", (69, 40, 0), [1, 0, 0], "pin1.5")
fn = [n for n, _ in FORMERS]
k.step(["sideL"] + fn, [], [-35, 40], joints=[J("slot", f"{n}.tL", f"sideL.{n}") for n in fn])
k.step(["sideR"], [], [35, 40], joints=[J("slot", f"{n}.tR", f"sideR.{n}") for n in fn])
k.step(["gear"], [], [30, -10], joints=[J("slot", "sideL.g", "gear.sL"), J("slot", "sideR.g", "gear.sR")])
k.step(["wheelL", "wheelR"], [screw("pin1.5x10-ISO2341", "wheelL.c", "gear.aL"), screw("pin1.5x10-ISO2341", "wheelR.c", "gear.aR")], [30, 10])
k.step(["stab", "fin"], [push("stab", [0, 0, -70], J("slot", "stab.tL", "sideL.ts"))], [-40, 25], joints=[J("slot", "stab.tR", "sideR.ts"), J("slot", "fin.tab", "stab.fs")])
k.step(["spar"], [], [25, 35], joints=[J("cross", "spar.nL", "sideL.n"), J("cross", "spar.nR", "sideR.n")])
k.step([f"rib{i+1}" for i in range(8)], [], [25, 45], joints=[J("cross", f"rib{i+1}.n", f"spar.r{i+1}") for i in range(8)])
k.step(["dowel", "te"], [push("dowel", [0, 0, 60], J("peg", "dowel.p1", "rib1.le"))], [30, 40],
       joints=[J("peg", f"dowel.p{i+1}", f"rib{i+1}.le") for i in range(1, 8)] + [J("slot", f"rib{i+1}.tail", f"te.s{i+1}") for i in range(8)])
k.step(["engine", "cowl"], [push("engine", [-8, 0, 0], J("peg", "engine.peg", "firewall.socket")), push("cowl", [-12, 0, 0], J("peg", "engine.rim", "cowl.bore"))], [40, 15])
k.step(["prop", "spinner"], [screw("pin1.5x16-ISO2341", "prop.c", "engine.c"), push("spinner", [-8, 0, 0], J("peg", "prop.boss", "spinner.socket"))], [45, 10])
k.motion(type="spin", parts=["prop", "spinner"], pivot=[0, 40, 0], axis=[1, 0, 0], speed=540)
k.motion(type="spin", parts=["wheelL", "wheelR"], pivot=[35, 11.94, 0], axis=[0, 0, 1], speed=-90)
k.write()
