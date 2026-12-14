# Metrologie export: model ir-0001, template rect_block
# model status: determined, unverified (not an accuracy claim)
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# WARNING: PLACEHOLDER uncertainty. The sigma of L, W, H rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-block
# Level: parametric script (editable source). Not verified in the target tool.

# FIT COUPON: one end of the phone case per clearance, to try on an end of the phone. Piece k has k holes.
# It tries the width, not the length, and has no cut-outs.
# The clearances are choices to compare, not recommendations. Nothing here has been printed.
# A poor fit can also come from the corner radius, which was not measured.

from build123d import *

# ---- parameters (millimetres) ----
W = 50.02  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-W, uncertainty PLACEHOLDER (unverified)
H = 25.4  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-H, uncertainty PLACEHOLDER (unverified)

# ---- design constants: ASSUMED, not measured; edit freely ----
wall = 1.6  # ASSUMED: wall and back thickness
lip = 0.8  # ASSUMED: how far the rim folds over the screen edge (0 = no lip)
lip_t = 1.2  # ASSUMED: thickness of that rim
corner = 8  # ASSUMED: phone corner radius (not measured; check against the phone)
straight = 12  # ASSUMED: straight side wall kept past the corners
gap = 5  # ASSUMED: space between two pieces
hole = 2  # ASSUMED: diameter of the holes that number the pieces

# ---- clearances to compare: gap per side, positive = more clearance ----
fit_1 = -0.2  # piece 1
fit_2 = 0.1  # piece 2
fit_3 = 0.3  # piece 3

s_1 = corner + fit_1 + wall + straight
w_1 = W + 2 * fit_1 + 2 * wall
x_1 = 0
s_2 = corner + fit_2 + wall + straight
w_2 = W + 2 * fit_2 + 2 * wall
x_2 = x_1 + s_1 + gap
s_3 = corner + fit_3 + wall + straight
w_3 = W + 2 * fit_3 + 2 * wall
x_3 = x_2 + s_2 + gap

with BuildPart() as part:
    # piece 1: 1 hole(s), fit -0.2 mm
    with BuildSketch():
        with Locations((x_1 + s_1, w_1 / 2)):
            RectangleRounded(2 * s_1, w_1, corner + fit_1 + wall)
        with Locations((x_1, 0)):
            Rectangle(s_1, w_1, align=(Align.MIN, Align.MIN), mode=Mode.INTERSECT)
    extrude(amount=wall + H + 2 * fit_1 + lip_t)
    with BuildSketch(Plane.XY.offset(wall)):
        with Locations((x_1 + s_1, w_1 / 2)):
            RectangleRounded(2 * s_1 - 2 * wall, w_1 - 2 * wall, max(0.01, corner + fit_1))
        with Locations((x_1, 0)):
            Rectangle(s_1 + 1, w_1, align=(Align.MIN, Align.MIN), mode=Mode.INTERSECT)
    extrude(amount=H + 2 * fit_1, mode=Mode.SUBTRACT)
    with BuildSketch(Plane.XY.offset(wall - 0.01)):
        with Locations((x_1 + s_1, w_1 / 2)):
            RectangleRounded(2 * s_1 - 2 * wall - 2 * lip, w_1 - 2 * wall - 2 * lip, max(0.01, corner + fit_1 - lip))
        with Locations((x_1, 0)):
            Rectangle(s_1 + 1, w_1, align=(Align.MIN, Align.MIN), mode=Mode.INTERSECT)
    extrude(amount=wall + H + 2 * fit_1 + lip_t + 1, mode=Mode.SUBTRACT)
    with Locations((x_1 + s_1 - 2, w_1 / 2 + 0, -1)):
        Cylinder(hole / 2, wall + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
    # piece 2: 2 hole(s), fit 0.1 mm
    with BuildSketch():
        with Locations((x_2 + s_2, w_2 / 2)):
            RectangleRounded(2 * s_2, w_2, corner + fit_2 + wall)
        with Locations((x_2, 0)):
            Rectangle(s_2, w_2, align=(Align.MIN, Align.MIN), mode=Mode.INTERSECT)
    extrude(amount=wall + H + 2 * fit_2 + lip_t)
    with BuildSketch(Plane.XY.offset(wall)):
        with Locations((x_2 + s_2, w_2 / 2)):
            RectangleRounded(2 * s_2 - 2 * wall, w_2 - 2 * wall, max(0.01, corner + fit_2))
        with Locations((x_2, 0)):
            Rectangle(s_2 + 1, w_2, align=(Align.MIN, Align.MIN), mode=Mode.INTERSECT)
    extrude(amount=H + 2 * fit_2, mode=Mode.SUBTRACT)
    with BuildSketch(Plane.XY.offset(wall - 0.01)):
        with Locations((x_2 + s_2, w_2 / 2)):
            RectangleRounded(2 * s_2 - 2 * wall - 2 * lip, w_2 - 2 * wall - 2 * lip, max(0.01, corner + fit_2 - lip))
        with Locations((x_2, 0)):
            Rectangle(s_2 + 1, w_2, align=(Align.MIN, Align.MIN), mode=Mode.INTERSECT)
    extrude(amount=wall + H + 2 * fit_2 + lip_t + 1, mode=Mode.SUBTRACT)
    with Locations((x_2 + s_2 - 2, w_2 / 2 + 0, -1)):
        Cylinder(hole / 2, wall + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
    with Locations((x_2 + s_2 - 5.5, w_2 / 2 + 0, -1)):
        Cylinder(hole / 2, wall + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
    # piece 3: 3 hole(s), fit 0.3 mm
    with BuildSketch():
        with Locations((x_3 + s_3, w_3 / 2)):
            RectangleRounded(2 * s_3, w_3, corner + fit_3 + wall)
        with Locations((x_3, 0)):
            Rectangle(s_3, w_3, align=(Align.MIN, Align.MIN), mode=Mode.INTERSECT)
    extrude(amount=wall + H + 2 * fit_3 + lip_t)
    with BuildSketch(Plane.XY.offset(wall)):
        with Locations((x_3 + s_3, w_3 / 2)):
            RectangleRounded(2 * s_3 - 2 * wall, w_3 - 2 * wall, max(0.01, corner + fit_3))
        with Locations((x_3, 0)):
            Rectangle(s_3 + 1, w_3, align=(Align.MIN, Align.MIN), mode=Mode.INTERSECT)
    extrude(amount=H + 2 * fit_3, mode=Mode.SUBTRACT)
    with BuildSketch(Plane.XY.offset(wall - 0.01)):
        with Locations((x_3 + s_3, w_3 / 2)):
            RectangleRounded(2 * s_3 - 2 * wall - 2 * lip, w_3 - 2 * wall - 2 * lip, max(0.01, corner + fit_3 - lip))
        with Locations((x_3, 0)):
            Rectangle(s_3 + 1, w_3, align=(Align.MIN, Align.MIN), mode=Mode.INTERSECT)
    extrude(amount=wall + H + 2 * fit_3 + lip_t + 1, mode=Mode.SUBTRACT)
    with Locations((x_3 + s_3 - 2, w_3 / 2 + 0, -1)):
        Cylinder(hole / 2, wall + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
    with Locations((x_3 + s_3 - 5.5, w_3 / 2 + 0, -1)):
        Cylinder(hole / 2, wall + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
    with Locations((x_3 + s_3 - 9, w_3 / 2 + 0, -1)):
        Cylinder(hole / 2, wall + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
result = part.part
