"""Export check (BACKLOG E6-6, Experiment 12, AC-14 and the scriptable part of AC-16).

Reads the files written by `./gradlew :session:exportCheckFiles` and compares them with values worked out HERE from the input
sizes in cases.json, with formulas that share no code with the exporters:

  * OpenSCAD, CadQuery and build123d run every script unedited, and once more with one named parameter changed;
  * the STL and 3MF meshes are read back and must be closed;
  * the DXF is read and audited with ezdxf, the SVG as XML: outline, holes, dimension text, dimension lines and arrowheads;
  * export.json must list every file with its hash.

Limits: volume 0.1 %, every face of the bounding box 0.05 mm. They are the ones of AC-14 and are not to be widened to get a pass.
A case with sketched cut-outs or a bump-out has no analytic value here: its script is compared with the app's own mesh, and the
report says so. That shows that the two agree, not that either is right.

  check.py FILES              the check; exit 1 on any failure
  check.py FILES --self-test  corrupts dimensions one at a time and fails if a corruption is NOT noticed

This says nothing about FreeCAD, LibreCAD, a slicer, a print or a fit.
"""
import argparse
import concurrent.futures
import csv
import hashlib
import io
import json
import math
import os
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

import ezdxf
import numpy as np

HERE = Path(__file__).resolve().parent
VOLUME_LIMIT = 1e-3  # relative
SIZE_LIMIT = 0.05  # mm
ANALYTIC = "analytic value"
MESH = "ON-DEVICE MESH (no analytic value)"

# Design constants of the cases as documented in PHONE_CASE_PLAN and ADR-0018, typed again here on purpose.
FIT, WALL, LIP, LIP_T, CORNER, ROUND = 0.3, 1.6, 0.8, 1.2, 8.0, 0.45

# Engine parameter name -> name in the exported scripts and drawings.
NAMES = {
    "plate": {"sx": "px", "sy": "py"},
    "grid": {"sx": "px", "sy": "py"},
    "slot": {},
    "bracket": {},
    "block": {"T": "H"},
    "cylinder": {"H": "L"},
    "hollow": {"H": "L"},
    "blind": {"H": "L"},
    "stepped": {},
    "outline": {},
}


class Mismatch(Exception):
    """The file was read and is wrong."""


class ToolFailure(Exception):
    """The file could not be read or run."""


# ---------------------------------------------------------------- expected values


class Expected:
    """[holes]: (x0, x1, y, r), everything within r of the line from (x0, y) to (x1, y); a round hole has x0 = x1.
    [corners] of an extruded part's outline; the ones of the box if not given."""

    def __init__(self, volume, low, high, basis=ANALYTIC, holes=None, box_part=False, centre=None, section=None, corners=None):
        self.volume, self.low, self.high, self.basis = volume, low, high, basis
        self.holes, self.box_part, self.centre, self.section = holes, box_part, centre, section
        self.corners = corners or [(x, y) for x in (low[0], high[0]) for y in (low[1], high[1])]


def plate(s):
    holes = [(x, x, y, s["d"] / 2) for x in (s["ex"], s["ex"] + s["px"]) for y in (s["ey"], s["ey"] + s["py"])]
    return Expected((s["L"] * s["W"] - math.pi * s["d"] ** 2) * s["T"], (0, 0, 0), (s["L"], s["W"], s["T"]), holes=holes, box_part=True)


def grid(s, cells):
    """[cells]: holes along x and y. A size of one hole (x_i_j, y_i_j, d_i_j) comes before the shared one."""
    holes = []
    for j in range(cells[1]):
        for i in range(cells[0]):
            x = s[f"x_{i}_{j}"] if f"x_{i}_{j}" in s else s["ex"] + i * s.get("px", 0)
            y = s[f"y_{i}_{j}"] if f"y_{i}_{j}" in s else s["ey"] + j * s.get("py", 0)
            holes.append((x, x, y, s.get(f"d_{i}_{j}", s.get("d")) / 2))
    area = s["L"] * s["W"] - sum(math.pi * r * r for *_, r in holes)
    return Expected(area * s["T"], (0, 0, 0), (s["L"], s["W"], s["T"]), holes=holes, box_part=True)


def slot(s):
    r = s["sw"] / 2
    area = s["L"] * s["W"] - 2 * r * (s["sl"] - 2 * r) - math.pi * r * r
    ends = (s["ex"] + r, s["ex"] + s["sl"] - r, s["ey"] + r, r)
    return Expected(area * s["T"], (0, 0, 0), (s["L"], s["W"], s["T"]), holes=[ends], box_part=True)


def bracket(s):
    a, b, t1, t2 = s["A"], s["B"], s["t1"], s["t2"]
    corners = [(0, 0), (a, 0), (a, t1), (t2, t1), (t2, b), (0, b)]
    return Expected((a * b - (a - t2) * (b - t1)) * s["Wd"], (0, 0, 0), (a, b, s["Wd"]), holes=[], box_part=True, corners=corners)


def block(s):
    return Expected(s["L"] * s["W"] * s["H"], (0, 0, 0), (s["L"], s["W"], s["H"]), holes=[], box_part=True)


def cylinder(s):
    r = s["D"] / 2
    return Expected(math.pi * r * r * s["L"], (-r, -r, 0), (r, r, s["L"]))


