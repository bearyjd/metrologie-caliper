"""What a template's parameters mean: the part `PartGeometry` (export module) describes, derived independently."""

import math
import struct
from dataclasses import dataclass, replace
from itertools import accumulate

from atelier.allowlist import MAX_VALUE_MM

Point = tuple[float, float, float]

CHORD_TOL_MM = 0.005
MIN_WEB_MM = 0.001
"""Thinnest web a hole grid may have; the same design limit as `PartGeometry`."""
ROUNDING_MM = 1e-8
"""More than the nine decimals of export.json can move a web."""
PROBE_DELTA_MM = 0.02
"""Distance of a feature probe from the surface it tests; above the chord tolerance, below any real error."""


@dataclass(frozen=True)
class Part:
    lower: Point
    upper: Point
    volume: float
    area: float
    shape: str
    """"box" (with `bores` or a `slot` along z through it), "cylinder" (axis z through the origin, with at most one
    `bore`), "shaft" (coaxial `steps` along z) or "bracket" (two `legs` in an L, extruded along z)."""
    radius: float | None
    """Radius of the part's largest circle, None for a part without curves."""
    bores: list[tuple[float, float, float]]
    """Centre x, centre y and radius of each through hole."""
    solid: list[Point]
    empty: list[Point]
    assumed: list[str]
    """Layout conventions the geometry relies on because the model has no such parameter."""
    chord_deficit: float = 0.0
    """Upper bound of the relative volume a mesh may differ by because holes are polygons; set where walls or webs can be
    thin: the hole grid, the slotted plate, the bored cylinder, the stepped shaft and the L-bracket. For the last two it
    includes the single-precision rounding of a binary STL."""
    area_deficit: float = 0.0
    """The same bound for the surface area."""
    bore: tuple[float, float] | None = None
    """Radius and floor height of the coaxial bore of a cylinder, open at the top; a floor at 0 means it goes through."""
    slot: tuple[float, float, float, float] | None = None
    """Near end x, near side y, end-to-end length and width of a through slot along x with semicircular ends."""
    steps: tuple[tuple[float, float, float], ...] = ()
    """Radius, bottom and top of each step of a stepped shaft, from the datum end face z = 0."""
    legs: tuple[float, float] | None = None
    """Thickness of leg 1 (along x, on y = 0) and of leg 2 (along y, on x = 0) of an L-bracket."""


def _box_probes(upper: Point, delta: float = PROBE_DELTA_MM) -> tuple[list[Point], list[Point]]:
    """A pair of probes across each face of the box from the origin to `upper`, next to one of the face's corners."""
    solid, empty = [], []
    for axis in range(3):
        for face, inward in ((0.0, delta), (upper[axis], -delta)):
            point = [delta] * 3
            for target, offset in ((solid, inward), (empty, -inward)):
                point[axis] = face + offset
                target.append(tuple(point))
    return solid, empty


def _box_area(length: float, width: float, height: float) -> float:
    return 2 * (length * width + length * height + width * height)


def _block(p: dict[str, float]) -> Part:
    upper = (p["L"], p["W"], p["H"])
    solid, empty = _box_probes(upper)
    return Part((0, 0, 0), upper, p["L"] * p["W"] * p["H"], _box_area(*upper), "box", None, [], solid, empty, [])


def _cylinder(p: dict[str, float]) -> Part:
    r, length = p["D"] / 2, p["L"]
    solid = [(0, 0, PROBE_DELTA_MM), (0, 0, length - PROBE_DELTA_MM)]
    empty = [(0, 0, -PROBE_DELTA_MM), (0, 0, length + PROBE_DELTA_MM)]
    for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        solid.append((dx * (r - PROBE_DELTA_MM), dy * (r - PROBE_DELTA_MM), length / 2))
        empty.append((dx * (r + PROBE_DELTA_MM), dy * (r + PROBE_DELTA_MM), length / 2))
    area = 2 * math.pi * r * (r + length)
    return Part((-r, -r, 0), (r, r, length), math.pi * r * r * length, area, "cylinder", r, [], solid, empty, [])


