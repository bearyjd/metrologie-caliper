# Metrologie export: model ir-0001, template slot_plate
# model status: determined, unverified (not an accuracy claim)
# SYNTHETIC DATA: readings were simulated or replayed from an invented trace; these are not measurements of a real part.
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# WARNING: PLACEHOLDER uncertainty. The sigma of L, W, T, sw, sl, ex, ey rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
# ASSUMED geometry: the slot has semicircular ends, runs straight along x and goes through the plate (none of these was measured).
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-block
# Level: parametric script (editable source). Not verified in the target tool.

from build123d import *

# ---- parameters (millimetres) ----
L = 40  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
W = 10  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
T = 3  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
sw = 9.998  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
sl = 39.998  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
ex = 0.001  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
ey = 0.001  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)

with BuildPart() as part:
    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))
    with BuildSketch(Plane.XY.offset(-1)):
        with Locations((ex + sl / 2, ey + sw / 2)):
            SlotOverall(sl, sw)
    extrude(amount=T + 2, mode=Mode.SUBTRACT)

result = part.part
# export_step(result, "ir-0001.step")  # build123d exporters on a workstation
