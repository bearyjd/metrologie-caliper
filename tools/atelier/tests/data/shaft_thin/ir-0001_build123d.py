# Metrologie export: model ir-0001, template stepped_shaft_8
# model status: determined, unverified (not an accuracy claim)
# SYNTHETIC DATA: readings were simulated or replayed from an invented trace; these are not measurements of a real part.
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# WARNING: PLACEHOLDER uncertainty. The sigma of D_1, l_1, D_2, l_2, D_3, l_3, D_4, l_4, D_5, l_5, D_6, l_6, D_7, l_7, D_8, l_8 rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
# ASSUMED geometry: the steps are round and coaxial and meet at flat square shoulders with no chamfer, fillet or groove (none of this was measured).
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-block
# Level: parametric script (editable source). Not verified in the target tool.

from build123d import *

# ---- parameters (millimetres) ----
D_1 = 12  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
l_1 = 2.5  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
D_2 = 11.998  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
l_2 = 0.001  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
D_3 = 12  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
l_3 = 0.001  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
D_4 = 11.998  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
l_4 = 0.001  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
D_5 = 12  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
l_5 = 0.001  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
D_6 = 11.998  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
l_6 = 0.001  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
D_7 = 12  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
l_7 = 0.001  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
D_8 = 11.998  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)
l_8 = 2.5  # MEASURED, sigma 0.02 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1, uncertainty PLACEHOLDER (unverified)

with BuildPart() as part:
    Cylinder(D_1 / 2, l_1, align=(Align.CENTER, Align.CENTER, Align.MIN))
    with Locations((0, 0, l_1)):
        Cylinder(D_2 / 2, l_2, align=(Align.CENTER, Align.CENTER, Align.MIN))
    with Locations((0, 0, l_1 + l_2)):
        Cylinder(D_3 / 2, l_3, align=(Align.CENTER, Align.CENTER, Align.MIN))
    with Locations((0, 0, l_1 + l_2 + l_3)):
        Cylinder(D_4 / 2, l_4, align=(Align.CENTER, Align.CENTER, Align.MIN))
    with Locations((0, 0, l_1 + l_2 + l_3 + l_4)):
        Cylinder(D_5 / 2, l_5, align=(Align.CENTER, Align.CENTER, Align.MIN))
    with Locations((0, 0, l_1 + l_2 + l_3 + l_4 + l_5)):
        Cylinder(D_6 / 2, l_6, align=(Align.CENTER, Align.CENTER, Align.MIN))
    with Locations((0, 0, l_1 + l_2 + l_3 + l_4 + l_5 + l_6)):
        Cylinder(D_7 / 2, l_7, align=(Align.CENTER, Align.CENTER, Align.MIN))
    with Locations((0, 0, l_1 + l_2 + l_3 + l_4 + l_5 + l_6 + l_7)):
        Cylinder(D_8 / 2, l_8, align=(Align.CENTER, Align.CENTER, Align.MIN))

result = part.part
# export_step(result, "ir-0001.step")  # build123d exporters on a workstation
