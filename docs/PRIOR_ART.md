# Prior art: academic, patent and hobbyist work, WS-A

Date of research: 2026-12-06. Source numbers [n] refer to docs/sources/WS-A.md. Labels: VERIFIED (read primary text/code), DEMONSTRATED, PLAUSIBLE, HYPOTHESIS, FUTURE. Many academic items below were seen only as search summaries or abstracts; each is tagged "abstract/snippet only" where I did not read the full text. Nothing here has been independently reproduced.

## 1. Physical measuring instruments linked to CAD and AR

| Work | What it shows | Evidence level |
|---|---|---|
| SPATA: Spatio-tangible tools for fabrication-aware design (Weichel, Alexander, Karnik, Gellersen; Lancaster; TEI 2014/2015, best paper) [15] | Digital calipers and bevel protractors that measure and also transfer values bidirectionally between physical objects and virtual design environments; integrated into mechanical CAD, mesh modelling and 2D (laser-cutting/PCB) design | Abstract/summary only. Correction: it is TEI, not CHI; MixFab is the CHI 2014 paper |
| Meurs, "From reality to CAD: accurate feature extraction through augmented reality interfaces", Hasselt University (supervisor R. Ramakers) [16] | Master's thesis (Dutch) studying AR to improve precision/efficiency of putting real-world measurements into CAD (e.g. Fusion 360); treats SPATA as key predecessor | Front matter via search summary; full text fetch failed (503). Highest-priority item to read |
| ARCAD, hackathon (Snap Spectacles, Lens Studio) [14] | Live Bluetooth-caliper dimensions entered into an AR modelling environment on glasses; authors want a fuller AR CAD tool | Devpost summary only; no accuracy data; source availability unknown |
| pARam (Stemasov et al., arXiv 2403.09607, HoloLens 2) [59] | Parametric designs configured in XR in the real environment; user study n=20 comparing XR vs desktop; does not use calipers | Abstract fetched. Search summary also quotes an informal tracking error of 0.2-1 cm (not confirmed from the page I fetched) |
| REEKON and Preiser calipers into Onshape [17] | Keyboard-wedge entry of tape/caliper values into any CAD text field (community, 2025) | Forum thread fetched |
| Shaper Origin connected caliper [18] | Commercial BT caliper whose button fills the active dimension | Vendor page |
| InstrumentInput [3] | Caliper value written into FreeCAD sketch dimension field (2026) | Source inspected |
| Blind-Calipers MCP [10] | LLM requests a named measurement, user answers by caliper; stats returned | README read |

Reading across: the field has repeatedly rediscovered "caliper to active CAD field" (SPATA 2014/15, Shaper, Onshape forum, InstrumentInput 2026), but none of these knows which dimension is needed next, nor ties values to recognised features through a camera. A decade of repetition indicates the transcription step is real pain and the next step (planning/association) is open.

## 2. AR for dimensional inspection and measurement planning

- Chung (Virginia Tech, 2002 dissertation) [58]: comparison of manual, 2D-aided, 3D-aided and AR-aided dimensional inspection: AR reduced time, measurement accuracy about equal across conditions; participants preferred 3D/AR-aided. Snippet only. Use as a base-rate: guidance improves speed/confidence, not instrument accuracy.
- Immersive-metrology framework (Bath/Bristol, Procedia CIRP 2017) [58]: framework for AR in dimensional inspection of case-study parts. Snippet only.
- Machines (MDPI, March 2022) [58]: low-cost AR assembly-line inspection; ICP alignment of point cloud to CAD; AR display of position errors in live video. Snippet only; relevant to the future Inspect mode, not to reconstruction.
- US 9342743 "Method for supporting an operator in measuring a part of an object" [57]: AR supporting an operator in metrology, naming Vernier/dial calipers among instruments and proposing a see-through HMD. Claims not read; this is the closest patent hit and needs a freedom-to-operate read before any publication of a similar guided-caliper AR mode (not legal advice; flag for the project owner).
- Other patents surfaced: US 9633481, 9824436, 10657637 (AR inspection with articulated-arm CMM data) [58]; claims not read.
- SuPAR (commercial CAD-overlay quality control app) and NIST AR-PMI (Unity + Vuforia; PMI and QIF inspection data overlay; work in progress) [56]: model-tracked AR on the object; relevant for Inspect mode and for QIF/PMI export ideas.
- Metrology of the AR devices themselves: Naples paper treating XR head-mounted displays as measuring systems (uncertainty analysis) and a Politecnico di Torino study of AR tooltip tracking accuracy [57 search results]. Snippet only. Helpful for the future XR chapter.
- Measurement planning: University of Manitoba thesis on VR/simulation CMM path planning reports 8.4% reduction in probe travel versus manual [58]; this is path planning for CMM probes, not "which dimensions define a part". I found no work on minimal dimension sets for reconstruction from handheld instrument readings (HYPOTHESIS: this is the novel part; related theory is CAD sketch degrees-of-freedom analysis, which constraint solvers such as FreeCAD's/SolveSpace's already compute; owned by the CAD workstream).
- A study using a Meta Quest WebXR sample "RealMeasure" implements a virtual two-controller caliper [search result]; unrelated to physical calipers except as UI idea.
- A surgical-AR paper compared a head-mounted AR device with a Mitutoyo caliper as ground truth (Scientific Reports s41598-024-64957-x) [57]: caliper as reference standard is common practice; use the same for validation (brief §19).

