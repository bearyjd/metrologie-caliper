package io.github.bearyjd.metrologie.export

/** Golden outputs for the synthetic fixture projects (reviewed by hand; regenerate only with a reviewed diff). */
internal object Golden {
    val openScadPlate: String = """// Metrologie export: model ir-0001, template rect_plate_4_holes
// model status: determined, unverified (not an accuracy claim)
// Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
// WARNING: PLACEHOLDER uncertainty. The sigma of L, W, T, d, ex, px rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
// Assumptions: EQUAL_DIAMETER on d (UNTESTED)
// Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-plate
// ey = ex is an ASSUMED layout convention (the model has no y-edge parameter): rows at y = ey and y = W - ey.
// Level: parametric script (editable source). Not verified in the target tool.

// ---- parameters (millimetres) ----
L = 60.12;  // MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L, uncertainty PLACEHOLDER (unverified)
W = 40.05;  // MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-W, uncertainty PLACEHOLDER (unverified)
T = 6;  // MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-T, uncertainty PLACEHOLDER (unverified)
d = 8.01;  // MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-d+as-equal-d, uncertainty PLACEHOLDER (unverified)
ex = 10.985;  // INFERRED, sigma 0.0327 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-ex+m-d, uncertainty PLACEHOLDER (unverified)
px = 20.03;  // INFERRED, sigma 0.0327 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-px+m-d, uncertainty PLACEHOLDER (unverified)
ey = ex;  // ASSUMED (layout convention): y edge margin equals ex

${'$'}fn = 64;  // matches the on-device mesh chord tolerance of 0.005 mm

difference() {
    cube([L, W, T]);
    for (p = [[ex, ey], [ex + px, ey], [ex, W - ey], [ex + px, W - ey]])
        translate([p[0], p[1], -1]) cylinder(d = d, h = T + 2);
}""" + "\n"

    val cadQueryPlate: String = """# Metrologie export: model ir-0001, template rect_plate_4_holes
# model status: determined, unverified (not an accuracy claim)
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# WARNING: PLACEHOLDER uncertainty. The sigma of L, W, T, d, ex, px rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
# Assumptions: EQUAL_DIAMETER on d (UNTESTED)
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-plate
# ey = ex is an ASSUMED layout convention (the model has no y-edge parameter): rows at y = ey and y = W - ey.
# Level: parametric script (editable source). Not verified in the target tool.

import cadquery as cq

# ---- parameters (millimetres) ----
L = 60.12  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L, uncertainty PLACEHOLDER (unverified)
W = 40.05  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-W, uncertainty PLACEHOLDER (unverified)
T = 6  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-T, uncertainty PLACEHOLDER (unverified)
d = 8.01  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-d+as-equal-d, uncertainty PLACEHOLDER (unverified)
ex = 10.985  # INFERRED, sigma 0.0327 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-ex+m-d, uncertainty PLACEHOLDER (unverified)
px = 20.03  # INFERRED, sigma 0.0327 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-px+m-d, uncertainty PLACEHOLDER (unverified)
ey = ex  # ASSUMED (layout convention): y edge margin equals ex

hole_points = [(ex, ey), (ex + px, ey), (ex, W - ey), (ex + px, W - ey)]

result = (
    cq.Workplane("XY")
    .box(L, W, T, centered=False)
    .faces(">Z")
    .workplane(centerOption="ProjectedOrigin")
    .pushPoints(hole_points)
    .hole(d)
)

# cq.exporters.export(result, "ir-0001.step")  # STEP/STL/3MF via CadQuery on a workstation""" + "\n"

