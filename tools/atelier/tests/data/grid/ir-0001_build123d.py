# Metrologie export: model ir-0001, template rect_plate_hole_grid
# model status: determined, unverified (not an accuracy claim)
# SYNTHETIC DATA: readings were simulated or replayed from an invented trace; these are not measurements of a real part.
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# WARNING: PLACEHOLDER uncertainty. The sigma of L, W, T, d, ex, ey, sx, sy, x_0_0, y_0_0, d_0_0, x_1_0, y_1_0, d_1_0, x_2_0, y_2_0, d_2_0, x_0_1, y_0_1, d_0_1, x_1_1, y_1_1, d_1_1, x_2_1, y_2_1, d_2_1 rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-block
# Level: parametric script (editable source). Not verified in the target tool.

from build123d import *

# ---- parameters (millimetres) ----
L = 84.6  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
W = 46.2  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
T = 3.4  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
d = 4.7  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
ex = 8.3  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
ey = 7.1  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
sx = 31.5  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
sy = 29  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
x_0_0 = 8.3  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
y_0_0 = 7.1  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
d_0_0 = 4.7  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
x_1_0 = 39.8  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
y_1_0 = 7.1  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
d_1_0 = 4.7  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
x_2_0 = 71.3  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
y_2_0 = 7.1  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
d_2_0 = 4.7  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
x_0_1 = 8.3  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
y_0_1 = 36.1  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
d_0_1 = 4.7  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
x_1_1 = 39.8  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
y_1_1 = 36.1  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
d_1_1 = 4.7  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
x_2_1 = 71.3  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
y_2_1 = 36.1  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
d_2_1 = 4.7  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)

with BuildPart() as part:
    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))
    with Locations((ex, ey, -1)):
        Cylinder(d / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
    with Locations((ex + sx, ey, -1)):
        Cylinder(d / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
    with Locations((ex + 2 * sx, ey, -1)):
        Cylinder(d / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
    with Locations((ex, ey + sy, -1)):
        Cylinder(d / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
    with Locations((ex + sx, ey + sy, -1)):
        Cylinder(d / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
    with Locations((ex + 2 * sx, ey + sy, -1)):
        Cylinder(d / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

result = part.part
# export_step(result, "ir-0001.step")  # build123d exporters on a workstation