## 3. Accuracy of phone AR and phone photogrammetry (limits on the vision side)

- ARCore position/drift: studies report centimetre-scale errors (mean drift 4.8 cm for ARCore in a walk-away/return test; >10 cm errors on best phones; average 0.16 m in another study) [54]. Snippet-level; test conditions differ. VERIFIED only in that these studies exist; no ARCore-vs-caliper mm study found.
- ARCore Depth: documentation says best accuracy at 0.5-5 m and imprecise on low-texture surfaces [45] (VERIFIED, official). Close-range part geometry is outside that range (PLAUSIBLE implication).
- Smartphone photogrammetry: HCU Hamburg 2024 found Galaxy S-series phones slightly worse than a DSLR on small reference objects; an arXiv 2020 preprint reports 26.3 micrometre accuracy on mm-scale samples with a custom method and calibrated phantom, noting standard COLMAP underestimated heights; a 2024 Sensors study lists close-range distortion limits [55]. All snippet-level; shows that sub-mm accuracy needs calibration and control, not a casual capture.
- iPhone LiDAR studies report cm-level accuracy [search results, ISPRS 2026]; Pixel has no LiDAR so not relevant to the target.

Implication (PLAUSIBLE): vision gives topology and approximate extent; the caliper gives the authoritative numbers; fiducials/known scale can help scale and distortion correction (brief §2).

## 4. Scan-to-CAD and AI CAD generation

| Work | Idea | Licence / code | Limits relevant to Métrologie |
|---|---|---|---|
| DeepCAD (Wu et al., ICCV 2021) [36] | Dataset (about 176-178k models, sources differ) of sketch+extrude sequences; transformer autoencoder | MIT | no constraints, only sketch-extrude |
| Text2CAD (Khan et al., NeurIPS 2024 spotlight) [35] | Text prompts to DeepCAD-style sequences | CC BY-NC-SA 4.0 (repo LICENSE fetched) | non-commercial; generation not reconstruction |
| CAD-Recode (Rukhovich et al., ICCV 2025) [33] | Point cloud to CadQuery Python via fine-tuned Qwen2-1.5B + projector; trained on 1M synthetic sequences; beats prior methods on DeepCAD, Fusion360, CC3D | CC BY-NC 4.0 (VERIFIED in repo) | GPU; sketch-extrude only; synthetic training; dense input |
| Point2CAD (Liu et al., CVPR 2024) [34] | Segmented point cloud to surfaces, edges, corners (B-rep-like topology) | LICENSE file Apache-2.0 vs README CC-BY-NC 4.0 (contradiction VERIFIED) | needs segmentation first; PyMesh; dormant since 2024-09 |
| MiCADangelo (Karadeniz et al., NeurIPS 2025) [37] | Slice scan into cross-sections, predict constrained sketches, optimise extrusions; first to include sketch constraints in reconstruction | not checked | dense scans in, GPU |
| cadrille (arXiv 2505.22914) [39] | Multimodal (point cloud/image/text) to CAD Python with RL fine-tuning | not checked | GPU |
| Text-to-CadQuery, CADmium (2025) [60] | LLM fine-tunes writing CadQuery from text | not checked | text input |
| CADENA (arXiv 2608.00799) [38] | stepwise CAD reverse engineering; notes test sets dominated by simple sketch-extrude shapes | not checked | snippet only |
| Surveys (MDPI Applied Sciences 2025; KIT Baumeister et al.) [61] | taxonomy of learning-based CAD reconstruction; open gaps in fine control and detail | n/a | snippet only |
| A May 2026 benchmark (Text2CAD-Bench) argues datasets lack chamfers, fillets, sweeps, lofts [search result] | | | snippet only |