    val build123dPlate: String = """# Metrologie export: model ir-0001, template rect_plate_4_holes
# model status: determined, unverified (not an accuracy claim)
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# WARNING: PLACEHOLDER uncertainty. The sigma of L, W, T, d, ex, px rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
# Assumptions: EQUAL_DIAMETER on d (UNTESTED)
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-plate
# ey = ex is an ASSUMED layout convention (the model has no y-edge parameter): rows at y = ey and y = W - ey.
# Level: parametric script (editable source). Not verified in the target tool.

from build123d import *

# ---- parameters (millimetres) ----
L = 60.12  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L, uncertainty PLACEHOLDER (unverified)
W = 40.05  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-W, uncertainty PLACEHOLDER (unverified)
T = 6  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-T, uncertainty PLACEHOLDER (unverified)
d = 8.01  # MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-d+as-equal-d, uncertainty PLACEHOLDER (unverified)
ex = 10.985  # INFERRED, sigma 0.0327 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-ex+m-d, uncertainty PLACEHOLDER (unverified)
px = 20.03  # INFERRED, sigma 0.0327 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-px+m-d, uncertainty PLACEHOLDER (unverified)
ey = ex  # ASSUMED (layout convention): y edge margin equals ex

hole_points = [(ex, ey, -1), (ex + px, ey, -1), (ex, W - ey, -1), (ex + px, W - ey, -1)]

with BuildPart() as part:
    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))
    with Locations(*hole_points):
        Cylinder(d / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

result = part.part
# export_step(result, "ir-0001.step")  # build123d exporters on a workstation""" + "\n"

    val openScadBlock: String = """// Metrologie export: model ir-0001, template rect_block
// model status: determined, unverified (not an accuracy claim)
// Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
// WARNING: PLACEHOLDER uncertainty. The sigma of L, W, H rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
// Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-block
// Level: parametric script (editable source). Not verified in the target tool.

// ---- parameters (millimetres) ----
L = 80.12;  // MEASURED, sigma 0.0189 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L1+m-L2+m-L3, uncertainty PLACEHOLDER (unverified)
W = 50.02;  // MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-W, uncertainty PLACEHOLDER (unverified)
H = 25.4;  // MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-H, uncertainty PLACEHOLDER (unverified)

cube([L, W, H]);""" + "\n"

    val cadQueryCylinder: String = """# Metrologie export: model ir-0001, template cylinder
# model status VERIFIED (accuracy class HOBBY_CAD)
# Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
# Uncertainty budgets of all parameters are non-placeholder; this is still not an accuracy claim.
# Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-cylinder
# Level: parametric script (editable source). Not verified in the target tool.

import cadquery as cq

# ---- parameters (millimetres) ----
D = 30.01  # MEASURED, sigma 0.0098 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-D1+m-D2+m-D3, uncertainty GAUGE_BLOCK_CHECK
L = 100.03  # MEASURED, sigma 0.012 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001), evidence m-L, uncertainty GAUGE_BLOCK_CHECK

result = cq.Workplane("XY").circle(D / 2).extrude(L)

# cq.exporters.export(result, "ir-0001.step")  # STEP/STL/3MF via CadQuery on a workstation""" + "\n"

