# Printable fixtures for Snapmaker U1 (WS-F)

Status: Phase 0 research, 2026-12-06. Companions: [INSTRUMENT_TRACKING.md](INSTRUMENT_TRACKING.md), [CALIBRATION.md](CALIBRATION.md), [VALIDATION.md](VALIDATION.md). `[n]` = [sources/WS-F.md](sources/WS-F.md). Labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE.

**Nothing here was printed or tested.** These are design requirements and recommendations derived from the printer's published specification, the calibration needs in [CALIBRATION.md](CALIBRATION.md), and general FDM knowledge.

---

## 1. Design philosophy: fixtures must be self-calibrating

### 1.1 What we know about the printer
Snapmaker U1 (official spec page [27], VERIFIED):
- Build volume 270 x 270 x 270 mm; 4 toolheads, 0.4 mm stainless-steel nozzle (hardened steel optional), max nozzle 300 degC; filament 1.75 mm with RFID.
- Base materials PLA, PETG, TPU, PVA, PCTG; ABS/ASA/PA/PC need the optional top cover (the printer is not described as enclosed).
- Flexible PEI steel sheet bed, heated to 100 degC; mesh bed levelling, input shaping, pressure advance, **automatic toolhead offset calibration**, toolhead-swap error detection; 2 MP chamber camera.
- **No dimensional accuracy or toolhead repeatability figure is published** on the specification page. A third-party review (top3dshop, search summary) says "up to +/-0.1 mm" on finished parts and "within 0.05 mm on PETG and TPU test prints"; treat as anecdotal [27].
- Layer height range 0.08–0.24 mm in one review; not on the official spec page [27].

The brief assumes FDM tolerance of ~+/-0.1–0.2 mm (§ assignment). That is 1–2 orders of magnitude worse than the caliper (0.01 mm resolution, ~0.02–0.03 mm accuracy) and comparable to the localisation error we hope to achieve (~0.5–1 mm). **Therefore a printed part is never an unmeasured reference.** Every printed part that enters a calibration or validation chain is either (a) *measured after printing* with the caliper (transfer artifact with stated uncertainty), or (b) *self-calibrated* by the software from observations (e.g. tag corner geometry, tag-to-jaw transform).

### 1.2 Failure modes to design around
| Mode | Detail | Design response |
|---|---|---|
| Dimensional error | Typical FDM over/under-sizing of holes (holes small by ~0.1–0.3 mm), elephant foot on the first layers, XY shrinkage of a few tenths of a percent — values are general FDM experience (PLAUSIBLE), not measured on a U1 | Print a **compensation coupon** (holes/pegs/steps) once per material, measure with the caliper, apply offsets in the parametric design |
| Warping | Large flat plates (200–270 mm) curl at corners in PLA/PETG; flatness may be several tenths of a mm over 250 mm (PLAUSIBLE) | Keep flat plates <= 150 mm, add ribs, print flat with brim, anneal if needed; **do not print intrinsic-calibration boards**; use paper on rigid flat stock |
| Creep | Sustained load slowly deforms PLA, strongly dependent on layer height, infill and pattern [23] (a PMC study on tensile creep of FDM PLA: layer height, infill % and infill pattern most influential; optimum 0.1 mm layer, 100% infill hexagonal) (VERIFIED as abstract-level finding). PLA's glass transition is roughly 55–65 degC (general knowledge, not re-verified): a phone stand in a hot car or sunlit window can soften | Avoid long-term preloaded joints in PLA; use PETG/PCTG for clamps and stands in warm places; use metal inserts and screws, not interference fits; design so that a deformed fixture is detected by the calibration check, not trusted |
| Layer-line anisotropy | Z strength lower, stair-stepping on slopes | Orient faces that touch the caliper or sit on the board in the XY plane; avoid thin Z-direction features |
| Multicolour registration | Toolhead offsets are auto-calibrated but their repeatability is **not published**; registration errors of ~0.05–0.2 mm between colours are plausible (HYPOTHESIS) | For fiducials, assume +/-0.1 mm corner position error; self-calibrate (CALIBRATION §4) |
| Surface gloss | Glossy PLA saturates in photos | Matte filament or matte clear coat; light diffusion |
| Thermal expansion | PLA ~ 6–7e-5 /K: 5 K ΔT over 100 mm ≈ 0.03–0.04 mm (PLAUSIBLE, typical literature values) — comparable to the caliper | Measure at ~20 degC, avoid body warmth; log temperature |

