# Metrologie export: model ir-0001, template rect_plate_4_holes
# model status: determined, unverified (not an accuracy claim)
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# WARNING: PLACEHOLDER uncertainty. The sigma of L, W, T, d, ex, px, ey, py rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
# Assumptions: EQUAL_DIAMETER on d (UNTESTED)
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-plate
# Level: parametric script (editable source). Not verified in the target tool.

from build123d import *

# ---- parameters (millimetres) ----
L = 60.12  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L, uncertainty PLACEHOLDER (unverified)
W = 40.05  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-W, uncertainty PLACEHOLDER (unverified)
T = 6  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-T, uncertainty PLACEHOLDER (unverified)
d = 8.01  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-d+as-equal-d, uncertainty PLACEHOLDER (unverified)
ex = 10.985  # INFERRED, sigma 0.0327 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-ex+m-d, uncertainty PLACEHOLDER (unverified)
px = 20.03  # INFERRED, sigma 0.0327 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-px+m-d, uncertainty PLACEHOLDER (unverified)
ey = 9.5  # INFERRED, sigma 0.0327 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-ex+m-d, uncertainty PLACEHOLDER (unverified)
py = 19.25  # INFERRED, sigma 0.0327 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-ex+m-d, uncertainty PLACEHOLDER (unverified)

hole_points = [(ex, ey, -1), (ex + px, ey, -1), (ex, ey + py, -1), (ex + px, ey + py, -1)]

with BuildPart() as part:
    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))
    with Locations(*hole_points):
        Cylinder(d / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

result = part.part
# export_step(result, "ir-0001.step")  # build123d exporters on a workstation