def _bored_amounts(outer: float, inner: float, length: float, floor: float) -> tuple[float, float]:
    """Volume and surface area of a bored cylinder; a floor at 0 means the bore goes through."""
    depth = length - floor
    volume = math.pi * (outer * outer * length - inner * inner * depth)
    # Outside, bore, and the two ends: rings for a through bore; a disk, a ring and the floor disk for a blind one.
    ends = 2 * math.pi * (outer * outer - (0 if floor else inner * inner))
    return volume, 2 * math.pi * (outer * length + inner * depth) + ends


def _slot_amounts(upper: Point, length: float, width: float) -> tuple[float, float]:
    """Volume and surface area of a plate from the origin to `upper` with a through slot of this length and width."""
    mouth = (length - width) * width + math.pi * width * width / 4
    perimeter = 2 * (length - width) + math.pi * width
    return (upper[0] * upper[1] - mouth) * upper[2], _box_area(*upper) + perimeter * upper[2] - 2 * mouth


def _shaft_steps(p: dict[str, float]) -> tuple[tuple[float, float, float], ...]:
    numbers = range(1, len(p) // 2 + 1)
    tops = list(accumulate(p[f"l_{k}"] for k in numbers))
    return tuple((p[f"D_{k}"] / 2, bottom, top) for k, bottom, top in zip(numbers, [0.0, *tops], tops))


def _shaft_amounts(steps: tuple[tuple[float, float, float], ...]) -> tuple[float, float]:
    """Volume and surface area: each step's disk and wall, the two end faces and the ring of every shoulder."""
    volume = sum(math.pi * r * r * (top - bottom) for r, bottom, top in steps)
    walls = sum(2 * math.pi * r * (top - bottom) for r, bottom, top in steps)
    ends = math.pi * (steps[0][0] ** 2 + steps[-1][0] ** 2)
    shoulders = sum(math.pi * abs(a[0] ** 2 - b[0] ** 2) for a, b in zip(steps, steps[1:]))
    return volume, walls + ends + shoulders


def _bracket_amounts(p: dict[str, float]) -> tuple[float, float]:
    """Volume and surface area of an L-bracket: its outline, which is as long as the rectangle around it, extruded."""
    outline = p["A"] * p["t1"] + (p["B"] - p["t1"]) * p["t2"]
    return outline * p["Wd"], 2 * outline + 2 * (p["A"] + p["B"]) * p["Wd"]


def as_scripted(part: Part, values: dict[str, float]) -> Part:
    """The part with the volume and area of the script's own values, for the solid built from that script.

    The script carries six decimals and export.json nine. The volume of a thin wall moves by about their difference over
    the wall, which is more than a B-rep is allowed to differ, and so does the volume of a very thin slotted plate or
    L-bracket. Only
    for values that already match export.json.
    """
    if part.legs:
        volume, area = _bracket_amounts(values)
        return replace(part, volume=volume, area=area)
    if part.steps:
        volume, area = _shaft_amounts(_shaft_steps(values))
        return replace(part, volume=volume, area=area)
    if part.slot is not None:
        volume, area = _slot_amounts((values["L"], values["W"], values["T"]), values["sl"], values["sw"])
        return replace(part, volume=volume, area=area)
    if part.bore is None:
        return part
    length = values["L"]
    floor = length - values["Hb"] if "Hb" in values else 0.0
    volume, area = _bored_amounts(values["D"] / 2, values["Di"] / 2, length, floor)
    return replace(part, volume=volume, area=area)


def _bored_cylinder(p: dict[str, float]) -> Part:
    """A cylinder with a coaxial bore from the top face, through or, with a depth Hb, blind with a flat floor."""
    outer, inner, length = p["D"] / 2, p["Di"] / 2, p["L"]
    floor = length - p["Hb"] if "Hb" in p else 0.0
    wall = outer - inner
    if length < MIN_WEB_MM - ROUNDING_MM:
        raise ValueError("the length is below the design limit")
    if wall < MIN_WEB_MM - ROUNDING_MM:
        raise ValueError("the bore leaves no wall")
    if "Hb" in p and floor < MIN_WEB_MM - ROUNDING_MM:
        raise ValueError("the blind bore leaves no floor")
    if p["Di"] < MIN_WEB_MM - ROUNDING_MM:
        raise ValueError("the bore is narrower than the design limit")
    if "Hb" in p and p["Hb"] < MIN_WEB_MM - ROUNDING_MM:
        raise ValueError("the bore depth is below the design limit")

    # Across the walls and along the axis separately: a shallow bore must not bring the radial probes closer to a
    # curved wall than the mesh of that wall sags.
    delta = min(PROBE_DELTA_MM, max(wall, MIN_WEB_MM) / 2, inner / 2)
    axial = min(PROBE_DELTA_MM, (length - floor) / 2)
    if floor:
        axial = min(axial, floor / 2)
    middle, rim = (floor + length) / 2, (inner + outer) / 2
    solid = [(rim, 0, axial), (rim, 0, length - axial)]
    empty = [(rim, 0, -axial), (rim, 0, length + axial), (0, 0, middle)]
    for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        for target, rho in ((solid, inner + delta), (solid, outer - delta), (empty, inner - delta), (empty, outer + delta)):
            target.append((dx * rho, dy * rho, middle))
    if floor:
        for x in (0, inner - delta):
            solid += [(x, 0, axial), (x, 0, floor - axial)]
            empty += [(x, 0, floor + axial), (x, 0, length - axial)]
        assumed = "bore coaxial with the outside, flat floor, open at the top face z = L (not measured)"
    else:
        empty += [(0, 0, axial), (0, 0, length - axial)]
        assumed = "bore coaxial with the outside and going through (not measured)"

    depth = length - floor
    volume, area = _bored_amounts(outer, inner, length, floor)
    # No ring of a mesh, outer or inner, loses more than the outer circle does (see `_plate_grid`); the outer one takes
    # volume away and the inner one adds it, so their losses do not add up.
    end_loss = 4 * math.pi * outer * CHORD_TOL_MM / 3
    wall_loss = 2 * math.pi * CHORD_TOL_MM / 3 * length
    return Part((-outer, -outer, 0), (outer, outer, length), volume, area, "cylinder", outer, [], solid, empty, [assumed],
                chord_deficit=end_loss * length / volume, area_deficit=(3 * end_loss + 2 * wall_loss) / area,
                bore=(inner, floor))


def _slot_plate(p: dict[str, float]) -> Part:
    """A plate with one through slot along x, `sl` long from end to end, `ex` from x = 0 and `ey` from y = 0."""
    upper = (p["L"], p["W"], p["T"])
    width, length, x0, y0 = p["sw"], p["sl"], p["ex"], p["ey"]
    least = MIN_WEB_MM - ROUNDING_MM
    if upper[2] < least:
        raise ValueError("the thickness is below the design limit")
    if width < least:
        raise ValueError("the slot is narrower than the design limit")
    if length - width < least:
        raise ValueError("the slot is not longer than it is wide")
    web = min(x0, upper[0] - x0 - length, y0, upper[1] - y0 - width)
    if web < least:
        raise ValueError("the slot must lie inside the plate")
    # Binary STL holds single precision: far from the origin it is too coarse for a very thin feature.
    spacing = math.ldexp(1, math.frexp(max(upper))[1] - 24)
    if 2 * spacing > min(upper[2], width, web) / 4:
        raise ValueError("the plate is too large for a single-precision STL to hold its thinnest feature")

    r, thickness = width / 2, upper[2]
    delta = min(PROBE_DELTA_MM, max(web, MIN_WEB_MM) / 2, r / 2, thickness / 2)
    solid, empty = _box_probes(upper, delta)
    x1, y1, cy, z = x0 + length, y0 + width, y0 + r, thickness / 2
    middle = (x0 + x1) / 2
    empty += [(x, cy, z) for x in (x0 + r, middle, x1 - r)]
    # Across both straight walls at mid-length and across both ends on the centre line.
    for wall, inward in ((y0, delta), (y1, -delta)):
        empty.append((middle, wall + inward, z))
        solid.append((middle, wall - inward, z))
    # A mesh of an end may sag from its apex by the chord tolerance. The probe inside the slot has the whole end to
    # stay in, so a thin web must not bring it closer than that.
    depth = min(PROBE_DELTA_MM, r / 2)
    for end, side in ((x0, 1), (x1, -1)):
        empty.append((end + side * depth, cy, z))
        solid.append((end - side * delta, cy, z))
    # The corners of the rectangle around the slot are plate only because the ends are round: outside an end circle up
    # to 0.29 r in from both sides.
    corner = min(delta, r / 8)
    solid += [(x, y, z) for x in (x0 + corner, x1 - corner) for y in (y0 + corner, y1 - corner)]

    volume, area = _slot_amounts(upper, length, width)
    # The two ends are one circle: its mouth is on both faces and its wall runs through the plate (see `_plate_grid`).
    mouth = 4 * math.pi * r * CHORD_TOL_MM / 3
    wall = 2 * math.pi * CHORD_TOL_MM / 3 * thickness
    return Part((0, 0, 0), upper, volume, area, "box", r, [], solid, empty,
                ["slot with semicircular ends, straight along x and through the plate (not measured)"],
                chord_deficit=mouth * thickness / volume, area_deficit=(2 * mouth + wall) / area,
                slot=(x0, y0, length, width))


def _stepped_shaft(p: dict[str, float]) -> Part:
    """Coaxial steps along z from the datum end face, `D_k` across and `l_k` long."""
    # Before any arithmetic: a hostile size overflows the sums and squares below.
    if max(p.values()) > MAX_VALUE_MM:
        raise ValueError("a step size is above the design maximum")
    steps = _shaft_steps(p)
    length = steps[-1][2]
    largest = max(r for r, _, _ in steps)
    least = MIN_WEB_MM - ROUNDING_MM
    shortest = min(p[f"l_{k}"] for k in range(1, len(steps) + 1))
    narrowest = 2 * min(r for r, _, _ in steps)
    shoulder = min(abs(a[0] - b[0]) for a, b in zip(steps, steps[1:]))
    if shortest < least:
        raise ValueError("a step is shorter than the design limit")
    if narrowest < least:
        raise ValueError("a step is narrower than the design limit")
    if shoulder < least:
        raise ValueError("neighbouring steps have no shoulder between them")
    # Binary STL holds single precision: far from the origin it is too coarse for a very thin feature.
    spacing = math.ldexp(1, math.frexp(max(largest, length))[1] - 24)
    if 2 * spacing > min(shortest, narrowest, shoulder) / 4:
        raise ValueError("the shaft is too large for a single-precision STL to hold its thinnest feature")

    delta = min(PROBE_DELTA_MM, shoulder / 2, narrowest / 4)
    axial = min(PROBE_DELTA_MM, shortest / 2)
    solid = [(0, 0, axial), (0, 0, length - axial)]
    empty = [(0, 0, -axial), (0, 0, length + axial)]
    for r, bottom, top in steps:
        middle = (bottom + top) / 2
        solid.append((0, 0, middle))
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            solid.append((dx * (r - delta), dy * (r - delta), middle))
            empty.append((dx * (r + delta), dy * (r + delta), middle))
    for (below, _, z), (above, _, _) in zip(steps, steps[1:]):
        # Between the two radii only the wider step is there.
        rho, wider = (below + above) / 2, -1 if below > above else 1
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            solid.append((dx * rho, dy * rho, z + wider * axial))
            empty.append((dx * rho, dy * rho, z - wider * axial))

    volume, area = _shaft_amounts(steps)
    # Every ring of the device mesh is one polygon, fine enough for the largest circle, so each circle loses the same
    # fraction: at most that of the largest (see `_plate_grid`).
    deficit = 4 * CHORD_TOL_MM / (3 * largest)
    # A binary STL also rounds every level, which can lengthen or shorten a step by one single-precision spacing: a
    # visible part of the volume of a thin wide step far from the origin.
    volume_rounding = spacing * sum(math.pi * r * r for r, _, _ in steps) / volume
    area_rounding = spacing * sum(2 * math.pi * r for r, _, _ in steps) / area
    return Part((-largest, -largest, 0), (largest, largest, length), volume, area, "shaft", largest, [], solid, empty,
                ["steps round and coaxial with flat square shoulders, no chamfer, fillet or groove (not measured)"],
                chord_deficit=deficit + volume_rounding, area_deficit=deficit + area_rounding, steps=steps)


def _l_bracket(p: dict[str, float]) -> Part:
    """Leg 1 along x, `A` long and `t1` thick, leg 2 along y, `B` long and `t2` thick, both `Wd` wide along z."""
    upper = (p["A"], p["B"], p["Wd"])
    a, b, width = upper
    t1, t2 = p["t1"], p["t2"]
    least = MIN_WEB_MM - ROUNDING_MM
    # Before any arithmetic: a hostile size overflows the products below.
    if max(p.values()) > MAX_VALUE_MM:
        raise ValueError("an L-bracket size is above the design maximum")
    if min(width, t1, t2) < least:
        raise ValueError("the width or a leg thickness is below the design limit")
    if a - t2 < least:
        raise ValueError("leg 1 does not reach past leg 2")
    if b - t1 < least:
        raise ValueError("leg 2 does not reach past leg 1")
    thinnest = min(width, t1, t2, a - t2, b - t1)
    # Binary STL holds single precision: far from the origin it is too coarse for a very thin feature.
    # The largest size is rounded first, as the exporter does: just under a power of two that doubles the spacing.
    spacing = math.ldexp(1, math.frexp(struct.unpack("f", struct.pack("f", max(upper)))[0])[1] - 24)
    if 2 * spacing > thinnest / 4:
        raise ValueError("the bracket is too large for a single-precision STL to hold its thinnest feature")

    delta = min(PROBE_DELTA_MM, max(thinnest, MIN_WEB_MM) / 2)
    solid, empty = [], []
    middle = width / 2
    # Across every side face at its middle: the point on it and its outward direction.
    for x, y, nx, ny in ((a / 2, 0, 0, -1), (a, t1 / 2, 1, 0), ((t2 + a) / 2, t1, 0, 1), (t2, (t1 + b) / 2, 1, 0),
                         (t2 / 2, b, 0, 1), (0, b / 2, -1, 0)):
        solid.append((x - nx * delta, y - ny * delta, middle))
        empty.append((x + nx * delta, y + ny * delta, middle))
    # Across both side faces of the width, in each leg and in the corner they share.
    for x, y in (((t2 + a) / 2, t1 / 2), (t2 / 2, (t1 + b) / 2), (t2 / 2, t1 / 2)):
        solid += [(x, y, delta), (x, y, width - delta)]
        empty += [(x, y, -delta), (x, y, width + delta)]
    empty.append(((t2 + a) / 2, (t1 + b) / 2, middle))

    volume, area = _bracket_amounts(p)
    # A binary STL rounds every coordinate, which moves a face by up to half a single-precision spacing: a visible part
    # of a very thin leg.
    edges = 4 * (a + b) + 6 * width
    return Part((0, 0, 0), upper, volume, area, "bracket", None, [], solid, empty,
                ["legs flat, square to each other in sharp corners, both Wd wide, no fillet, chamfer, gusset or hole "
                 "(not measured)"],
                chord_deficit=spacing * area / 2 / volume, area_deficit=spacing * edges / area, legs=(t1, t2))


def _plate(p: dict[str, float]) -> Part:
    length, width, thickness, r = p["L"], p["W"], p["T"], p["d"] / 2
    first = p.get("ey", p["ex"])
    second = first + p["py"] if "py" in p else width - first
    assumed = []
    if "ey" not in p:
        assumed.append("ey = ex (layout convention, no y-edge parameter); hole rows at y = ey and y = W - ey")
    elif "py" not in p:
        assumed.append("second hole row at y = W - ey (layout convention, no y pitch)")
    bores = [(x, y, r) for x in (p["ex"], p["ex"] + p["px"]) for y in (first, second)]
    return _drilled((length, width, thickness), bores, assumed)


def _drilled(upper: Point, bores: list[tuple[float, float, float]], assumed: list[str]) -> Part:
    """A plate from the origin to `upper` with through holes along z."""
    length, width, thickness = upper
    # A probe stays within half of the thinnest web, of the smallest radius and of the thickness, so that it cannot leave
    # the plate, fall into the next hole or cross its own.
    web = min(
        min(min(x - r, length - x - r, y - r, width - y - r) for x, y, r in bores),
        min((math.hypot(x - u, y - v) - r - s for k, (x, y, r) in enumerate(bores) for u, v, s in bores[k + 1 :]), default=math.inf),
    )
    delta = min(PROBE_DELTA_MM, max(web, MIN_WEB_MM) / 2, min(r for _, _, r in bores) / 2, thickness / 2)
    solid, empty = _box_probes(upper, delta)
    for x, y, r in bores:
        z = thickness / 2
        empty.append((x, y, z))
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            empty.append((x + dx * (r - delta), y + dy * (r - delta), z))
            solid.append((x + dx * (r + delta), y + dy * (r + delta), z))
    mouths = sum(math.pi * r * r for _, _, r in bores)
    volume = (length * width - mouths) * thickness
    area = _box_area(*upper) + sum(2 * math.pi * r * thickness for _, _, r in bores) - 2 * mouths
    return Part((0, 0, 0), upper, volume, area, "box", max(r for _, _, r in bores), bores, solid, empty, assumed)


GRID = range(1, 7)
"""Holes along one side of a plate, as the engine's plate template allows."""


def _plate_grid(p: dict[str, float], nx: int, ny: int) -> Part:
    """Every hole from its own values; each grid parameter present must describe the holes it stands for."""
    cells = [(i, j) for j in range(ny) for i in range(nx)]
    needed = {"L", "W", "T"} | {f"{n}_{i}_{j}" for i, j in cells for n in "xyd"}
    needed |= {pitch for edge, pitch, count in (("ex", "sx", nx), ("ey", "sy", ny)) if edge in p and count > 1}
    allowed = needed | {"d", "ex", "ey"}
    if not (needed <= p.keys() <= allowed):
        raise ValueError(f"a {nx} by {ny} hole grid cannot have the parameters {sorted(p)}")

    wrong = []
    for i, j in cells:
        wanted = {}
        if "ex" in p:
            wanted[f"x_{i}_{j}"] = p["ex"] + i * p.get("sx", 0)
        if "ey" in p:
            wanted[f"y_{i}_{j}"] = p["ey"] + j * p.get("sy", 0)
        if "d" in p:
            wanted[f"d_{i}_{j}"] = p["d"]
        wrong += [name for name, value in wanted.items() if abs(p[name] - value) > DERIVED_TOLERANCE_MM]
    if wrong:
        raise ValueError(f"hole values {sorted(wrong)} disagree with the grid parameters")

    upper = (p["L"], p["W"], p["T"])
    bores = [(p[f"x_{i}_{j}"], p[f"y_{i}_{j}"], p[f"d_{i}_{j}"] / 2) for i, j in cells]
    for k, (x, y, r) in enumerate(bores):
        if min(x - r, upper[0] - x - r, y - r, upper[1] - y - r) < MIN_WEB_MM - ROUNDING_MM:
            raise ValueError("holes must lie inside the plate")
        if any(math.hypot(x - u, y - v) - r - s < MIN_WEB_MM - ROUNDING_MM for u, v, s in bores[k + 1 :]):
            raise ValueError("holes overlap")
    part = _drilled(upper, bores, [])
    # An inscribed polygon of chord error c loses at most 4 pi r c / 3 of the area of its circle and 2 pi c / 3 of its
    # length. A mouth that shrinks adds to both faces and takes from the wall of the hole.
    mouths = sum(4 * math.pi * r * CHORD_TOL_MM / 3 for _, _, r in bores)
    walls = len(bores) * 2 * math.pi * CHORD_TOL_MM / 3 * upper[2]
    return replace(part, chord_deficit=mouths * upper[2] / part.volume, area_deficit=(2 * mouths + walls) / part.area)


# The estimator solves the ties exactly; this only absorbs the nine-decimal rounding of export.json.
DERIVED_TOLERANCE_MM = 1e-6

_TEMPLATES = {
    "rect_plate_4_holes": (_plate, {"L", "W", "T", "d", "ex", "px"}, {"ey", "py"}),
    "rect_block": (_block, {"L", "W", "H"}, set()),
    "cylinder": (_cylinder, {"D", "L"}, set()),
    "cylinder_hollow": (_bored_cylinder, {"D", "L", "Di"}, set()),
    "cylinder_hollow_blind": (_bored_cylinder, {"D", "L", "Di", "Hb"}, set()),
    "slot_plate": (_slot_plate, {"L", "W", "T", "sw", "sl", "ex", "ey"}, set()),
    "l_bracket": (_l_bracket, {"A", "B", "Wd", "t1", "t2"}, set()),
} | {
    f"stepped_shaft_{steps}": (_stepped_shaft, {f"{name}_{k}" for k in range(1, steps + 1) for name in ("D", "l")}, set())
    for steps in range(2, 9)
}


def _plate_hole_parameters(p: dict[str, float]) -> dict[str, float]:
    """The engine's per-hole parameters are exported beside the grid ones; each must agree with the grid."""
    expected = {}
    for i in (0, 1):
        for j in (0, 1):
            expected[f"d_{i}_{j}"] = p["d"]
            expected[f"x_{i}_{j}"] = p["ex"] + i * p["px"]
            if "ey" in p and "py" in p:
                expected[f"y_{i}_{j}"] = p["ey"] + j * p["py"]
    return expected


PLATE_GRID = "rect_plate_hole_grid"


def part_for(template_id: str, parameters: dict[str, float], grid: tuple[int, int] | None = None) -> Part:
    if template_id == PLATE_GRID:
        if grid is None or not all(count in GRID for count in grid):
            raise ValueError("the hole grid size is missing or out of range")
        return _plate_grid(parameters, *grid)
    if template_id not in _TEMPLATES:
        raise ValueError(f"unsupported template {template_id!r}")
    make, required, optional = _TEMPLATES[template_id]
    names = set(parameters)
    if template_id == "rect_plate_4_holes" and required <= names:
        derived = _plate_hole_parameters(parameters)
        for name in sorted(names & derived.keys()):
            if abs(parameters[name] - derived[name]) > DERIVED_TOLERANCE_MM:
                raise ValueError(f"parameter {name} = {parameters[name]} disagrees with the hole grid ({derived[name]})")
        names -= derived.keys()
    if not (required <= names <= required | optional):
        raise ValueError(f"template {template_id} cannot have the parameters {sorted(names)}")
    return make(parameters)
