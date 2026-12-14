# Metrologie export: model ir-0001, template cylinder_hollow_blind
# model status: determined, unverified (not an accuracy claim)
# SYNTHETIC DATA: readings were simulated or replayed from an invented trace; these are not measurements of a real part.
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# WARNING: PLACEHOLDER uncertainty. The sigma of D, L, Di, Hb rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
# ASSUMED geometry: the bore is coaxial with the outside, has a flat floor and opens at the top face z = L (none of these was measured).
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-block
# Level: parametric script (editable source). Not verified in the target tool.

from build123d import *

# ---- parameters (millimetres) ----
D = 31.6  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
L = 47.2  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
Di = 18.4  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
Hb = 29.8  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)

with BuildPart() as part:
    Cylinder(D / 2, L, align=(Align.CENTER, Align.CENTER, Align.MIN))
    with Locations((0, 0, L - Hb)):
        Cylinder(Di / 2, Hb + 1, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

result = part.part
# export_step(result, "ir-0001.step")  # build123d exporters on a workstation
