# Metrologie export: model ir-0001, template rect_block
# model status: determined, unverified (not an accuracy claim)
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# WARNING: PLACEHOLDER uncertainty. The sigma of L, W, H rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-block
# Level: parametric script (editable source). Not verified in the target tool.

# PHONE CASE: L = phone length, W = phone width, H = phone thickness (sources are named at each parameter).
# Corner radius and cut-outs below were sketched on a photo and scaled by the caliper L and W: ESTIMATED, not measured.
# Fit is untested until a print has been tried on the phone; adjust fit and print again.

from build123d import *

# ---- parameters (millimetres) ----
L = 80.12  # MEASURED, sigma 0.0189 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1+m-L2+m-L3, uncertainty PLACEHOLDER (unverified)
W = 50.02  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-W, uncertainty PLACEHOLDER (unverified)
H = 25.4  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-H, uncertainty PLACEHOLDER (unverified)

# ---- design constants: ASSUMED, not measured; edit freely ----
fit = 0.3  # ASSUMED: gap on each side between phone and case
wall = 1.6  # ASSUMED: wall and back thickness
lip = 0.8  # ASSUMED: how far the rim folds over the screen edge (0 = no lip)
lip_t = 1.2  # ASSUMED: thickness of that rim
corner = 9.5  # ESTIMATED from a photo (not measured)
cut_margin = 1.0  # ASSUMED: extra room around every cut-out

cav_l = L + 2 * fit
cav_w = W + 2 * fit
out_l = cav_l + 2 * wall
out_w = cav_w + 2 * wall
total_h = wall + H + 2 * fit + lip_t
cx = out_l / 2
cy = out_w / 2
open_l = cav_l - 2 * lip
open_w = cav_w - 2 * lip
# corner radii, limited to what each rectangle can take
outer_r = max(0.01, min(corner + fit + wall, min(out_l, out_w) / 2 - 0.01))
pocket_r = max(0.01, min(corner + fit, min(cav_l, cav_w) / 2 - 0.01))
open_r = max(0.01, min(max(0.01, corner + fit - lip), min(open_l, open_w) / 2 - 0.01))

with BuildPart() as part:
    with BuildSketch():
        with Locations((cx, cy)):
            RectangleRounded(out_l, out_w, outer_r)
    extrude(amount=total_h)
    # pocket for the phone
    with BuildSketch(Plane.XY.offset(wall)):
        with Locations((cx, cy)):
            RectangleRounded(cav_l, cav_w, pocket_r)
    extrude(amount=H + 2 * fit, mode=Mode.SUBTRACT)
    # screen opening, smaller than the pocket by the lip
    with BuildSketch(Plane.XY.offset(wall - 0.01)):
        with Locations((cx, cy)):
            RectangleRounded(open_l, open_w, open_r)
    extrude(amount=total_h + 1, mode=Mode.SUBTRACT)
    # CAMERA
    with Locations((cx - -15 - cut_margin, cy - -5 - cut_margin, -1)):
        Box((cx - -35 + cut_margin) - (cx - -15 - cut_margin), (cy - -20 + cut_margin) - (cy - -5 - cut_margin), wall + 2, align=(Align.MIN, Align.MIN, Align.MIN), mode=Mode.SUBTRACT)
    # BUTTON
    with Locations((-1, cy - 0 - cut_margin, wall)):
        Box((wall + max(fit + 1, lip + 0.5)) + 1, (cy - -12 + cut_margin) - (cy - 0 - cut_margin), total_h, align=(Align.MIN, Align.MIN, Align.MIN), mode=Mode.SUBTRACT)
    # BUTTON
    with Locations((cav_l + 2 * wall - (wall + max(fit + 1, lip + 0.5)), cy - 6 - cut_margin, wall)):
        Box((wall + max(fit + 1, lip + 0.5)) + 1, (cy - -6 + cut_margin) - (cy - 6 - cut_margin), total_h, align=(Align.MIN, Align.MIN, Align.MIN), mode=Mode.SUBTRACT)
    # PORT
    with Locations((cx - 5 - cut_margin, -1, wall)):
        Box((cx - -5 + cut_margin) - (cx - 5 - cut_margin), (wall + max(fit + 1, lip + 0.5)) + 1, total_h, align=(Align.MIN, Align.MIN, Align.MIN), mode=Mode.SUBTRACT)
    # SPEAKER
    with Locations((cx - 20 - cut_margin, cav_w + 2 * wall - (wall + max(fit + 1, lip + 0.5)), wall)):
        Box((cx - 10 + cut_margin) - (cx - 20 - cut_margin), (wall + max(fit + 1, lip + 0.5)) + 1, total_h, align=(Align.MIN, Align.MIN, Align.MIN), mode=Mode.SUBTRACT)
result = part.part
