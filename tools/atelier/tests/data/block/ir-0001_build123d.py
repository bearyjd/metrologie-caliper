# Metrologie export: model ir-0001, template rect_block
# model status: determined, unverified (not an accuracy claim)
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# WARNING: PLACEHOLDER uncertainty. The sigma of L, W, H rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-block
# Level: parametric script (editable source). Not verified in the target tool.

from build123d import *

# ---- parameters (millimetres) ----
L = 80.12  # MEASURED, sigma 0.0189 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1+m-L2+m-L3, uncertainty PLACEHOLDER (unverified)
W = 50.02  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-W, uncertainty PLACEHOLDER (unverified)
H = 25.4  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-H, uncertainty PLACEHOLDER (unverified)

with BuildPart() as part:
    Box(L, W, H, align=(Align.MIN, Align.MIN, Align.MIN))

result = part.part
# export_step(result, "ir-0001.step")  # build123d exporters on a workstation