def turned(pieces, section):
    """Round pieces (diameter, from z, to z, +1 or -1) on one axis. The centre of mass shows a bore open at the wrong end or steps in the wrong order.
    [section]: corners (radius, z) of the half section, in order."""
    volumes = [sign * math.pi * d * d / 4 * (b - a) for d, a, b, sign in pieces]
    height = sum(v * (a + b) / 2 for v, (_, a, b, _) in zip(volumes, pieces)) / sum(volumes)
    r = max(p[0] for p in pieces) / 2
    return Expected(sum(volumes), (-r, -r, 0), (r, r, max(p[2] for p in pieces)), centre=(0, 0, height), section=section)


def hollow(s):
    outer, inner = s["D"] / 2, s["Di"] / 2
    return turned([(s["D"], 0, s["L"], 1), (s["Di"], 0, s["L"], -1)], [(inner, 0), (outer, 0), (outer, s["L"]), (inner, s["L"])])


def blind(s):
    outer, inner, floor = s["D"] / 2, s["Di"] / 2, s["L"] - s["Hb"]
    return turned([(s["D"], 0, s["L"], 1), (s["Di"], floor, s["L"], -1)], [(0, 0), (outer, 0), (outer, s["L"]), (inner, s["L"]), (inner, floor), (0, floor)])


