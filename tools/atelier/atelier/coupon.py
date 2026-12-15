"""What the fit coupon is, derived from its parameters and constants, independently of the script.

One piece per clearance, in a row along x with a gap between them. A piece is one end of a phone case with its back on
z = 0: the end wall and the two side walls, clipped `straight` past the outer corner arcs. Piece k (from 1) has k holes
through its floor, in rows of three counted from the cut face and from the middle of the width.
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
_TIGHT = 0.05
"""For flat faces whose place depends on the clearance, which the device mesh puts where the script does."""


def hole_inset(index: int) -> tuple[float, float]:
    """Distance of hole `index` (from 0) from the cut face of its piece, and from the middle of its width."""
    return (HOLE_INSET_MM + HOLE_PITCH_MM * (index % HOLES_PER_ROW), HOLE_PITCH_MM * (index // HOLES_PER_ROW))


def coupon_probes(values: dict, fits: list[float]) -> tuple[tuple, list[tuple[str, tuple, bool]]]:
    """The upper corner of the coupon and (location, point, is solid) for probes at the named places of every piece."""
    phone, wall, lip, lip_t, corner, height = (values[n] for n in ("W", "wall", "lip", "lip_t", "corner", "H"))
    probes: list[tuple[str, tuple, bool]] = []
    x = right = 0.0
    widest = upper = 0.0
    for number, fit in enumerate(fits, start=1):
        side = corner + fit + wall + STRAIGHT_MM
        width = phone + 2 * fit + 2 * wall
        radius = corner + fit + wall
        under_lip = wall + height + 2 * fit
        top = under_lip + lip_t
        rim = under_lip + lip_t / 2
        middle = wall + height / 2 + fit
        along = side - STRAIGHT_MM / 2
        # A place of the floor past the corner arcs, beside a side wall: clear of every wall and hole at any size.
        floor = (max(radius, wall + lip) + _OFFSET, wall + _OFFSET)

        def add(location: str, u: float, v: float, z: float, solid: bool) -> None:
            probes.append((f"piece {number} {location}", (x + u, v, z), solid))

        add("floor", *floor, wall / 2, True)
        add("top of the floor", *floor, wall - _TIGHT, True)
        add("pocket above the floor", *floor, wall + _TIGHT, False)
        add("end along x", side - _TIGHT, floor[1], wall / 2, True)
        add("past the end along x", side + _TIGHT, floor[1], wall / 2, False)
        # The three walls, each at a point `depth` in from its outer face.
        for name, at in (
            ("end wall", lambda depth: (depth, width / 2)),  # its middle is straight at any radius
            ("low side wall", lambda depth: (along, depth)),
            ("high side wall", lambda depth: (along, width - depth)),
        ):
            add(name, *at(wall / 2), middle, True)
            add(f"top of the {name}", *at(wall / 2), top - _TIGHT, True)
            add(f"above the {name}", *at(wall / 2), top + _TIGHT, False)
            add(f"outside the {name}", *at(-_OFFSET), middle, False)
            add(f"face of the {name}", *at(wall - _TIGHT), middle, True)
            add(f"pocket beside the {name}", *at(wall + _TIGHT), middle, False)
            add(f"lip of the {name}", *at(wall + lip / 2), rim, True)
            add(f"edge of the lip of the {name}", *at(wall + lip - _TIGHT), rim, True)
            add(f"screen opening beside the {name}", *at(wall + lip + _TIGHT), rim, False)
            add(f"under the lip of the {name}", *at(wall + lip / 2), under_lip - _TIGHT, False)
            add(f"underside of the lip of the {name}", *at(wall + lip / 2), under_lip + _TIGHT, True)
        for location, reach, solid in (("outside the corner", radius + _OFFSET, False), ("corner", radius - _OFFSET, True)):
            d = radius - reach / math.sqrt(2)
            add(f"low {location}", d, d, wall / 2, solid)
            add(f"high {location}", d, width - d, wall / 2, solid)
        for index in range(min(number + 1, MAX_PIECES)):
            du, dv = hole_inset(index)
            add(f"hole {index + 1}", side - du, width / 2 + dv, wall / 2, index >= number)
        right = x + side
        widest, upper = max(widest, width), max(upper, top)
        x = right + GAP_MM
    return (right, widest, upper), probes
