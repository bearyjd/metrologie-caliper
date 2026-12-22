# Prior art: academic, patent and hobbyist work, WS-A

Date of research: 2026-12-06; re-checked 2026-12-22 (section 7, BACKLOG L-4). Source numbers [n] refer to docs/sources/WS-A.md; [P n] and [R n] refer to [sources/2026-12-22-prior-art-patent.md](sources/2026-12-22-prior-art-patent.md). Labels: VERIFIED (read primary text/code), DEMONSTRATED, PLAUSIBLE, HYPOTHESIS, FUTURE. Many academic items below were seen only as search summaries or abstracts; each is tagged "abstract/snippet only" where I did not read the full text. Nothing here has been independently reproduced.

## 1. Physical measuring instruments linked to CAD and AR

| Work | What it shows | Evidence level |
|---|---|---|
| SPATA: Spatio-tangible tools for fabrication-aware design (Weichel, Alexander, Karnik, Gellersen; Lancaster; TEI 2014/2015, best paper) [15] | Digital calipers and bevel protractors that measure and also transfer values bidirectionally between physical objects and virtual design environments; integrated into mechanical CAD, mesh modelling and 2D (laser-cutting/PCB) design | Paper not read (server did not answer, 2026-12-22); the chapter on SPATA in the first author's PhD thesis was read [R1], see section 7. Correction: it is TEI, not CHI; MixFab is the CHI 2014 paper |
| Meurs, "From reality to CAD: accurate feature extraction through augmented reality interfaces", Hasselt University (supervisor R. Ramakers) [16] | Master's thesis (Dutch) studying AR to improve precision/efficiency of putting real-world measurements into CAD (e.g. Fusion 360); treats SPATA as key predecessor | Front matter via search summary; full text **not readable** on 2026-12-06 or 2026-12-22 (the repository restricts outside access). Highest-priority item to read |
| ARCAD, hackathon (Snap Spectacles, Lens Studio) [14] | Live Bluetooth-caliper dimensions entered into an AR modelling environment on glasses; authors want a fuller AR CAD tool | Search summary only (Devpost returns 403, also on 2026-12-22); no accuracy data; no source repository found |
| pARam (Stemasov et al., arXiv 2403.09607, HoloLens 2) [59] | Parametric designs configured in XR in the real environment; user study n=20 comparing XR vs desktop; does not use calipers | Abstract fetched. Search summary also quotes an informal tracking error of 0.2-1 cm (not confirmed from the page I fetched) |
| REEKON and Preiser calipers into Onshape [17] | Keyboard-wedge entry of tape/caliper values into any CAD text field (community, 2025) | Forum thread fetched |
| Shaper Origin connected caliper [18] | Commercial BT caliper whose button fills the active dimension | Vendor page |
| InstrumentInput [3] | Caliper value written into FreeCAD sketch dimension field (2026) | Source inspected |
| Blind-Calipers MCP [10] | LLM requests a named measurement, user answers by caliper; stats returned | README read |

Reading across: the field has repeatedly rediscovered "caliper to active CAD field" (SPATA 2014/15, Shaper, Onshape forum, InstrumentInput 2026), but as far as read none of these works out which dimension is needed next from what is already known, nor ties values to recognised features through a camera. Two limits on that sentence (corrected 2026-12-22): SPATA does take a **prescribed series** of readings for a box (width, height, depth) or a cylinder (diameter, height) and builds the primitive from them [R1], and Blind-Calipers requests named measurements [10]. The Hasselt thesis is unread. A decade of repetition suggests the transcription step is real pain (PLAUSIBLE); whether planning is open is a HYPOTHESIS.

## 2. AR for dimensional inspection and measurement planning

- Chung (Virginia Tech, 2002 dissertation) [58]: comparison of manual, 2D-aided, 3D-aided and AR-aided dimensional inspection: AR reduced time, measurement accuracy about equal across conditions; participants preferred 3D/AR-aided. Snippet only. Use as a base-rate: guidance improves speed/confidence, not instrument accuracy.
- Immersive-metrology framework (Bath/Bristol, Procedia CIRP 2017) [58]: framework for AR in dimensional inspection of case-study parts. Snippet only.
- Machines (MDPI, March 2022) [58]: low-cost AR assembly-line inspection; ICP alignment of point cloud to CAD; AR display of position errors in live video. Snippet only; relevant to the future Inspect mode, not to reconstruction.
- US 9342743 "Method for supporting an operator in measuring a part of an object" [57]: AR supporting an operator in metrology, naming Vernier/dial calipers among instruments and proposing a see-through HMD. All claims of the US patent and of EP 2953094 B1 were read on 2026-12-22 [P1, P2]: each has one independent claim, and both require a see-through head mounted display. Element table for counsel, without an opinion: [PATENT_US9342743.md](PATENT_US9342743.md). This is the closest patent hit; it needs counsel's review before any guided-caliper mode on AR glasses (not legal advice).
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