def steps(s):
    """(diameter, from z, to z) of every step of a shaft, from the datum end face."""
    out, z = [], 0.0
    for k in range(1, len(s) // 2 + 1):
        out.append((s[f"D_{k}"], z, z + s[f"l_{k}"]))
        z += s[f"l_{k}"]
    return out


def stepped(s):
    parts = steps(s)
    return turned([(*p, 1) for p in parts], [(0, 0), *(c for d, a, b in parts for c in ((d / 2, a), (d / 2, b))), (0, parts[-1][2])])


def shell(outer, pocket, opening, height, low, high):
    """Outer shape minus the pocket minus the opening above it. The opening also starts 0.01 mm below the pocket floor."""
    total = WALL + height + 2 * FIT + LIP_T
    volume = outer * total - pocket * (height + 2 * FIT) - opening * (LIP_T + 0.01)
    return Expected(volume, (*low, 0), (*high, total))


def phone_case(s):
    def rounded(x, y, r):
        return x * y - (4 - math.pi) * r * r

    x, y = s["L"] + 2 * FIT, s["W"] + 2 * FIT
    return shell(
        rounded(x + 2 * WALL, y + 2 * WALL, CORNER + FIT + WALL), rounded(x, y, CORNER + FIT),
        rounded(x - 2 * LIP, y - 2 * LIP, CORNER + FIT - LIP), s["H"], (0, 0), (x + 2 * WALL, y + 2 * WALL),
    )


def outline_case(points, height):
    """Offset areas of a simple polygon: strips along the edges plus a term per corner. Holds while no edge is offset away."""
    n = len(points)
    area = sum(points[i][0] * points[(i + 1) % n][1] - points[(i + 1) % n][0] * points[i][1] for i in range(n)) / 2
    sign = 1 if area > 0 else -1
    length = sum(math.dist(points[i], points[(i + 1) % n]) for i in range(n))
    convex, reflex = [], []
    for i in range(n):
        (ax, ay), (bx, by), (cx, cy) = points[i - 1], points[i], points[(i + 1) % n]
        ux, uy, vx, vy = bx - ax, by - ay, cx - bx, cy - by
        turn = sign * math.atan2(ux * vy - uy * vx, ux * vx + uy * vy)
        (convex if turn > 0 else reflex).append(abs(turn))
    sharp = lambda turns: sum(math.tan(t / 2) for t in turns)  # noqa: E731
    arc = lambda turns: sum(t / 2 for t in turns)  # noqa: E731

    def grown(d):
        return abs(area) + length * d + (arc(convex) - sharp(reflex)) * d * d + ROUND**2 * (sharp(reflex) - arc(reflex))

    def shrunk(d):
        return abs(area) - length * d + (sharp(convex) - arc(reflex)) * d * d - ROUND**2 * (sharp(convex) - arc(convex))

    size = [max(p[k] for p in points) - min(p[k] for p in points) + 2 * (FIT + WALL) for k in (0, 1)]
    return shell(grown(FIT + WALL), grown(FIT), shrunk(LIP - FIT), height, (0, 0), size)


def part(kind, s, cells=None):
    if kind == "grid":
        return grid(s, cells)
    return {"plate": plate, "slot": slot, "bracket": bracket, "block": block, "cylinder": cylinder, "hollow": hollow, "blind": blind, "stepped": stepped}[kind](s)


# ---------------------------------------------------------------- solids and meshes


def compare(got, want):
    """[got] is a dict with volume, low, high and perhaps points. Returns the deviations as text; raises Mismatch beyond the limits."""
    dv = got["volume"] / want.volume - 1
    faces = [abs(a - b) for a, b in zip([*got["low"], *got["high"]], [*want.low, *want.high])]
    text = f"volume {got['volume']:.2f} mm3 ({dv:+.4%}), box off by at most {max(faces):.4f} mm"
    problems = []
    if not abs(dv) <= VOLUME_LIMIT:
        problems.append(f"volume is {got['volume']:.3f}, expected {want.volume:.3f} mm3 ({dv:+.4%}, limit {VOLUME_LIMIT:.1%})")
    if not max(faces) <= SIZE_LIMIT:
        box = " ".join(f"{v:.3f}" for v in [*got["low"], *got["high"]])
        problems.append(f"bounding box is [{box}], expected [{' '.join(f'{v:.3f}' for v in [*want.low, *want.high])}] (off by {max(faces):.4f} mm, limit {SIZE_LIMIT} mm)")
    if want.centre is not None:  # volume and box do not see a cut-out in the wrong place, the centre of mass does if it is far off
        off = math.dist(got["centre"], want.centre)
        text += f", centre of mass off by {off:.4f} mm"
        if not off <= SIZE_LIMIT:
            problems.append(f"centre of mass is off by {off:.4f} mm (limit {SIZE_LIMIT} mm)")
    if want.section is not None:
        problems += section_problems(np.asarray(got["points"]), want.section)
        text += ", every corner of the section in place"
    if want.box_part:
        problems += hole_problems(np.asarray(got["points"]), want)
        text += f", {len(want.holes)} holes in place" if want.holes else ""
    if problems:
        raise Mismatch(f"against the {want.basis}: " + "; ".join(problems))
    return text


def section_problems(points, section):
    """Volume and box hardly see a wrong diameter of a small step. Every corner point of a turned part is on its section, and every corner of the section has points."""
    rz = np.column_stack([np.hypot(points[:, 0], points[:, 1]), points[:, 2]])
    nearest = np.full(len(rz), np.inf)
    for a, b in zip(section, [*section[1:], section[0]]):
        a, along = np.array(a, float), np.array(b, float) - np.array(a, float)
        t = np.clip((rz - a) @ along / (along @ along), 0, 1)
        nearest = np.minimum(nearest, np.linalg.norm(rz - a - t[:, None] * along, axis=1))
    problems = []
    if not nearest.max() <= SIZE_LIMIT:
        problems.append(f"{int((nearest > SIZE_LIMIT).sum())} points are off the section, by up to {nearest.max():.4f} mm (limit {SIZE_LIMIT} mm)")
    for r, z in section:
        if r > 0 and not np.hypot(rz[:, 0] - r, rz[:, 1] - z).min() <= SIZE_LIMIT:
            problems.append(f"no edge of radius {r:.3f} at height {z:.3f}")
    return problems


def hole_problems(points, want):
    """Volume and box do not see a hole in the wrong place. Every corner point of an extruded part is a corner of its outline or on the wall of an expected hole."""
    xy = points[:, :2]
    known = np.zeros(len(xy), bool)
    problems = []
    for x, y in want.corners:
        for z in (want.low[2], want.high[2]):
            at = (np.hypot(xy[:, 0] - x, xy[:, 1] - y) <= SIZE_LIMIT) & (np.abs(points[:, 2] - z) <= SIZE_LIMIT)
            known |= at
            if not at.any():
                problems.append(f"no corner at ({x:.3f}, {y:.3f}, {z:.3f})")
    for x, x1, y, r in want.holes:
        dx, dy = xy[:, 0] - np.clip(xy[:, 0], x, x1), xy[:, 1] - y
        on = np.abs(np.hypot(dx, dy) - r) <= SIZE_LIMIT
        known |= on
        if len(set(np.floor(np.arctan2(dy[on], dx[on]) / (math.pi / 4)).tolist())) < 8:
            problems.append(f"no hole of diameter {2 * r:.3f} at ({x:.3f}, {y:.3f})" + (f" to ({x1:.3f}, {y:.3f})" if x1 != x else ""))
    if not known.all():
        problems.append(f"{int((~known).sum())} points belong to no expected hole or corner, for example ({xy[~known][0][0]:.3f}, {xy[~known][0][1]:.3f})")
    return problems


def measure_mesh(triangles, closed=True):
    """[triangles]: n x 3 x 3 coordinates."""
    if closed:
        edges = {}
        ids = np.unique(triangles.reshape(-1, 3), axis=0, return_inverse=True)[1].reshape(-1, 3)
        for a, b in ((0, 1), (1, 2), (2, 0)):
            for e in zip(ids[:, a].tolist(), ids[:, b].tolist()):
                edges[e] = edges.get(e, 0) + 1
        open_edges = sum(1 for (a, b), n in edges.items() if n != 1 or edges.get((b, a)) != 1)
        if open_edges:
            raise Mismatch(f"the mesh is not closed: {open_edges} edges without exactly one partner")
    points = triangles.reshape(-1, 3)
    centre = points.mean(axis=0)  # smaller terms, less rounding
    a, b, c = (triangles[:, k].astype(float) - centre for k in range(3))
    parts = np.einsum("ij,ij->i", a, np.cross(b, c)) / 6
    volume = float(parts.sum())
    mass = centre + (parts[:, None] * (a + b + c) / 4).sum(axis=0) / volume
    return {"volume": volume, "centre": mass.tolist(), "low": points.min(axis=0).tolist(), "high": points.max(axis=0).tolist(), "points": points}


def read_stl(data):
    count = int.from_bytes(data[80:84], "little")
    if len(data) != 84 + 50 * count:
        raise Mismatch(f"STL length {len(data)} does not fit {count} triangles")
    rows = np.frombuffer(data, np.dtype([("n", "<f4", 3), ("v", "<f4", (3, 3)), ("a", "<u2")]), offset=84)
    return rows["v"].astype(float)


def read_ascii_stl(text):
    return np.array([[float(v) for v in m] for m in re.findall(r"vertex\s+(\S+)\s+(\S+)\s+(\S+)", text)]).reshape(-1, 3, 3)


def read_3mf(data):
    ns = "{http://schemas.microsoft.com/3dmanufacturing/core/2015/02}"
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        if z.testzip():
            raise Mismatch("a file in the 3MF has a wrong checksum")
        root = ET.fromstring(z.read("3D/3dmodel.model"))
    if root.get("unit") != "millimeter":
        raise Mismatch(f"3MF unit is {root.get('unit')}")
    objects = root.findall(f"{ns}resources/{ns}object")
    items = root.findall(f"{ns}build/{ns}item")
    if len(objects) != 1 or len(items) != 1 or items[0].get("objectid") != objects[0].get("id") or items[0].get("transform"):
        raise Mismatch("3MF does not hold exactly one placed object")
    v = np.array([[float(p.get(k)) for k in "xyz"] for p in objects[0].iter(f"{ns}vertex")])
    t = np.array([[int(p.get(k)) for k in ("v1", "v2", "v3")] for p in objects[0].iter(f"{ns}triangle")])
    return v[t]


def read_mesh(name, data):
    return measure_mesh(read_stl(data) if name.endswith(".stl") else read_3mf(data))


# ---------------------------------------------------------------- scripts


def run(command):
    r = subprocess.run(command, capture_output=True, text=True, timeout=900)
    if r.returncode != 0:
        raise ToolFailure(f"{Path(command[0]).name} exit {r.returncode}: {(r.stderr or r.stdout).strip()[-1500:]}")
    return r


def run_script(name, text, pythons):
    with tempfile.TemporaryDirectory(prefix="export-check-") as d:
        (Path(d) / name).write_text(text)
        if name.endswith(".scad"):
            # --hardwarnings: a name assigned twice or an unknown variable is a failure, not a note
            r = run([str(HERE / "openscad.sh"), d, "--hardwarnings", "-o", "out.stl", name])
            if re.search(r"Simple:\s+no", r.stderr):
                raise Mismatch("OpenSCAD: the object is not a simple solid")
            return measure_mesh(read_ascii_stl((Path(d) / "out.stl").read_text()), closed=False)
        tool = "cadquery" if name.endswith("_cadquery.py") else "build123d"
        got = json.loads(run([pythons[tool], str(HERE / "run_script.py"), str(Path(d) / name)]).stdout.splitlines()[-1])
        if got["solids"] != 1 or not got["valid"]:
            raise Mismatch(f"{tool} built {got['solids']} solids, valid: {got['valid']}")
        return got


def set_parameter(text, name, value):
    """One edit a user would make: the number of `name = number`. The name must be set exactly once."""
    out, n = re.subn(rf"(?m)^({name} = )[^;\s]+", lambda m: m[1] + repr(value), text)
    if n != 1:
        raise Mismatch(f"parameter {name} is set {n} times in the script")
    return out


def get_parameter(text, name):
    return float(re.search(rf"(?m)^{name} = ([^;\s]+)", text)[1])


# ---------------------------------------------------------------- drawings


def drawing_of(name, data):
    """Lines (x1, y1, x2, y2), circles (x, y, r), texts and arcs (from x1, y1 counter-clockwise to x2, y2, r), each with its layer, y up.
    SVG coordinates are moved to the outline's corner."""
    lines, circles, texts, arcs = [], [], [], []
    if name.endswith(".dxf"):
        try:
            doc = ezdxf.read(io.StringIO(data.decode("ascii")))
        except (ezdxf.DXFError, UnicodeDecodeError, ValueError) as e:
            raise Mismatch(f"ezdxf cannot read the file: {e}") from e
        audit = doc.audit()
        if audit.errors or audit.fixes:
            raise Mismatch("ezdxf audit: " + "; ".join(str(e.message) for e in [*audit.errors, *audit.fixes]))
        for e in doc.modelspace():
            layer = e.dxf.layer
            if e.dxftype() == "LINE":
                lines.append((layer, e.dxf.start.x, e.dxf.start.y, e.dxf.end.x, e.dxf.end.y))
            elif e.dxftype() == "CIRCLE":
                circles.append((layer, e.dxf.center.x, e.dxf.center.y, e.dxf.radius))
            elif e.dxftype() == "ARC":
                arcs.append((layer, e.start_point.x, e.start_point.y, e.end_point.x, e.end_point.y, e.dxf.radius))
            elif e.dxftype() == "TEXT":
                texts.append((layer, e.dxf.text))
            else:
                raise Mismatch(f"unexpected DXF entity {e.dxftype()}")
        return lines, circles, texts, arcs
    ns = "{http://www.w3.org/2000/svg}"
    root = ET.fromstring(data)
    if not (root.get("width", "").endswith("mm") and root.get("viewBox") == f"0 0 {root.get('width')[:-2]} {root.get('height')[:-2]}"):
        width, height = float(root.get("width")[:-2]), float(root.get("height")[:-2])
        view = [float(v) for v in root.get("viewBox").split()]
        if abs(view[2] - width) > 0.01 or abs(view[3] - height) > 0.01:
            raise Mismatch("one SVG unit is not one millimetre")
    for g in root.iter(f"{ns}g"):
        layer = g.get("id")
        for e in g:
            f = lambda k: float(e.get(k))  # noqa: B023, E731
            if e.tag == f"{ns}line":
                lines.append((layer, f("x1"), -f("y1"), f("x2"), -f("y2")))
            elif e.tag == f"{ns}circle":
                circles.append((layer, f("cx"), -f("cy"), f("r")))
            elif e.tag == f"{ns}path":
                # a half circle: flags 0 0 are the short way round, counter-clockwise when y is up
                m = re.fullmatch(r"M (\S+) (\S+) A (\S+) (\S+) 0 0 0 (\S+) (\S+)", e.get("d"))
                if not m or m[3] != m[4]:
                    raise Mismatch(f"unexpected SVG path {e.get('d')}")
                arcs.append((layer, float(m[1]), -float(m[2]), float(m[5]), -float(m[6]), float(m[3])))
            elif e.tag == f"{ns}text":
                texts.append((layer, e.text))
    x0 = min(min(q[1], q[3]) for q in lines if q[0] == "OUTLINE")
    y0 = min(min(q[2], q[4]) for q in lines if q[0] == "OUTLINE")
    return [(q[0], q[1] - x0, q[2] - y0, q[3] - x0, q[4] - y0) for q in lines], [(q[0], q[1] - x0, q[2] - y0, q[3]) for q in circles], texts, [(q[0], q[1] - x0, q[2] - y0, q[3] - x0, q[4] - y0, q[5]) for q in arcs]


def check_drawing(name, data, kind, s, placeholder, cells, synthetic=False):
    lines, circles, texts, arcs = drawing_of(name, data)
    problems = []
    near = lambda a, b: all(abs(p - q) <= SIZE_LIMIT for p, q in zip(a, b))  # noqa: E731

    # the views: rectangles as four outline lines, then single outline lines, circles
    single, own_diameters, table, ends = [], [], [], []  # own_diameters: "DIA" texts with a dimension line across the part; table: texts without a line
    if kind in ("plate", "grid"):
        views, rounds = [(s["L"], s["W"]), (s["T"], s["W"])], [(x, y, r) for x, _, y, r in part(kind, s, cells).holes]
        across, up = ["L", "T"] + [n for n in ("ex", "px") if n in s], ["W"] + [n for n in ("ey", "py") if n in s]
        diameters = ["d"] if "d" in s else ["d_0_0"] if len(rounds) == 1 else []
        table = [n for n in s if n[1:2] == "_" and n not in diameters]
    elif kind == "slot":
        views, rounds = [(s["L"], s["W"]), (s["T"], s["W"])], []
        ((x0, x1, y, r),) = slot(s).holes
        single = [(x0, y - r, x1, y - r), (x0, y + r, x1, y + r)]
        ends = [(x1, y - r, x1, y + r, r), (x0, y + r, x0, y - r, r)]
        across, up, diameters = ["L", "T", "ex", "sl"], ["W", "ey", "sw"], []
    elif kind == "bracket":
        views, rounds, corners = [], [], bracket(s).corners
        x0 = max(max(q[1], q[3]) for q in lines if q[0] == "OUTLINE") - s["Wd"]
        x1 = x0 + s["Wd"]
        single = [(*p, *q) for p, q in zip(corners, [*corners[1:], corners[0]])]
        single += [(x0, y, x1, y) for y in (0, s["t1"], s["B"])] + [(x, 0, x, s["B"]) for x in (x0, x1)]
        if x0 <= s["A"]:
            single.append((x0, 0, x0, 0))  # the views overlap: matches nothing
        across, up, diameters = ["A", "t2", "Wd"], ["B", "t1"], []
    elif kind == "block":
        views, rounds = [(s["L"], s["W"]), (s["H"], s["W"])], []
        across, up, diameters = ["L", "H"], ["W"], []
    elif kind == "stepped":
        middle, views, rounds = max(d for d, _, _ in steps(s)) / 2, [], []
        for d, a, b in steps(s):
            single += [(a, middle - d / 2, b, middle - d / 2), (a, middle + d / 2, b, middle + d / 2)]
        faces = [(a, d) for d, a, _ in steps(s)] + [(b, d) for d, _, b in steps(s)]
        for z in {round(z, 6) for z, _ in faces}:
            r = max(d for e, d in faces if abs(e - z) < 1e-5) / 2
            single.append((z, middle - r, z, middle + r))
        across, up, diameters, own_diameters = [n for n in s if n[0] == "l"], [], [], [n for n in s if n[0] == "D"]
    else:
        views, rounds = [(s["L"], s["D"])], [(None, s["D"] / 2, s["D"] / 2)]
        across, up, diameters = ["L"], ["D"], ["D"]
        if kind != "cylinder":  # a section through the axis with the bore
            rounds.append((None, s["D"] / 2, s["Di"] / 2))
            low, high, floor = (s["D"] - s["Di"]) / 2, (s["D"] + s["Di"]) / 2, s["L"] - s.get("Hb", s["L"])
            single = [(floor, low, s["L"], low), (floor, high, s["L"], high)] + ([(floor, low, floor, high)] if kind == "blind" else [])
            across, up, diameters = across + (["Hb"] if kind == "blind" else []), up + ["Di"], diameters + ["Di"]
    outline = [q[1:] for q in lines if q[0] == "OUTLINE"]
    if len(outline) != 4 * len(views) + len(single):
        problems.append(f"{len(outline)} outline lines, expected {4 * len(views) + len(single)}")
    for edge in single:
        if not any(near(q, edge) or near((q[2], q[3], q[0], q[1]), edge) for q in outline):
            problems.append(f"no outline line {tuple(round(v, 3) for v in edge)}")
    for i, (w, h) in enumerate(views):
        group = outline[4 * i : 4 * i + 4]
        x0 = min((min(q[0], q[2]) for q in group), default=0.0) if i else 0.0
        for edge in ((x0, 0, x0 + w, 0), (x0 + w, 0, x0 + w, h), (x0, h, x0 + w, h), (x0, 0, x0, h)):
            if not any(near(q, edge) or near((q[2], q[3], q[0], q[1]), edge) for q in group):
                problems.append(f"view {i + 1}: no outline edge {tuple(round(v, 3) for v in edge)}")
    if len(circles) != len(rounds):
        problems.append(f"{len(circles)} circles, expected {len(rounds)}")
    for x, y, r in rounds:
        if not any(near((q[1] if x is not None else 0, q[2], q[3]), (x or 0, y, r)) for q in circles):
            problems.append(f"no circle of radius {r:.3f} at ({x}, {y:.3f})")

    if len(arcs) != len(ends) or not all(any(q[0] == "OUTLINE" and near(q[1:], e) for q in arcs) for e in ends):
        problems.append(f"arcs {[tuple(round(v, 3) for v in q[1:]) for q in arcs]}, expected {[tuple(round(v, 3) for v in e) for e in ends]}")

    # dimension text, and for the lengths a dimension line of that length with two barbs at each end
    for label, direction in [(n, "across") for n in across] + [(n, "up") for n in up] + [(n, "diameter") for n in diameters] + [(n, "own diameter") for n in own_diameters] + [(n, "table") for n in table]:
        found = [(q[0], m) for q in texts if (m := re.fullmatch(rf"(DIA )?{label} (\S+) mm ([A-Z]+) s=\S+( \*)?", q[1])) and bool(m[1]) == direction.endswith("diameter")]
        if len(found) != 1:
            problems.append(f"{len(found)} dimension texts for {label} ({direction}), expected 1")
            continue
        layer, m = found[0]
        if abs(float(m[2]) - s[label]) > SIZE_LIMIT:
            problems.append(f"text of {label} says {m[2]}, expected {s[label]:.3f}")
        # The layer names the value class. A size that rests on simulated readings says SIMULATED in place of the class.
        if m[3] != layer and not (synthetic and m[3] == "SIMULATED"):
            problems.append(f"{label} is {m[3]} but drawn on layer {layer}")
        if placeholder and not m[4]:
            problems.append(f"{label} is not marked as PLACEHOLDER")
        if direction in ("diameter", "table"):
            continue
        own = [q[1:] for q in lines if q[0] == layer]
        k = 0 if direction == "across" else 1

        def barbs(x, y):
            return sum(1 for q in own if math.dist(q[:2], (x, y)) < 1e-3 and 1.5 < math.dist(q[:2], q[2:]) < 2.5 and abs(q[2 + k] - (x, y)[k]) > 1.5)

        good = [q for q in own if abs(q[1 - k] - q[3 - k]) < 1e-3 and abs(abs(q[2 + k] - q[k]) - s[label]) <= SIZE_LIMIT and barbs(*q[:2]) == 2 and barbs(*q[2:]) == 2]
        if not good:
            problems.append(f"no dimension line of length {s[label]:.3f} with arrowheads for {label}")
    if placeholder and not any("WARNING: PLACEHOLDER uncertainty" in q[1] for q in texts):
        problems.append("the PLACEHOLDER warning is missing")
    if synthetic and not any(q[1].startswith("SYNTHETIC DATA") for q in texts):
        problems.append("the SYNTHETIC line is missing")
    if problems:
        raise Mismatch(f"against the {ANALYTIC}: " + "; ".join(problems))
    return f"{max(len(views), 1)} views, {len(circles)} circles, {len(across) + len(up) + len(diameters) + len(own_diameters) + len(table)} dimension texts, arrowheads on {len(across) + len(up) + len(own_diameters)}"


# ---------------------------------------------------------------- one case


class Case:
    def __init__(self, root, entry):
        self.name, self.kind, self.folder = entry["name"], entry["kind"], root / entry["name"]
        names = NAMES[self.kind]
        self.sizes = {names.get(k, k): v for k, v in entry["sizes"].items()}
        self.change = (names.get(entry["change"][0], entry["change"][0]), entry["change"][1])
        self.sketched, self.outline = entry["features"] is not None, entry.get("outline")
        self.cells = tuple(int(n) for n in entry["template"].rsplit("_", 1)[1].split("x")) if self.kind == "grid" else None
        self.files = {p.name: p.read_bytes() for p in sorted(self.folder.iterdir()) if p.is_file()}
        self.header = json.loads(self.files["export.json"])

    def expected(self, name, changed=False):
        s = dict(self.sizes, **({self.change[0]: self.change[1]} if changed else {}))
        if "_case." not in name:
            return part(self.kind, s, self.cells)
        if self.sketched:
            if not name.endswith(".scad"):
                return None  # the mesh is what the script is compared with
            (mesh,) = (self.folder / "changed" if changed else self.folder).glob("*_case.stl")
            m = read_mesh(mesh.name, mesh.read_bytes())
            return Expected(m["volume"], m["low"], m["high"], basis=MESH, centre=m["centre"])
        return outline_case(self.outline, s["H"]) if self.kind == "outline" else phone_case(s)

    def wanted_files(self):
        if self.kind == "outline":
            names = ["_outline_case.scad", "_outline_case.stl", "_outline_case.3mf"]
        else:
            names = [".scad", "_cadquery.py", "_build123d.py", ".svg", ".dxf", ".stl", ".3mf"]
            names += ["_phone_case.scad", "_phone_case.stl", "_phone_case.3mf"] if self.kind == "block" else []
        stem = self.header["model"]["id"]
        return {stem + n for n in names} | {"readings.json", "readings.csv", "export.json"}

    def check_bundle(self):
        """The set of files, their hashes in export.json, and that the readings can be read."""
        if set(self.files) != self.wanted_files():
            raise Mismatch(f"files differ from the expected set: {sorted(set(self.files) ^ self.wanted_files())}")
        listed = {f["path"]: f["sha256"] for f in self.header["files"]}
        actual = {n: hashlib.sha256(b).hexdigest() for n, b in self.files.items() if n != "export.json"}
        if listed != actual:
            raise Mismatch("export.json does not list the files with their hashes")
        rows = list(csv.DictReader(r for r in self.files["readings.csv"].decode().splitlines() if not r.startswith("#")))
        readings = json.loads(self.files["readings.json"])["measurements"]
        if not rows or [r["id"] for r in rows] != [m["id"] for m in readings]:
            raise Mismatch("readings.csv and readings.json do not hold the same readings")
        return f"{len(listed)} files listed with their hash, {len(rows)} readings"

    def check_file(self, name, data, pythons, changed=False):
        if name.endswith((".svg", ".dxf")):
            return check_drawing(name, data, self.kind, self.sizes, self.header["placeholderUncertainty"], self.cells, self.header.get("synthetic", False))
        want = self.expected(name, changed)
        if name.endswith((".scad", ".py")):
            text = data.decode()
            return compare(run_script(name, set_parameter(text, *self.change) if changed else text, pythons), want)
        got = read_mesh(name, data)
        if want is None:
            if name.endswith(".3mf"):  # at least the two mesh files must agree
                stl = read_mesh("x.stl", self.files[name[:-4] + ".stl"])
                return compare(got, Expected(stl["volume"], stl["low"], stl["high"], basis="STL of the same export", centre=stl["centre"]))
            return "closed; no analytic value, the script is compared with it"
        return compare(got, want)

    def basis(self, name):
        want = None if name.endswith((".svg", ".dxf")) else self.expected(name)
        if want is None:
            return ANALYTIC if name.endswith((".svg", ".dxf")) else ("closed only" if name.endswith(".stl") else "STL of the same export")
        return want.basis


def attempt(f):
    try:
        return True, f()
    except Mismatch as e:
        return False, str(e)
    except Exception as e:  # a file that cannot be read or a tool that fails is a failure of the check, with its reason
        return False, f"{type(e).__name__}: {e}"


def check(cases, not_exported, pythons, pool):
    jobs = []
    for c in cases:
        jobs.append((c.name, "bundle", "export.json", pool.submit(attempt, c.check_bundle)))
        for name, data in c.files.items():
            if name in ("export.json", "readings.json", "readings.csv"):
                continue
            jobs.append((c.name, name, c.basis(name), pool.submit(attempt, lambda c=c, n=name, d=data: c.check_file(n, d, pythons))))
            if name.endswith((".scad", ".py")):
                label = f"{name} with {c.change[0]} = {c.change[1]}"
                jobs.append((c.name, label, c.basis(name), pool.submit(attempt, lambda c=c, n=name, d=data: c.check_file(n, d, pythons, changed=True))))
    rows, failures = [], 0
    for case, what, basis, job in jobs:
        ok, text = job.result()
        failures += not ok
        rows.append((case, what, basis, "ok" if ok else "**FAIL**", text))
        print(f"{'ok  ' if ok else 'FAIL'} {case}: {what} [{basis}] {text}", flush=True)
    for t in not_exported:
        print(f"note template {t}: the exporter refuses it, so there is no file to check")
    print(f"{len(rows) - failures} of {len(rows)} checks passed")
    if path := os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(path, "a") as f:
            f.write("### Export check\n\nLimits: volume 0.1 %, bounding box 0.05 mm. No slicer, print, FreeCAD or LibreCAD was involved.\n\n")
            f.write("| Case | File | Compared with | Result | |\n|---|---|---|---|---|\n")
            f.writelines("| " + " | ".join(str(v).replace("|", "/").replace("\n", " ") for v in r) + " |\n" for r in rows)
            f.write(f"\nTemplates the exporter refuses (nothing to check): {', '.join(not_exported) or 'none'}\n")
    return failures


# ---------------------------------------------------------------- self-test


def stretch(points):
    """Moves the face at the largest x by 0.2 mm."""
    points[points[:, 0] >= points[:, 0].max() - 1e-6, 0] += 0.2
    return points


def corruptions(c, name, data):
    """(what, corrupted bytes): one wrong dimension each, 0.2 mm off (a cut-out of a sketched case: 3 mm)."""
    if name.endswith((".scad", ".py")):
        text = data.decode()
        for p in ["H", "fit", "wall", "lip_t"] + ([] if c.kind == "outline" else ["L", "W"]) if "_case." in name else list(c.sizes):
            yield f"{p} + 0.2", set_parameter(text, p, get_parameter(text, p) + 0.2).encode()
        if c.kind == "blind" and name.endswith(".scad"):
            yield "bore opened at the other end", text.replace("translate([0, 0, L - Hb])", "translate([0, 0, -1])").encode()
        if c.sketched and "_case." in name:
            yield "camera opening 3 mm off", re.sub(r"(// CAMERA.*\n    translate\(\[)", r"\g<1>3 + ", text, count=1).encode()
    elif name.endswith(".stl"):
        rows = np.frombuffer(data, np.dtype([("n", "<f4", 3), ("v", "<f4", (3, 3)), ("a", "<u2")]), offset=84).copy()
        rows["v"] = stretch(rows["v"].reshape(-1, 3)).reshape(-1, 3, 3)
        yield "one face + 0.2", data[:84] + rows.tobytes()
    elif name.endswith(".3mf"):
        out = io.BytesIO()
        with zipfile.ZipFile(io.BytesIO(data)) as z, zipfile.ZipFile(out, "w") as w:
            for n in z.namelist():
                text = z.read(n).decode()
                if n == "3D/3dmodel.model":
                    top = max(float(x) for x in re.findall(r'<vertex x="([^"]+)"', text))
                    text = re.sub(r'<vertex x="([^"]+)"', lambda m: f'<vertex x="{float(m[1]) + 0.2 if float(m[1]) >= top - 1e-6 else m[1]}"', text)
                w.writestr(n, text)
        yield "one face + 0.2", out.getvalue()
    else:
        text = data.decode()
        for p in c.sizes:
            yield f"text of {p} + 0.2", re.sub(rf"(?<=[>\n ]){p} ([\d.]+) mm", lambda m: f"{p} {float(m[1]) + 0.2:.6g} mm", text).encode()
        number = r'x2="([\d.]+)"' if name.endswith(".svg") else r"(?<= 11\n)([\d.]+)"
        first = next(m for m in re.finditer(number, text) if float(m[1]) > 0)
        yield "one line + 0.2", (text[: first.start(1)] + f"{float(first[1]) + 0.2}" + text[first.end(1) :]).encode()
        if c.kind not in ("block", "stepped", "bracket"):  # those have no circle; a slot has arcs
            r = re.search(r'(?:<circle [^>]*r="|<path d="M \S+ \S+ A )([\d.]+)' if name.endswith(".svg") else r"(?:CIRCLE|ARC)\n(?:.*\n){8} 40\n([\d.]+)", text)
            yield "one circle + 0.2", (text[: r.start(1)] + f"{float(r[1]) + 0.2}" + text[r.end(1) :]).encode()


def self_test(cases, pythons, pool):
    jobs = []
    for c in cases:
        for name, data in c.files.items():
            if name in ("export.json", "readings.json", "readings.csv") or (c.sketched and "_case." in name and not name.endswith(".scad")):
                continue  # the mesh of a sketched case is the reference itself
            for what, bad in corruptions(c, name, data):
                def one(c=c, n=name, d=data, b=bad):
                    if b == d:
                        raise ToolFailure("the corruption changed nothing")
                    try:
                        text = c.check_file(n, b, pythons)
                    except Mismatch as e:
                        return True, str(e)
                    return False, "NOT NOTICED: " + text
                jobs.append((c.name, name, what, pool.submit(one)))
    missed = 0
    for case, name, what, job in jobs:
        try:
            noticed, text = job.result()
        except Exception as e:  # a crash is not a noticed dimension
            noticed, text = False, f"{type(e).__name__}: {e}"
        missed += not noticed
        print(f"{'noticed' if noticed else 'MISSED '} {case}: {name}, {what}: {text}", flush=True)
    print(f"{len(jobs) - missed} of {len(jobs)} corrupted dimensions were noticed")
    return missed


def main():
    p = argparse.ArgumentParser()
    p.add_argument("files", type=Path)
    p.add_argument("--self-test", action="store_true")
    p.add_argument("--cadquery-python", required=True)
    p.add_argument("--build123d-python", required=True)
    p.add_argument("--jobs", type=int, default=os.cpu_count())
    a = p.parse_args()
    data = json.loads((a.files / "cases.json").read_text())
    if not data["cases"]:
        sys.exit("cases.json holds no case")
    cases = [Case(a.files, c) for c in data["cases"]]
    pythons = {"cadquery": a.cadquery_python, "build123d": a.build123d_python}
    with concurrent.futures.ThreadPoolExecutor(a.jobs) as pool:
        bad = self_test(cases, pythons, pool) if a.self_test else check(cases, data["notExported"], pythons, pool)
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
