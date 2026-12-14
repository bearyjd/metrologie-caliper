# Metrologie export: model ir-0001, template cylinder
# model status VERIFIED (accuracy class HOBBY_CAD)
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# Uncertainty budgets of all parameters are non-placeholder; this is still not an accuracy claim.
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-cylinder
# Level: parametric script (editable source). Not verified in the target tool.

from build123d import *

# ---- parameters (millimetres) ----
D = 30.01  # MEASURED, sigma 0.0098 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-D1+m-D2+m-D3, uncertainty GAUGE_BLOCK_CHECK
L = 100.03  # MEASURED, sigma 0.012 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L, uncertainty GAUGE_BLOCK_CHECK

with BuildPart() as part:
    Cylinder(D / 2, L, align=(Align.CENTER, Align.CENTER, Align.MIN))

result = part.part
# export_step(result, "ir-0001.step")  # build123d exporters on a workstation