## 7. Re-check of 2026-12-22

| Item | Result |
|---|---|
| SPATA (thesis chapter 4) [R1] | VERIFIED as read. Motor-driven calipers (0 to 100 mm) and a protractor, tethered by USB, linked to Autodesk Inventor, Blender and Adobe Illustrator. Prescribed reading sequences build boxes and cylinders; a sprocket example used 12 readings. The author gives a caliper measurement error of 0.5 mm and says the tool is not precise enough for practical use. The chapter shows three worked examples and no controlled user study. No camera, no constraint state, no check for missing or conflicting readings described |
| "Measurement Patterns" (Ramakers et al., CHI 2023) [R2] | Not in the first pass. Literature survey with ten patterns; includes caliper-to-CAD (pattern 2, citing SPATA) and guiding manual tasks (pattern 9). Its future-work section suggests tools that detect the type of object and offer guidance in context. So the idea of object-aware measuring guidance was **published in 2023**. R. Ramakers, its first author, supervised the Hasselt thesis |
| StoryStick++ (2026) [R3] | Abstract only. A smartphone clip-on with sensors and step-by-step guidance for measuring and marking, without numbers. Closest recent work on phone-guided hand measuring; does not mention CAD output |
| MeasureTip, Integrated Calculators, rulAR [R4] | Abstracts only. Finger-worn measuring, calculation in AR, room measuring in AR. No caliper or part model in the abstracts |
| Hasselt thesis, ARCAD | Still not readable; nothing new learned |
| GitLab [R6] | No project whose name or description combines a caliper with CAD or guided measuring. "Caliper" alone gave 60 results on the first page, mostly unrelated software of that name; later pages were not read |
| Codeberg | Site search refused. A web search limited to the site returned InstrumentInput (already known [3]) and no other caliper project |
| Google Scholar | Not searchable with the tools used. OpenAlex [R5] and web searches found no paper that plans hand-caliper readings for a parametric model; keyword results were mostly unrelated, so this is weak evidence |
| Patents by web search | US 20160040971 (Bluetooth tape measure with photo, reported lapsed) [P7]; US 20140300722 and US 9208581 (sizes from a photo) not opened [P8]. One query; not a patent search |
| GitHub [R7, R8] | "bluetooth caliper": four other projects, two of them speak readings aloud, none described as making CAD. `andrefongkc-cyber/caliper` is a CAD program that shares the name, not an instrument tool |

**Effect on the novelty statement.** It gets weaker, not stronger. Reading a caliper into a parametric model in a fixed order (SPATA, 2015) and object-aware measuring guidance (proposed 2023) were both published earlier. What was still not found is one tool that works out the next reading from a constraint state, flags conflicting readings and exports a parametric part. That is a negative result with limited coverage. **Do not write "first", "novel" or "unique".**

## Recommendations
1. Ask Hasselt University for a copy of the thesis (the owner's step); read the SPATA paper when the Lancaster server answers.
2. Give [PATENT_US9342743.md](PATENT_US9342743.md) to counsel before any AR-glasses mode, and treat the related AR-inspection patents as unread; the project is open source and non-commercial, but defensive publication or review is cheap.
3. Do not adopt a neural scan-to-CAD model for the MVP; use deterministic parametric templates plus a constraint solver, and use CAD-Recode/MiCADangelo only as comparison baselines in a Linux research harness.
4. Choose CadQuery/build123d/FreeCAD output formats (STEP + script) to stay compatible with the research ecosystem.
5. Add an experiment for ARCore-vs-caliper accuracy at 10-50 cm on a Pixel-class device, since no published study answers it.

## Open questions / unverified
- Full text of the Meurs thesis, the SPATA paper itself and ARCAD; whether the thesis implemented caliper tracking in AR or just transfer.
- Claims of the other AR-inspection patents were not read; the legal status of US 9342743 and EP 2953094 was not checked in an official register.
- Licences of MiCADangelo, cadrille, CADmium and Text-to-CadQuery code; CadQuery's own licence.
- Details of accuracy studies (phones, distances, protocols) are snippet-level.
- Google Scholar not searchable and Reddit not searched; Codeberg not searched directly; GitLab searched by project name and description only; additional relevant HCI work (e.g. from CHI/UIST on instrument-linked CAD) may exist.
- The "informal 0.2-1 cm" error figure quoted for pARam came from a search summary, not the abstract I fetched.
