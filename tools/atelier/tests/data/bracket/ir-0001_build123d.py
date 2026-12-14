# Metrologie export: model ir-0001, template l_bracket
# model status: determined, unverified (not an accuracy claim)
# SYNTHETIC DATA: readings were simulated or replayed from an invented trace; these are not measurements of a real part.
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# WARNING: PLACEHOLDER uncertainty. The sigma of A, B, Wd, t1, t2 rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
# ASSUMED geometry: the two legs are flat, meet at a right angle in sharp corners, are both Wd wide and have no fillet, chamfer, gusset or hole (none of this was measured).
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-block
# Level: parametric script (editable source). Not verified in the target tool.

from build123d import *

# ---- parameters (millimetres) ----
A = 52.4  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
B = 37.9  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
Wd = 24.6  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
t1 = 3.2  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
t2 = 4.1  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)

with BuildPart() as part:
    with BuildSketch():
        Polygon((0, 0), (A, 0), (A, t1), (t2, t1), (t2, B), (0, B), align=(Align.NONE, Align.NONE))
    extrude(amount=Wd)

result = part.part
# export_step(result, "ir-0001.step")  # build123d exporters on a workstation