---

## 2. Fixture designs

### 2.1 Caliper tag mount ("roof bracket")
- **Purpose:** carry two (optionally three) AprilTag faces on the caliper beam for Level 4–6 tracking ([INSTRUMENT_TRACKING.md](INSTRUMENT_TRACKING.md) §5).
- **Requirements:**
  1. Two tag faces tilted +/-25–35 deg about the beam axis (non-coplanar, avoids the near-face-on weak zone), each face >= 31 mm print square for a 25 mm detection square (tag36h11 = 8x8 modules, 3.1 mm/module on a 25 mm detection square).
  2. Clamp that registers on the caliper's **ground reference edge and a flat on the beam** (two-point locator), tightened by one M3 screw into a heat-set insert or captured nut, with a thin elastomer pad to avoid marring; no contact with scale/sensor strip, battery door, data port or jaws; no obstruction of the slider's travel or the depth rod.
  3. Mass < ~10 g; centre of tag cluster <= ~40 mm from the jaw faces for outside mode (lever arm sensitivity, INSTRUMENT_TRACKING §4.3); placed on the beam, not the slider (see §5.1 there).
  4. Replaceable tag labels (matte paper or vinyl, 0.1–0.2 mm thick) on a printed carrier with a shallow recess; adhesive on both sides of the recess to maintain flatness.
  5. **Not assumed accurate:** remount repeatability expected 0.1–0.3 mm / 0.3–1 deg (HYPOTHESIS); the calibration takes < 2 min.
- **Parametrics:** caliper beam thickness, beam width, reference edge offset, tag sizes, tilt, standoff. One generic bracket cannot fit all calipers; make it a parametric script (OpenSCAD or CadQuery/build123d, WS-I) and ship profiles for the recommended calipers from WS-B.
- **Print:** PETG or PCTG (stiffness, heat), 0.16 mm layers, 4 perimeters, flat face down; matte surface if the tag is printed directly.
- **Variants:** (a) paper tag labels; (b) multicolour FDM tag plate (§3).

### 2.2 Calibration plate (board + touch seats)
Two parts, because intrinsic calibration needs a flat board but touch calibration needs 3D features:

1. **Board:** ChArUco on paper/vinyl, rigid flat backing (see [CALIBRATION.md](CALIBRATION.md) §5). A 3D-printed **frame** locates the backing and the A4 sheet, but is not the flatness reference.
2. **Touch plate (printed):** a stiff plate (<= 150 x 150 mm, 6–8 mm thick, ribbed) with:
   - 5–8 **conical seats** (60–90 deg cone, ~4 mm diameter, depth 2 mm) at known design coordinates; a ChArUco or tag patch printed beside/around so the plate frame is in the image;
   - a **datum corner** (two orthogonal ledges) to locate the caliper beam edge and measure `u`;
   - a **flat reference face** at the plate surface for jaw-face normal calibration;
   - a step gauge region (3 steps: 5, 10, 20 mm design) for depth/step calibration — values *measured* after printing and recorded;
   - optional magnetic or screw location to a baseboard.
3. **Scale/position of the seats are not trusted from the CAD:** the pivot-calibration solver estimates seat coordinates or the inter-seat distances are measured with the caliper (outside/inside jaws on the cone rims or on 3 mm ball-seat spheres) and entered as constraints.
- **Materials:** PETG, 0.12–0.16 mm layers, 100% infill for the seat region; anneal if the plate warps.
- **Evidence:** pivot-style calibration with commercial trackers yields ~0.25 mm precision [14] (DEMONSTRATED); our printed plate has comparable-or-worse feature accuracy but the solver absorbs seat position uncertainty.

