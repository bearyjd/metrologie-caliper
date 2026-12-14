"""What a template's parameters mean: the part `PartGeometry` (export module) describes, derived independently."""

import math
from dataclasses import dataclass

Point = tuple[float, float, float]

CHORD_TOL_MM = 0.005
PROBE_DELTA_MM = 0.02
"""Distance of a feature probe from the surface it tests; above the chord tolerance, below any real error."""


@dataclass(frozen=True)
class Part:
    lower: Point
    upper: Point
    volume: float
    area: float
    shape: str
    """"box" (with `bores` along z through it) or "cylinder" (axis z through the origin)."""
    radius: float | None
    """Radius of the part's circles (all equal in every template), None for a part without curves."""
    bores: list[tuple[float, float]]
    solid: list[Point]
    empty: list[Point]
    assumed: list[str]
    """Layout conventions the geometry relies on because the model has no such parameter."""


def _box_probes(upper: Point) -> tuple[list[Point], list[Point]]:
    """A pair of probes across each face of the box from the origin to `upper`, next to one of the face's corners."""
    solid, empty = [], []
    for axis in range(3):
        for face, inward in ((0.0, PROBE_DELTA_MM), (upper[axis], -PROBE_DELTA_MM)):
            point = [PROBE_DELTA_MM] * 3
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


def _plate(p: dict[str, float]) -> Part:
    length, width, thickness, r = p["L"], p["W"], p["T"], p["d"] / 2
    first = p.get("ey", p["ex"])
    second = first + p["py"] if "py" in p else width - first
    assumed = []
    if "ey" not in p:
        assumed.append("ey = ex (layout convention, no y-edge parameter); hole rows at y = ey and y = W - ey")
    elif "py" not in p:
        assumed.append("second hole row at y = W - ey (layout convention, no y pitch)")
    solid, empty = _box_probes((length, width, thickness))
    bores = [(x, y) for x in (p["ex"], p["ex"] + p["px"]) for y in (first, second)]
    for x, y in bores:
        z = thickness / 2
        empty.append((x, y, z))
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            empty.append((x + dx * (r - PROBE_DELTA_MM), y + dy * (r - PROBE_DELTA_MM), z))
            solid.append((x + dx * (r + PROBE_DELTA_MM), y + dy * (r + PROBE_DELTA_MM), z))
    upper = (length, width, thickness)
    volume = (length * width - 4 * math.pi * r * r) * thickness
    area = _box_area(*upper) + 4 * (2 * math.pi * r * thickness - 2 * math.pi * r * r)
    return Part((0, 0, 0), upper, volume, area, "box", r, bores, solid, empty, assumed)


# The estimator solves the ties exactly; this only absorbs the nine-decimal rounding of export.json.
DERIVED_TOLERANCE_MM = 1e-6

_TEMPLATES = {
    "rect_plate_4_holes": (_plate, {"L", "W", "T", "d", "ex", "px"}, {"ey", "py"}),
    "rect_block": (_block, {"L", "W", "H"}, set()),
    "cylinder": (_cylinder, {"D", "L"}, set()),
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


def part_for(template_id: str, parameters: dict[str, float]) -> Part:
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