Observations:
1. CadQuery (Python, Apache-2.0 per its project; not verified here) is becoming the de facto target language for LLM/CAD research [33][60]. Choosing CadQuery/build123d output aligns Métrologie with that ecosystem (PLAUSIBLE).
2. The research assumes dense scans or text. None uses sparse, high-accuracy, human-supplied dimensions, which is Métrologie's inverse regime: few reliable numbers plus approximate geometry (HYPOTHESIS: a parametric template/constraint solver fits this better than a neural net for the initial primitive set).
3. Constraint recovery from scans (MiCADangelo) validates that "sketch + constraints" is the right abstraction for editability.
4. Strongest results are non-commercial licences and cannot be bundled in an AGPL app (VERIFIED for CAD-Recode, Text2CAD).

## 5. Photo to scaled drawing (low-tech baselines)

- Adafruit tutorial and SOLIDWORKS blog: top-down photo scaled by a caliper-measured dimension, traced into a sketch [51 and search results]. This is today's manual baseline for flat parts.
- imagetosketch [50]: fiducial-marker sheet or known width to scale a top-down photo into a FreeCAD sketch; self-reports plane-only perspective correction, no lens-distortion correction, shadows and holes ambiguity. Early WIP (v0.2.0-wip), no licence shown. Shows exactly the limitations Métrologie's fiducial board and caliper readings would address.

## 6. Ideas to carry forward
1. Dimension provenance classes (instrument / visual estimate / inferred / assumed), which Blind-Calipers (no units) and InstrumentInput (no provenance) both lack.
2. Active-target model from InstrumentInput and Shaper: the next reading goes to the "active measurement", which Métrologie's planner chooses.
3. Statistical repeat capture (count, mean, stdev, spread) from Blind-Calipers as a first-class data type.
4. Bidirectional transfer from SPATA: the app can also tell the user which feature to measure (CAD to physical), not just record.
5. Validate with caliper as ground truth and report AR error separately; do not claim accuracy from vendor numbers.
6. Plan for a future Inspect mode using model-tracked AR as in SuPAR/NIST AR-PMI and ICP overlay [56][58].

## Recommendations
1. Obtain and read the full Hasselt thesis and SPATA paper (Lancaster eprints [15]) and extract their evaluation findings and limits before the UX design workstream concludes.
2. Treat US 9342743 and related AR-inspection patents as a legal check item for the final memo; the project is open source and non-commercial, but defensive publication or review is cheap.
3. Do not adopt a neural scan-to-CAD model for the MVP; use deterministic parametric templates plus a constraint solver, and use CAD-Recode/MiCADangelo only as comparison baselines in a Linux research harness.
4. Choose CadQuery/build123d/FreeCAD output formats (STEP + script) to stay compatible with the research ecosystem.
5. Add an experiment for ARCore-vs-caliper accuracy at 10-50 cm on a Pixel-class device, since no published study answers it.

## Open questions / unverified
- Full text of the Meurs thesis, SPATA, ARCAD (no results beyond summaries); whether the thesis implemented caliper tracking in AR or just transfer.
- Patent claims of US 9342743 and the AR-inspection patents were not read.
- Licences of MiCADangelo, cadrille, CADmium and Text-to-CadQuery code; CadQuery's own licence.
- Details of accuracy studies (phones, distances, protocols) are snippet-level.
- Google Scholar and Reddit not searched; additional relevant HCI work (e.g. from CHI/UIST on instrument-linked CAD) may exist.
- The "informal 0.2-1 cm" error figure quoted for pARam came from a search summary, not the abstract I fetched.
