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
    def step(s, parts, fixes, view):
        s.d["steps"].append({"place": [{"part": p, "pos": rnd(s.pl[p][0]), "rot": rnd(s.pl[p][1])} for p in parts], "fix": fixes, "view": view})
    def motion(s, **kw): s.d["motion"].append(kw)
    def write(s):
        s.d["parts"] = len(s.d["pieces"])
        out = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "kits", s.d["id"] + ".json")
        with open(out, "w") as f: json.dump(s.d, f, indent=1, ensure_ascii=False)
        print("wrote", os.path.normpath(out), s.d["parts"], "parts")

def screw(fast, *holes): return {"fastener": fast, "holes": list(holes)}
def ellipse(rx_, ry_, n=64): return [[round(rx_ * math.cos(2 * math.pi * i / n), 3), round(ry_ * math.sin(2 * math.pi * i / n), 3)] for i in range(n)]
UP = [0, 1, 0]; FRONT = [0, 0, 1]
FLAT = (-90, 0, 0)   # a sheet lying on the table: its face looks up

# ------------------------------------------------------------------ 1. Windmill (8 parts)
k = Kit("windmill", "Windmill", "Molino de viento", "real", 171)
k.shape("base", type="sheet", outline={"rect": [84, 84, 6]}, cutouts=[{"circle": [2.2, x, y]} for x in (-35, 35) for y in (-35, 35)], bevel=0.8)
k.shape("tower", type="cyl", r=26, r2=17, h=90, seg=8, bevel=0.8, flange_r=33, flange_h=2.5)
k.shape("cap", type="cyl", r=22, r2=4, h=24, seg=64, bevel=0.6)
k.shape("hub", type="sheet", outline={"circle": [13]}, cutouts=[{"circle": [1.6, round(7.2 * math.cos(math.radians(a)), 3), round(7.2 * math.sin(math.radians(a)), 3)]} for a in (45, 135, 225, 315)], bevel=0.4)
# a sail: the whip (stem) and an openwork lattice blade, as a laser would cut it
sail_windows = []
for (x0, x1) in ((-4.6, -0.9), (0.9, 5.0), (6.3, 10.4)):
    y = 22.6
    for r in range(6):
        sail_windows.append({"rect": [round(x1 - x0, 3), 4.9, 0.35, round((x0 + x1) / 2, 3), round(y + 2.45, 3)]}); y += 4.9 + 1.2
k.shape("sail", type="sheet", outline={"points": [[-2.5, 5], [2.5, 5], [2.5, 19], [12, 21], [12, 61], [10, 64], [7, 65.5], [-6, 65.5], [-6, 21], [-2.5, 19]]},
        cutouts=sail_windows, bevel=0.25)
k.piece("base", "base plate", "placa base", "base", "blackened steel", {"type": "brushed", "dir": [1, 0, 0], "axis": [0, 0, 1], "pattern": "cotes"}, (0, 1.5, 0), FLAT, thickness=3)
k.piece("tower", "tower", "torre", "tower", "polished steel", {"type": "brushed", "dir": UP, "axis": UP}, (0, 3, 0))
k.piece("cap", "cap", "caperuza", "cap", "rose copper", {"type": "mirror"}, (0, 93, 0))
k.piece("hub", "hub", "maza", "hub", "brass", {"type": "brushed", "circular": True, "axis": [0, 0, 1], "pattern": "sunburst"}, (0, 106, 25), thickness=2)
for i in range(4):
    k.piece(f"sail{i+1}", "sail", "aspa", "sail", "polished steel", {"type": "brushed", "dir": [0, 1, 0], "axis": [0, 0, 1]}, (0, 106, 26.5), (0, 0, 90 * i), thickness=1)
for n, sx in ((1, -1), (2, 1)):
    k.hole("tower", f"f{n}", (22 * sx, 5.5, 22), UP, "M2"); k.hole("base", f"h{n}", (22 * sx, 3, 22), UP, "M2")
k.hole("cap", "a", (0, 117, 0), UP, "M2"); k.hole("tower", "t", (0, 93, 0), UP, "M2")
k.hole("hub", "c", (0, 106, 26), FRONT, "pin1.5"); k.hole("cap", "s", (0, 106, 12.25), FRONT, "pin1.5")
for i, (dx, dy) in enumerate(((0, 10), (-10, 0), (0, -10), (10, 0))):
    k.hole("hub", f"h{i+1}", (dx, 106 + dy, 26), FRONT, "M2"); k.hole(f"sail{i+1}", "h", (dx, 106 + dy, 27), FRONT, "M2")