    val svgBlock: String = """<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="371.32mm" height="141.52mm" viewBox="0 0 371.32 141.52">
<title>rect_block</title>
<desc>Metrologie export: model ir-0001, template rect_block
model status: determined, unverified (not an accuracy claim)
Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.
WARNING: PLACEHOLDER uncertainty. The sigma of L, W, H rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.
Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-block
* PLACEHOLDER uncertainty: unverified</desc>
<g id="OUTLINE" stroke="#000000" fill="none" stroke-width="0.25" font-family="monospace">
<line x1="73.3" y1="113.52" x2="153.42" y2="113.52"/>
<line x1="153.42" y1="113.52" x2="153.42" y2="63.5"/>
<line x1="153.42" y1="63.5" x2="73.3" y2="63.5"/>
<line x1="73.3" y1="63.5" x2="73.3" y2="113.52"/>
<line x1="193.42" y1="113.52" x2="218.82" y2="113.52"/>
<line x1="218.82" y1="113.52" x2="218.82" y2="63.5"/>
<line x1="218.82" y1="63.5" x2="193.42" y2="63.5"/>
<line x1="193.42" y1="63.5" x2="193.42" y2="113.52"/>
</g>
<g id="MEASURED" stroke="#0044cc" fill="none" stroke-width="0.25" font-family="monospace">
<line x1="73.3" y1="114.52" x2="73.3" y2="125.02"/>
<line x1="153.42" y1="114.52" x2="153.42" y2="125.02"/>
<line x1="73.3" y1="123.52" x2="153.42" y2="123.52"/>
<line x1="73.3" y1="123.52" x2="75.3" y2="123.02"/>
<line x1="73.3" y1="123.52" x2="75.3" y2="124.02"/>
<line x1="153.42" y1="123.52" x2="151.42" y2="124.02"/>
<line x1="153.42" y1="123.52" x2="151.42" y2="123.02"/>
<text x="73.3" y="128.02" font-size="3" fill="#0044cc" stroke="none">L 80.12 mm MEASURED s=0.0189 *</text>
<line x1="72.3" y1="113.52" x2="61.8" y2="113.52"/>
<line x1="72.3" y1="63.5" x2="61.8" y2="63.5"/>
<line x1="63.3" y1="113.52" x2="63.3" y2="63.5"/>
<line x1="63.3" y1="113.52" x2="62.8" y2="111.52"/>
<line x1="63.3" y1="113.52" x2="63.8" y2="111.52"/>
<line x1="63.3" y1="63.5" x2="63.8" y2="65.5"/>
<line x1="63.3" y1="63.5" x2="62.8" y2="65.5"/>
<text x="6" y="90.01" font-size="3" fill="#0044cc" stroke="none">W 50.02 mm MEASURED s=0.0231 *</text>
<line x1="193.42" y1="114.52" x2="193.42" y2="125.02"/>
<line x1="218.82" y1="114.52" x2="218.82" y2="125.02"/>
<line x1="193.42" y1="123.52" x2="218.82" y2="123.52"/>
<line x1="193.42" y1="123.52" x2="195.42" y2="123.02"/>
<line x1="193.42" y1="123.52" x2="195.42" y2="124.02"/>
<line x1="218.82" y1="123.52" x2="216.82" y2="124.02"/>
<line x1="218.82" y1="123.52" x2="216.82" y2="123.02"/>
<text x="187.42" y="128.02" font-size="3" fill="#0044cc" stroke="none">H 25.4 mm MEASURED s=0.0231 *</text>
</g>
<g id="ESTIMATED" stroke="#cc0000" fill="none" stroke-width="0.25" font-family="monospace">
<text x="73.3" y="13.5" font-size="3" fill="#cc0000" stroke="none">model status: determined, unverified (not an accuracy claim)</text>
<text x="73.3" y="22.5" font-size="3" fill="#cc0000" stroke="none">WARNING: PLACEHOLDER uncertainty. The sigma of L, W, H rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.</text>
</g>
<g id="NOTES" stroke="#666666" fill="none" stroke-width="0.25" font-family="monospace">
<text x="193.42" y="60.5" font-size="3" fill="#666666" stroke="none">side view</text>
<text x="73.3" y="135.52" font-size="3" fill="#666666" stroke="none">plan view</text>
<text x="73.3" y="9" font-size="3" fill="#666666" stroke="none">Metrologie export: model ir-0001, template rect_block</text>
<text x="73.3" y="18" font-size="3" fill="#666666" stroke="none">Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.</text>
<text x="73.3" y="27" font-size="3" fill="#666666" stroke="none">Estimator estimator-0.0.0-fixture, generated 2026-12-06T14:00:20.100Z, geometry program gp-block</text>
<text x="73.3" y="31.5" font-size="3" fill="#666666" stroke="none">* PLACEHOLDER uncertainty: unverified</text>
</g>
</svg>""" + "\n"

}
