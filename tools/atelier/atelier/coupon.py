"""What the fit coupon is, derived from its parameters and constants, independently of the script.

One piece per clearance, in a row along x with a gap between them. A piece is the corner of a phone case with its back
on z = 0, clipped to a square that reaches `straight` past the outer corner arc. Piece k (from 1) has k holes through
its floor, in rows of three counted from the cut corner of the square.
"""

import math

HOLE_INSET_MM = 2.0
HOLE_PITCH_MM = 3.5
HOLES_PER_ROW = 3
MIN_PIECES, MAX_PIECES = 2, 6
STRAIGHT_MM, GAP_MM, HOLE_MM = 12.0, 5.0, 2.0
"""`FitCoupon` (export module)."""
_OFFSET = 0.4
"""Distance of a probe from the face it tests: more than one sampling step of the device mesh."""
_TIGHT = 0.1
"""For flat faces whose place depends on the clearance, which the device mesh puts where the script does."""


def hole_inset(index: int) -> tuple[float, float]:
    """Distances of hole `index` (from 0) from the two cut faces of its piece."""
    return (HOLE_INSET_MM + HOLE_PITCH_MM * (index % HOLES_PER_ROW),
            HOLE_INSET_MM + HOLE_PITCH_MM * (index // HOLES_PER_ROW))


def coupon_probes(values: dict, fits: list[float]) -> tuple[tuple, list[tuple[str, tuple, bool]]]:
    """The upper corner of the coupon and (location, point, is solid) for probes at the named places of every piece."""
    wall, lip, lip_t, corner, height = (values[n] for n in ("wall", "lip", "lip_t", "corner", "H"))
    probes: list[tuple[str, tuple, bool]] = []
    x = right = 0.0
    depth = upper = 0.0
    for number, fit in enumerate(fits, start=1):
        side = corner + fit + wall + STRAIGHT_MM
        radius = corner + fit + wall
        under_lip = wall + height + 2 * fit
        top = under_lip + lip_t
        rim = under_lip + lip_t / 2
        middle = wall + height / 2 + fit
        along = side - STRAIGHT_MM / 2

        def add(location: str, u: float, v: float, z: float, solid: bool) -> None:
            probes.append((f"piece {number} {location}", (x + u, v, z), solid))

        add("floor", radius, radius, wall / 2, True)
        add("pocket above the floor", radius, radius, wall + _OFFSET, False)
        add("end along x", side - _TIGHT, side / 2, wall / 2, True)
        add("past the end along x", side + _TIGHT, side / 2, wall / 2, False)
        add("end along y", wall / 2, side - _TIGHT, middle, True)
        add("past the end along y", wall / 2, side + _TIGHT, middle, False)
        for u, v, swap in ((wall / 2, along, False), (along, wall / 2, True)):
            add("wall", u, v, middle, True)
            add("top of the wall", u, v, top - _TIGHT, True)
            add("above the wall", u, v, top + _TIGHT, False)

            def across(distance: float) -> tuple[float, float]:
                return (along, distance) if swap else (distance, along)

            add("outside the wall", *across(-_OFFSET), middle, False)
            add("pocket beside the wall", *across(wall + _OFFSET), middle, False)
            add("screen opening", *across(wall + lip + _OFFSET), rim, False)
            add("lip", *across(wall + lip / 2), rim, True)
            add("under the lip", *across(wall + lip / 2), under_lip - _TIGHT, False)
            add("lip underside", *across(wall + lip / 2), under_lip + _TIGHT, True)
        for location, reach, solid in (("outside the corner", radius + _OFFSET, False), ("corner", radius - _OFFSET, True)):
            d = radius - reach / math.sqrt(2)
            add(location, d, d, wall / 2, solid)
        for index in range(min(number + 1, MAX_PIECES)):
            du, dv = hole_inset(index)
            add(f"hole {index + 1}", side - du, side - dv, wall / 2, index >= number)
        right = x + side
        depth, upper = max(depth, side), max(upper, top)
        x = right + GAP_MM
    return (right, depth, upper), probes