k.step(["base", "tower"], [screw("M2x6-ISO1207", "tower.f1", "base.h1"), screw("M2x6-ISO1207", "tower.f2", "base.h2")], [25, 35])
k.step(["cap"], [screw("M2x30-ISO1207", "cap.a", "tower.t")], [25, 25])
k.step(["hub"], [screw("pin1.5x16-ISO2341", "hub.c", "cap.s")], [35, 15])
k.step(["sail1", "sail2", "sail3", "sail4"], [screw("M2x4-ISO1207", f"sail{i+1}.h", f"hub.h{i+1}") for i in range(4)], [20, 10])
k.motion(type="spin", parts=["hub", "sail1", "sail2", "sail3", "sail4"], pivot=[0, 106, 0], axis=[0, 0, 1], speed=60)
k.write()

# ------------------------------------------------------------------ 2. Ladybug (10 parts)
k = Kit("ladybug", "Ladybug", "Mariquita", "insects", 31)
# leg bars: a strip whose two ends are bent down (two folds), so the bug stands on six feet
k.shape("leg", type="sheet", outline={"rect": [96, 4, 2]}, bevel=0.3,
        folds=[{"a": [32, 2], "b": [32, -2], "angle": -25}, {"a": [-32, -2], "b": [-32, 2], "angle": -25}])
k.shape("belly", type="sheet", outline={"points": ellipse(34, 44)}, bevel=0.5)
k.shape("body", type="dome", rx=28, ry=14, rz=36)
k.shape("head", type="dome", rx=15, ry=11, rz=12)
k.shape("caseL", type="dome", rx=31, ry=20, rz=38, side=-1)
k.shape("caseR", type="dome", rx=31, ry=20, rz=38, side=1)
k.shape("antenna", type="rod", r=0.8, h=20, tip=1.6)
k.piece("belly", "belly plate", "placa del vientre", "belly", "brass", {"type": "brushed", "circular": True, "axis": [0, 0, 1], "pattern": "perlage"}, (0, 8.75, 0), FLAT, thickness=1.5)
for i, z in enumerate((-16, 2, 20)):
    k.piece(f"legs{i+1}", "leg bar", "barra de patas", "leg", "blackened steel", {"type": "mirror"}, (0, 7.4, z), FLAT, thickness=1.2)
k.piece("body", "body", "cuerpo", "body", "blackened steel", {"type": "mirror"}, (0, 9.5, 0))
k.piece("head", "head", "cabeza", "head", "blackened steel", {"type": "mirror"}, (0, 9.5, 38))
for side, nm_en, nm_es in (("L", "left wing case", "élitro izquierdo"), ("R", "right wing case", "élitro derecho")):
    k.piece("case" + side, nm_en, nm_es, "case" + side, "steel", {"type": "enamel", "colour": "#9E1B22", "second": "#121212", "pattern": "spots", "axis": UP}, (0, 9.5, -2))
k.piece("antL", "antenna", "antena", "antenna", "brass", {"type": "mirror"}, (-5, 16.8, 46), (90, -20, 0))
k.piece("antR", "antenna", "antena", "antenna", "brass", {"type": "mirror"}, (5, 16.8, 46), (90, 20, 0))
for i, z in enumerate((-16, 2, 20)):
    k.hole("belly", f"b{i+1}", (0, 9.5, z), UP, "M2"); k.hole(f"legs{i+1}", "h", (0, 8.0, z), UP, "M2")
for n, sx in ((1, -1), (2, 1)):
    k.hole("belly", f"s{n}", (31 * sx, 9.5, 0), UP, "M2"); k.hole("body", f"l{n}", (27 * sx, 9.5, 0), UP, "M2")