### 2.3 Phone stand / fixed camera rig
- **Purpose:** hold the phone still at 250–400 mm above (or at an angle to) the work plane; no OIS-triggering vibration; reproducible height for calibration; leave the volume free for both hands.
- **Requirements:** ¼-20 UNC mount (standard tripod thread); camera aperture clear (the Pixel's camera bar is on the rear; the foldable can be used folded for a thicker rigid body; foldable dimensions not verified — design with adjustable clamp jaws); stiff column (**aluminium extrusion or carbon rod, not a long printed arm: printed arms sag and vibrate**); printed joints and base (PETG), 3 adjustable levelling feet; mounting holes to the baseboard that also holds the calibration plate/mat so camera-to-board geometry is repeatable; cable slot for charging.
- **Option:** off-the-shelf desktop boom stand/tripod + printed spring clamp with a ¼-20 insert. Decide with WS-J (UX) on whether hand-held operation is also supported (brief §8 says hands-free is desirable).
- **Validation:** vibration test: tap the desk, observe tag pose jitter (< 0.1 mm lateral at 300 mm) before accepting.

### 2.4 Turntable (photogrammetry and object-frame provider)
- **Purpose:** manual rotation of the object through known angles; a **ring of AprilTags/ChArUco** around the perimeter gives rotation angle and scale in every frame, independent of ARCore drift; also provides the object coordinate frame (Phase 3/5).
- **Design:** printed base + bearing (608 skate bearing) + disc; **24 detents (15 deg)** via a spring-loaded ball or a printed flexure; disc diameter 200–250 mm (fits the 270 mm bed only as a single piece <= 250 mm); 3 levelling feet; marker ring of tag36h11 (e.g. 12 tags x 20 mm detection squares) printed on paper over a recess, with scale verified with the caliper; a central ChArUco/AprilTag for the object frame; optional object clamps/putty pads.
- **Accuracy:** angular accuracy limited by detents (~0.2–0.5 deg; PLAUSIBLE) but the tags give the actual angle in each frame; the tag-ring scale accuracy is what matters for photogrammetry scale recovery.
- Print the disc in several pieces if warping is observed.

### 2.5 Reference block ("transfer artifact") — not a standard
- **Purpose:** exercise the whole pipeline (association, planning, sketches) with an object whose dimensions are known *after measurement*.
- **Design:** stepped block (L-shaped), through holes (3/6/8/10 mm), slots (6 mm), a cylinder boss (20 mm), chamfers; face spacing at 5/10/20 mm for association tests; dimensions engraved by recess; datum faces ground flat by sanding (print against glass for a flat bottom).
- **Rule:** dimensions of the printed block are **measured** with a micrometer/caliper and logged with uncertainty; the CAD nominal is irrelevant. Do **not** use it to verify caliper accuracy (use gauge blocks, [VALIDATION.md](VALIDATION.md) §3). It *can* validate the end-to-end pipeline against its own measured values (consistency, not trueness).
- **Material:** PETG, 100% infill, 0.12 mm layers; store flat to avoid creep; re-measure monthly.

### 2.6 Repeatability fixture
- **Purpose:** quantify caliper-plus-operator repeatability (jaw force, orientation) and the app's capture repeatability; run Gauge R&R ([VALIDATION.md](VALIDATION.md) §5).
- **Design:** a baseplate holding a gauge block / pin with **kinematic location** (3 balls and a flat, or V-groove); a caliper cradle with a hard stop that fixes position along the block; optional: a spring-loaded or weighted jaw-force device (e.g. a kitchen-scale reading or a $-level load cell, HX711-type, flagged as to-be-evaluated) to hold jaw force at 3–5 N; indexing disc to rotate the block to 0/15/30/45/60 deg in-plane for cosine-error tests.
- **Tolerance note:** the fixture only needs *repeatable* location, not accurate location; its own error enters as part of reproducibility and is measured.

---

## 3. Printed tags: multicolour FDM vs paper

| Aspect | Paper/vinyl label on printed carrier | Multicolour FDM tag (Snapmaker U1, black + white) |
|---|---|---|
| Feature size | 25 mm detection square: 3.1 mm/module (tag36h11) — trivial for a laser/inkjet; for FDM > 7 nozzle diameters per module | Same: 3.1 mm = ~8 nozzle widths; line-width 0.4–0.45 mm gives good edges |
| Edge sharpness / contrast | Excellent on matte paper; contrast depends on toner/paper | Edge position defined by extrusion path; colour bleeding at toolhead swaps (no data); matte black/white PLA contrast probably adequate (HYPOTHESIS) |
| Geometry accuracy | Printer scale error 0.1–0.5% (needs re-measure [21]); non-uniform stretch; paper expands with humidity | +/-0.1–0.2 mm general FDM; colour registration error unknown; shrinkage; corner rounding of ~0.2 mm (nozzle radius) biases corners inward |
| Flatness | Excellent if bonded to a flat carrier; wrinkling possible | Printed flat on the bed gives a flat top, but first-layer bottoms warp; top surface patterns visible (use "ironing" and matte top) |
| Gloss | Matte paper good; glossy photo paper bad | Glossy PLA is bad; use matte filament |
| Cost / repeatability | Cheap and reprintable in seconds; replaceable | Needs 4 toolheads/colour changes; each mount stays unique |
| Durability | Scratches, grease from hands | Robust, not removable; can't "correct" a printed error |
| Self-calibration | Required (CALIBRATION §4) | Required, same procedure |

**Evidence:** none gathered by me on the accuracy of printed-FDM fiducials. D-POINT used printed ArUco paper markers glued onto a 3D-printed stylus and ran a marker-calibration script [8] (DEMONSTRATED recipe). **Recommendation:** default to paper/vinyl label on a rigid printed carrier with in-situ geometry calibration; include "FDM multicolour tag" as an experiment (Exp 13 variant) to measure its jitter and bias relative to a paper tag on the same carrier.

---

## 4. Licence recommendation (needs WS-L confirmation)

| Content | Recommended | Rationale / evidence |
|---|---|---|
| Android app and companion code | AGPL-3.0 (brief §3) | Project principle |
| Fixture generator scripts (OpenSCAD/CadQuery/build123d), tag-generation scripts | AGPL-3.0 (same as code) | They are software; keeps one regime |
| Mechanical source designs (CAD/STEP, printable STL/3MF) | **CERN-OHL-S-2.0** (strongly reciprocal open-hardware licence) *or* CC-BY-SA-4.0 | CERN-OHL-S is written for hardware designs; **I could not verify its text, compatibilities or AGPL interaction in this session**. CC BY-SA 4.0 is verified (Creative Commons) to be **one-way compatible with GPLv3** (adaptations may be relicensed under GPLv3, not the reverse; no future GPL versions); I found no confirmation of AGPL compatibility [19]. |
| Documentation, images, printable instructions | CC-BY-SA-4.0 | Standard for documentation |
| Third-party tag artwork (apriltag-imgs) | Follow upstream | AprilTag library is BSD-2-Clause, requiring retention of the copyright notice and disclaimer in redistributions [4]; the licence of `apriltag-imgs` was not checked |

Caveats: licensing hardware that is *printed* is a legal grey area (copyrightability of functional shapes); that is WS-L's remit. Practical rule: keep STL/STEP outputs together with the licence text and source generator in the repository.

---

## 5. Prioritised build list

1. **Calibration plate + ChArUco on rigid backing** (needed by Exp 13/14).
2. **Caliper roof bracket v0** (paper tags) — needed for Exp 13.
3. **Phone stand** (commercial boom + printed clamp).
4. Reference block and compensation coupon.
5. Repeatability fixture.
6. Turntable (needed when photogrammetry experiments start — WS-E).

---

## Recommendations

1. Treat every printed fixture as unmeasured until measured; implement calibration in software; never ship a fixture that relies on printed accuracy for correctness.
2. Use paper/vinyl tag labels on a rigid printed carrier as the default; test the U1 multicolour tag as an experiment.
3. Use paper-on-rigid-backing ChArUco for intrinsic calibration; print only carriers, touch plates and stands. Keep printed flat plates <= 150 mm.
4. Print a compensation coupon for each material; apply offsets parametrically; remeasure every print with the caliper and store measured values in the fixture record.
5. Use PETG/PCTG for anything load-bearing, warm-exposed or clamped; reserve PLA for light, non-structural parts; avoid creep-prone preloads; use heat-set inserts.
6. Build the stand around a stiff non-printed column; vibration-test before use.
7. License: AGPL-3.0 for software/generators; CERN-OHL-S-2.0 (or CC BY-SA 4.0) for mechanical designs; confirm with WS-L.

## Open questions / unverified

- No measured U1 dimensional accuracy, colour registration or flatness; the ±0.1–0.2 mm figure is the brief's, the third-party ±0.1 mm/±0.05 mm is anecdotal.
- No test of FDM-printed fiducial jitter/bias; no test of glare behaviour of the filament in use.
- CERN-OHL-S-2.0 text and compatibility not verified; AGPL vs CC BY-SA 4.0 compatibility not verified.
- Pixel 10 Pro Fold dimensions/camera-bar geometry for the stand clamp not obtained.
- Remount repeatability of a clamp bracket on commodity calipers (0.1–0.3 mm assumed).
- Dimensions/shape of the "recommended calipers" from WS-B unknown; bracket parametrics depend on them.
- Paper dimensional stability under humidity not measured.