k.hole("head", "t", (0, 20.5, 38), UP, "M2"); k.hole("belly", "f", (0, 9.5, 38), UP, "M2")
k.hole("caseL", "p", (0, 20.3, 30), UP, "pin1"); k.hole("caseR", "p", (0, 20.3, 30), UP, "pin1"); k.hole("body", "p", (0, 17.2, 30), UP, "pin1")
k.hole("head", "sL", (-5, 16.8, 46), UP, "slot"); k.hole("head", "sR", (5, 16.8, 46), UP, "slot")
k.step(["belly", "legs1", "legs2", "legs3"], [screw("M2x4-ISO1207", f"belly.b{i+1}", f"legs{i+1}.h") for i in range(3)], [30, 40])
k.step(["body"], [screw("M2x4-ISO1207", "belly.s1", "body.l1"), screw("M2x4-ISO1207", "belly.s2", "body.l2")], [-30, 35])
k.step(["head"], [screw("M2x12-ISO1207", "head.t", "belly.f")], [35, 25])
k.step(["caseL", "caseR"], [screw("pin1x8-ISO2341", "caseL.p", "caseR.p", "body.p")], [-30, 45])
k.step(["antL", "antR"], [{"tab": "antL", "into": "head.sL", "hinge": [-5, 16.8, 46], "axis": [1, 0, 0], "angle": -40},
                          {"tab": "antR", "into": "head.sR", "hinge": [5, 16.8, 46], "axis": [1, 0, 0], "angle": -40}], [40, 20])
k.motion(type="swing", parts=["caseL"], pivot=[-2, 29.5, 0], axis=[0, 0, 1], angle=-55, period=3.5)
k.motion(type="swing", parts=["caseR"], pivot=[2, 29.5, 0], axis=[0, 0, 1], angle=55, period=3.5)
k.write()

# ------------------------------------------------------------------ 3. Lighthouse (12 parts)
k = Kit("lighthouse", "Lighthouse", "Faro", "structures", 168)
k.shape("rock", type="cyl", r=46, r2=40, h=12, seg=10, bevel=1.0)
k.shape("lower", type="cyl", r=27, r2=22, h=56, seg=64, bevel=0.6, flange_r=31, flange_h=2)
k.shape("band", type="cyl", r=24, h=8, seg=64, bevel=0.6)
k.shape("upper", type="cyl", r=22, r2=17, h=50, seg=64, bevel=0.6)
k.shape("deck", type="sheet", outline={"circle": [26]}, bevel=0.5,
        cutouts=[{"circle": [1.5, round(20.5 * math.cos(2 * math.pi * i / 18), 3), round(20.5 * math.sin(2 * math.pi * i / 18), 3)]} for i in range(18)])
k.shape("rail", type="cyl", r=25, h=7, seg=64, inner=24)
k.shape("lantern", type="cyl", r=13, h=22, seg=64, inner=12)
k.shape("lamp", type="box", w=18, h=7, d=7)
k.shape("roof", type="cyl", r=16, r2=0, h=15, seg=64)
k.shape("vane", type="sheet", bevel=0.2, outline={"points": [[-14, -0.8], [-1, -0.8], [-1, -6], [1, -6], [1, -0.8], [12, -0.8], [12, -4], [18, 0], [12, 4], [12, 0.8],
        [-8, 0.8], [-8, 5], [-14, 5], [-11, 0.8], [-11, -0.8], [-14, -5], [-8, -5], [-8, -0.8]]})
k.shape("door", type="sheet", bevel=0.25, outline={"points": [[-6, 0], [6, 0], [6, 13], [4, 17], [0, 19], [-4, 17], [-6, 13]]}, cutouts=[{"circle": [2, 0, 13]}])
k.shape("window", type="sheet", bevel=0.25, outline={"points": [[-4, 0], [4, 0], [4, 9], [0, 12], [-4, 9]]},
        cutouts=[{"rect": [2.9, 3.3, 0.3, cx, cy]} for cx in (-1.85, 1.85) for cy in (2.3, 6.4)])
k.piece("rock", "rock base", "base de roca", "rock", "gunmetal", {"type": "satin"}, (0, 0, 0))
k.piece("lower", "lower tower", "torre inferior", "lower", "polished steel", {"type": "mirror"}, (0, 12, 0))
k.piece("band", "band", "anillo", "band", "brass", {"type": "mirror"}, (0, 64, 0))
k.piece("upper", "upper tower", "torre superior", "upper", "polished steel", {"type": "mirror"}, (0, 68, 0))
k.piece("deck", "gallery deck", "balcón", "deck", "brass", {"type": "brushed", "circular": True, "axis": [0, 0, 1], "pattern": "sunburst"}, (0, 119, 0), FLAT, thickness=2)
k.piece("rail", "railing", "barandilla", "rail", "brass", {"type": "mirror"}, (0, 120, 0), (0, 15, 0))
k.piece("lantern", "lantern room", "linterna", "lantern", "crystal", {"type": "mirror"}, (0, 120, 0))
k.piece("lamp", "lamp", "lámpara", "lamp", "brass", {"type": "mirror"}, (0, 128, 0))
k.piece("roof", "roof", "cúpula", "roof", "rose copper", {"type": "mirror"}, (0, 142, 0))
k.piece("vane", "weather vane", "veleta", "vane", "brass", {"type": "mirror"}, (0, 163, 0), thickness=0.8)
k.piece("door", "door", "puerta", "door", "rose copper", {"type": "brushed", "dir": UP, "axis": [0, 0, 1]}, (-6, 14, 33.5), (0, -90, 0), thickness=1)
k.piece("window", "window", "ventana", "window", "rose copper", {"type": "brushed", "dir": UP, "axis": [0, 0, 1]}, (0, 88, 20.1), thickness=1)
for n, sx in ((1, -1), (2, 1)):
    k.hole("lower", f"f{n}", (20.5 * sx, 14, 20.5), UP, "M2"); k.hole("rock", f"h{n}", (20.5 * sx, 12, 20.5), UP, "M2")
d1 = [-0.7071, 0, 0.7071]; d2 = [0.7071, 0, 0.7071]
k.hole("band", "b1", (-16.97, 66, 16.97), d1, "M2"); k.hole("lower", "s", (-15.68, 66, 15.68), d1, "M2")
k.hole("band", "b2", (16.97, 70, 16.97), d2, "M2"); k.hole("upper", "s", (15.4, 70, 15.4), d2, "M2")
for n, sx in ((1, -1), (2, 1)):
    k.hole("deck", f"h{n}", (10 * sx, 120, 10), UP, "M2"); k.hole("upper", f"t{n}", (10 * sx, 118, 10), UP, "M2")
k.hole("deck", "bay", (0, 120, -24.5), UP, "slot")
k.hole("lamp", "p", (0, 135, 0), UP, "pin1.5"); k.hole("deck", "c", (0, 120, 0), UP, "pin1.5")
k.hole("roof", "h", (0, 143, 14.9), FRONT, "M2"); k.hole("lantern", "t", (0, 141, 12.5), FRONT, "M2")
k.hole("vane", "p", (0, 159.5, 0.4), FRONT, "pin1"); k.hole("roof", "a", (0, 157, 0), FRONT, "pin1")
k.hole("lower", "d", (-6, 14, 27.5), UP, "slot")
k.hole("window", "h", (0, 98.2, 20.6), FRONT, "M2"); k.hole("upper", "w", (0, 98.2, 19.0), FRONT, "M2")
k.step(["rock", "lower"], [screw("M2x5-ISO1207", "lower.f1", "rock.h1"), screw("M2x5-ISO1207", "lower.f2", "rock.h2")], [25, 35])
k.step(["band", "upper"], [screw("M2x4-ISO1207", "band.b1", "lower.s"), screw("M2x4-ISO1207", "band.b2", "upper.s")], [25, 20])
k.step(["deck", "rail"], [screw("M2x6-ISO1207", "deck.h1", "upper.t1"), screw("M2x6-ISO1207", "deck.h2", "upper.t2"),
                          {"tab": "rail", "into": "deck.bay", "hinge": [0, 120, 0], "axis": [0, 1, 0], "angle": -15}], [30, 40])
k.step(["lantern", "lamp"], [screw("pin1.5x16-ISO2341", "lamp.p", "deck.c")], [30, 30])
k.step(["roof", "vane"], [screw("M2x4-ISO1207", "roof.h", "lantern.t"), screw("pin1x8-ISO2341", "vane.p", "roof.a")], [25, 15])
k.step(["door", "window"], [{"tab": "door", "into": "lower.d", "hinge": [-6, 14, 27.5], "axis": [0, 1, 0], "angle": 90},
                            screw("M2x3-ISO1207", "window.h", "upper.w")], [15, 10])
k.motion(type="spin", parts=["lamp"], pivot=[0, 0, 0], axis=[0, 1, 0], speed=72)
k.motion(type="spin", parts=["vane"], pivot=[0, 0, 0], axis=[0, 1, 0], speed=12)
k.write()
