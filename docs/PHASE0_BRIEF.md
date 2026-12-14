# Métrologie — Phase 0: Research, Discovery and Architecture

**Project name:** Métrologie  
**Repository:** `metrologie-android`  
**Tagline:** Precision measurement meets spatial computing.

## 1. Mission

Develop an open-source, Android-native application that combines Bluetooth-enabled precision measuring instruments, augmented reality, computer vision, spatial computing, 3D scanning and parametric CAD reconstruction.

Métrologie should function as an intelligent physical-object reverse-engineering assistant. The central differentiator is a live camera viewfinder that understands an object's approximate geometry, determines which physical measurements are required to reconstruct it, and guides the user through acquiring those measurements using Bluetooth-enabled digital calipers.

Rather than simply generating a 3D scan or recording measurements, Métrologie should progressively construct a dimensionally accurate, editable engineering model. The long-term objective is to allow someone to pick up a physical object, scan it with their phone, follow guided measurement instructions, and produce a useful CAD model or 3D-printable replacement part.

This assignment is **Phase 0: Research, discovery, technical feasibility and preliminary architecture.** Do not begin production application development. First determine what already exists, what can be reused, what is technically feasible and where genuinely new development is required.

## 2. Hardware and development environment

Initial target environment:
- Google Pixel 10 Pro Fold.
- GrapheneOS compatibility is a significant requirement.
- Commodity Bluetooth-enabled digital calipers.
- Snapmaker U1 multicolor 3D printer.
- Linux-based development workstations.
- Optional self-hosted Linux reconstruction and CAD processing services.
- Future Android XR headsets and glasses.

The application should not require dedicated scanning hardware, an expensive measuring instrument or an external workstation for basic functionality. Research whether inexpensive fiducial markers or printable calibration fixtures could substantially improve accuracy and usability.

## 3. Project principles

- Open source, preferably AGPL-3.0, subject to dependency compatibility.
- Android-native, preferably Kotlin and Jetpack Compose.
- Local-first and offline-capable.
- No mandatory cloud services, accounts, subscriptions or proprietary backend.
- Modular hardware driver architecture.
- Linux-compatible development and companion tooling.
- Privacy-conscious camera and Bluetooth operation.
- Reuse existing open-source software wherever practical.
- Preserve original measurements and measurement provenance.
- Prefer deterministic engineering and geometry algorithms where appropriate; use AI where it provides demonstrable value.
- Design for future Android XR integration without requiring XR hardware today.
- Avoid vendor lock-in.
- Favor practical engineering utility over impressive demonstrations.

Clearly distinguish visual estimates, actual instrument readings, mathematically inferred dimensions and user-provided assumptions.

## 4. Core user experience

1. The user opens the camera viewfinder and points the phone at a physical object.
2. The application identifies the object and estimates its approximate geometry.
3. The user moves around the object to acquire additional spatial information.
4. The application recognizes geometric features such as faces, edges, holes, cylinders, slots and chamfers.
5. The application constructs a preliminary geometric representation.
6. A measurement-planning engine determines which dimensions are required to reconstruct the object accurately.
7. Required measurements appear as spatially anchored dimension lines and instructions directly in the camera viewfinder.
8. The application highlights the next recommended measurement.
9. The user positions Bluetooth-enabled calipers against the indicated feature.
10. The instrument transmits its reading.
11. The application associates that reading with the corresponding geometric constraint.
12. The preliminary model updates.
13. The measurement planner recalculates which measurements remain necessary.
14. The application identifies missing, redundant, inconsistent or uncertain measurements.
15. The process continues until the model is sufficiently constrained.
16. The user reviews, edits and exports the resulting geometry.

The viewfinder should communicate recognized features, estimated dimensions, physically measured dimensions, inferred dimensions, unresolved dimensions, the next measurement, instrument positioning, whether additional measurements would improve accuracy, and whether the model is underconstrained or contains conflicting constraints.

Provide immediate useful functionality even when automatic geometry recognition or instrument tracking is unavailable. Support manual correction, feature selection and measurement association throughout the workflow.

## 5. Research existing applications and projects

Conduct comprehensive research across GitHub, GitLab, F-Droid, Google Play, academic literature, official Android documentation, engineering and metrology publications, Reddit, and relevant 3D printing, CAD and computer vision communities.

Investigate existing work involving:
- Bluetooth digital caliper applications and wireless measurement acquisition.
- Smartphone-based dimensional measurement, Android AR measurement and Android XR applications.
- Smartphone 3D scanning, photogrammetry, spatial computing, visual-inertial odometry, SLAM and point-cloud acquisition.
- Industrial metrology, AR-assisted dimensional inspection, guided measurement acquisition and automated measurement planning.
- Scan-to-CAD, physical-object reverse engineering, parametric reconstruction and AI-assisted CAD generation.
- Geometric feature recognition and instrument pose tracking.

Identify applications or research projects that already combine multiple capabilities. Determine whether an existing project could be extended, forked or integrated rather than developing everything from scratch. Specifically investigate whether anyone has already combined Bluetooth calipers, smartphone cameras, AR measurement guidance and constraint-based CAD reconstruction.

Do not assume a project is functional simply because its README claims a capability. Inspect actual source code, dependencies, development activity, issues, releases and implementation maturity.

## 6. Bluetooth measurement instruments

Research commodity and professional Bluetooth-enabled measuring instruments, including generic inexpensive calipers, HARDELL and other commodity manufacturers, Mitutoyo U-WAVE, Sylvac, iGaging, Mahr, INSIZE, DIY digital caliper interfaces and ESP32-based wireless adapters.

Determine which instruments use Bluetooth Low Energy GATT, Bluetooth HID keyboard emulation, Bluetooth Classic serial connections, proprietary protocols, Mitutoyo Digimatic-compatible interfaces or other digital measurement protocols.

Research protocol documentation, reverse-engineered protocols, Android Bluetooth libraries, generic BLE discovery, GATT service and characteristic inspection, data parsing, measurement units, instrument identification, continuous streaming, physical data-button-triggered capture, automatic reconnection, connection reliability, multiple simultaneous instruments, Android Bluetooth permissions, background operation limitations and HID device integration limitations.

Do not assume that every Bluetooth-enabled caliper exposes an accessible BLE measurement characteristic. Determine which inexpensive instruments would provide the easiest initial integration path.

Propose a modular hardware driver architecture supporting digital calipers, micrometers, depth gauges, dial indicators, laser distance meters, digital angle gauges, digital scales and other precision instruments.

The measurement data model should preserve measurement identifier, instrument identity and type, measurement type, timestamp, value, units, resolution, estimated uncertainty, calibration metadata, raw protocol data, associated geometric feature, spatial context, capture method and user confirmation status.

## 7. Android AR and XR ecosystem

Research the current Android spatial computing ecosystem using the latest available documentation. Evaluate ARCore, ARCore Depth API, ARCore Raw Depth API, depth confidence maps, camera intrinsics and extrinsics, spatial anchors, hit testing, plane detection, motion tracking, visual-inertial tracking, Camera2, CameraX, Jetpack XR SDK, ARCore for Jetpack XR, OpenXR, SceneCore, Filament, SceneView and relevant Android NDK capabilities.

Determine which capabilities are available on conventional Android phones versus dedicated Android XR hardware.

Investigate the Pixel 10 Pro Fold specifically: ARCore compatibility, camera hardware, available depth capabilities, camera calibration information, GPU acceleration, on-device AI acceleration, thermal and memory limitations, and camera/Bluetooth concurrency.

Investigate GrapheneOS compatibility: Google Play Services for AR, sandboxed Google Play, camera and Bluetooth access, ARCore installation and operation, proprietary dependencies, potential open-source alternatives and functional limitations without Google services.

Distinguish stable production APIs from developer previews and experimental capabilities. Propose a spatial perception abstraction supporting conventional Android phones today and future Android XR devices without a complete architectural rewrite.

## 8. Viewfinder-driven measurement guidance

The camera viewfinder is the primary product interface. Research persistent, spatially anchored engineering annotations:
- Dimension lines, extension lines, measurement endpoints, diameter and radius indicators, angular measurements.
- Feature highlighting, caliper positioning instructions and measurement direction.
- Completion indicators, pending measurements, estimated dimensions and uncertainty indicators.
- Occlusion handling, spatial relocalization and object movement detection.

The user should be able to move around a stationary object without losing the relationship between annotations and physical features. Investigate object-relative coordinate systems rather than relying exclusively on world-relative AR anchors. Evaluate strategies for handling objects that move or rotate during measurement.

Develop preliminary UX concepts showing green confirmed physical measurements, amber next measurements, neutral or dashed pending dimensions, distinct estimated and inferred dimensions, Bluetooth connection status, live instrument readings, measurement progress, model completeness, confirmation and correction, and a model preview that updates as readings are acquired.

Consider hands-free interaction: voice instructions, voice-triggered capture, audible confirmation, haptic feedback, instrument-button-triggered capture, automatic stable-reading detection, phone stands and tripods, and future hands-free Android XR glasses. Recognize that the user may need both hands to operate a caliper and position an object.

## 9. Dynamic measurement-planning engine

This is potentially the most important component of Métrologie. Investigate how to determine the minimum set of independent physical measurements required to reconstruct an object.

Research geometric constraint graphs, degrees of freedom, constraint dependency analysis, parametric geometry, underconstrained/fully constrained/overconstrained geometry, redundant dimensions, constraint consistency, measurement prioritization, uncertainty propagation, next-best-measurement algorithms, automated dimensioning, coordinate measuring machine inspection planning, industrial measurement-planning algorithms and geometric dimensioning and tolerancing.

For example, a rectangular mounting plate might require overall length, width, thickness, hole diameter, hole center spacing and hole offset from reference edges. Recognize when additional dimensions can be inferred from existing measurements. Dynamically recalculate requirements as readings arrive.

Each planned measurement should contain a unique identifier, associated feature, measurement type, spatial endpoints or reference geometry, recommended instrument, estimated and actual dimensions, uncertainty, dependencies, priority, completion status, instructions, capture method and alternative measurement strategies.

Investigate whether the planner could be an independent reusable open-source library. Evaluate existing constraint solvers and geometry engines before proposing a custom implementation.

## 10. Geometric feature recognition

Research recognition and reconstruction of rectangular blocks, planar/parallel/perpendicular surfaces, cylinders, circular holes, through and blind holes, slots, steps, chamfers, fillets, extrusions, revolved geometry, symmetry, repeating features, threads, complex curved surfaces and organic geometry.

Evaluate traditional computer vision, image segmentation, edge detection, plane fitting, cylinder fitting, RANSAC, point-cloud segmentation, primitive fitting, surface reconstruction, machine learning, on-device AI, vision-language models and human-assisted feature recognition.

Determine which features can reliably be identified using smartphone cameras and which require depth data or manual intervention. Propose features but allow users to confirm, reject or correct them. Do not silently invent features that cannot be reliably observed.

## 11. 3D scanning and reconstruction

Investigate independent and hybrid reconstruction strategies.

### A. ARCore depth reconstruction
- Raw depth capture, confidence filtering, camera pose estimation, point-cloud accumulation and coordinate transformations.
- Temporal filtering, drift correction, voxel-based reconstruction, TSDF fusion and mesh generation.

### B. Photogrammetry
- Structure from Motion, Multi-View Stereo, feature matching, camera pose reconstruction, dense point clouds, textured meshes and metric scale recovery.

### C. AI-assisted reconstruction
- Monocular and metric depth estimation, object segmentation, neural reconstruction, Gaussian splatting, neural radiance fields, single-image and multi-image reconstruction, and geometry extraction from neural representations.

Distinguish metrically useful engineering geometry from visually convincing representations.

### D. Hybrid reconstruction
- Combine camera images, ARCore depth, camera pose, IMU data, fiducial markers, known reference dimensions, physical instrument readings and user-confirmed features.

Evaluate on-phone versus optional Linux workstation processing, performance, memory, battery consumption and thermal constraints. The phone should independently support measurement and data collection; expensive reconstruction may optionally be delegated to a self-hosted workstation.

## 12. Physical measurement fusion

Research how precise physical measurements can constrain comparatively imprecise smartphone-derived geometry. Investigate global scale calibration, local dimensional constraints, geometric optimization, least-squares fitting, bundle adjustment, point-cloud registration, primitive fitting, parametric surface reconstruction, constraint-based reconstruction, uncertainty-aware optimization, tolerance management, conflicting measurements, outlier detection, reference datum selection and error propagation.

For example, an estimated hole diameter of 8.3 mm could be replaced by a caliper reading of 8.02 mm. The physical measurement should constrain the corresponding CAD feature without necessarily distorting unrelated geometry. Determine how multiple readings can jointly refine a model.

Distinguish instrument resolution, accuracy, repeatability and final model accuracy. A caliper displaying 0.01 mm increments does not imply that the resulting model is accurate to 0.01 mm. Preserve uncertainty and provenance throughout reconstruction.

## 13. Spatially tracked measuring instruments

Investigate progressively more advanced approaches:

1. **Guided capture:** highlight the required measurement and associate the next Bluetooth reading with it.
2. **Confirmed capture:** user confirms the feature and reading.
3. **Visual instrument recognition:** detect the caliper and estimate its approximate location.
4. **Fiducial-based tracking:** attach a marker of known geometry and estimate instrument position and orientation relative to the camera. Investigate AprilTag, ArUco, ChArUco, OpenCV pose estimation, marker size and placement, multiple markers, occlusion, camera calibration and pose uncertainty.
5. **Calibrated jaw tracking:** determine measuring surface locations using marker pose, caliper geometry, Bluetooth-reported separation, calibration transformations and measurement mode. Investigate external, internal and depth measurement surfaces separately.
6. **Intelligent capture:** determine whether the caliper is correctly positioned against the intended feature and automatically capture stable readings when appropriate, with confirmation and correction.

Research whether a small 3D-printable fiducial attachment for commodity calipers provides sufficient pose information for spatial feature association. Evaluate calibration and achievable accuracy.

Consider open-source printable fixtures: caliper marker attachments, phone stands, calibration boards, reference geometry, positioning platforms, photogrammetry turntables and measurement repeatability fixtures. Do not require advanced instrument tracking for the MVP.

## 14. CAD and 3D printing integration

Research FreeCAD, OpenSCAD, Blender, CadQuery, build123d, Open CASCADE, SolveSpace and other open-source geometric constraint solvers and CAD engines.

Evaluate CSV, JSON, PLY, OBJ, STL, 3MF, glTF/GLB, DXF and STEP export.

Distinguish point clouds, polygon meshes, dimensioned sketches, boundary-representation solids, parametric CAD models and editable construction histories. Converting an STL mesh into a STEP container is not equivalent to generating an editable parametric CAD model.

Investigate dimensioned engineering drawings, constrained 2D sketches, parametric OpenSCAD files, CadQuery and build123d scripts, editable FreeCAD models, STEP solids and printable replacement parts.

Consider an optional Linux companion service for advanced geometry processing, reconstruction and CAD generation. The Android application should remain useful without it.

## 15. Existing open-source technology candidates

Use these as preliminary research leads, not predetermined decisions. Find additional candidates independently.

- **Android and spatial computing:** ARCore SDK and samples, ARCore Raw Depth samples, ARCore for Jetpack XR, ScanDot, ChRotsides/3d-recon, SceneView, Filament.
- **Computer vision and reconstruction:** OpenCV, Open3D, COLMAP, AliceVision/Meshroom, OpenMVG, OpenMVS, RTAB-Map, ORB-SLAM3, OpenVINS, AprilTag, ArUco, Depth Anything, Metric3D and relevant mobile reconstruction libraries.
- **Bluetooth instruments:** SylvacCalipers, Bluetooth-Calipers, generic BLE libraries, Mitutoyo Digimatic implementations and ESP32-based instrument adapters.
- **CAD and constraint solving:** FreeCAD, Open CASCADE, SolveSpace, CadQuery, build123d, OpenSCAD, Blender.

For each significant candidate document project name, repository URL, license, primary language, latest release, most recent meaningful development activity, contributors and maintenance status, actual implemented functionality, Android and Linux compatibility, hardware requirements, dependencies, performance, limitations, integration complexity, license compatibility and recommendation (reuse, adapt, fork, reference or avoid).

Do not copy code from projects with incompatible or absent licenses. Identify abandoned projects that nevertheless contain useful technical approaches.

## 16. Proposed application modes

Evaluate distinct modes versus a unified viewfinder-driven workflow:
- **Measure:** connect instruments and capture structured readings.
- **Annotate:** associate physical measurements with photographs and visible features.
- **AR Measure:** estimate spatial dimensions through camera perception.
- **Scan:** capture geometry using images, depth and tracking.
- **Guide:** determine required physical measurements and guide acquisition.
- **Constrain:** associate readings with geometric features and constraints.
- **Reconstruct:** generate an editable engineering model.
- **Inspect:** compare a physical object against an existing CAD model.
- **Export:** export measurements, images, scans, models and CAD representations.

Prioritize the guided viewfinder rather than overwhelming the user with separate tools. Develop preliminary UX diagrams and screen concepts.

## 17. Preliminary software architecture

Propose modular separation between application UI, viewfinder rendering, measurement domain model, instrument drivers, Bluetooth transport, camera acquisition, spatial perception, object tracking, feature recognition, scan acquisition, geometry processing, measurement planner, constraint engine, instrument tracking, calibration, reconstruction, project storage, export and optional workstation connectivity.

Evaluate Kotlin, Java, C++, Rust, JNI and Android NDK dependencies. Prefer Kotlin for application logic; introduce native code only where justified by performance or interoperability. Investigate sharing geometry and planning components across Android and Linux.

Propose a versioned portable project format preserving original readings, raw metadata, photographs, camera poses and calibration, depth maps, point clouds, meshes, object coordinate systems, spatial annotations, recognized features, constraints, measurement plans, calibration parameters, reconstructed geometry, CAD representations, provenance and revision history.

Evaluate Room, SQLite and ordinary filesystem storage. Avoid premature microservices or unnecessary distributed-system complexity. Include architecture diagrams, module boundaries, data-flow and state-machine diagrams.

## 18. Optional Linux companion service

Investigate delegating photogrammetry, dense reconstruction, GPU-accelerated processing, point-cloud processing, mesh generation, advanced geometry optimization, CAD generation, STEP export, FreeCAD integration and AI inference to a self-hosted Linux workstation.

Evaluate LAN discovery, secure pairing, offline operation, project synchronization, job submission, progress reporting, cancellation, transfer efficiency, Tailscale compatibility, containerized deployment and GPU acceleration.

The companion service should be optional, lightweight and self-hostable. Do not introduce a mandatory cloud dependency.

## 19. Accuracy, calibration and validation

Design a practical validation methodology using known-dimension reference objects, calibration blocks, precision reference artifacts, simple geometric objects, mechanical components, mounting plates, brackets, cylinders, printed calibration fixtures, repeated caliper readings, multiple scan orientations, different lighting, reflective and textureless objects, and independent reference measurements.

Evaluate absolute and relative dimensional error, repeatability, scale and camera pose drift, feature recognition accuracy, point-cloud registration error, reconstruction error, marker tracking accuracy, calibration stability, measurement association errors, constraint consistency, processing latency, battery consumption and thermal performance.

Propose quantitative acceptance criteria for each phase. Distinguish rough spatial measurement, general 3D scanning, hobbyist CAD, functional 3D printing, mechanical replacement parts and professional metrology. Do not claim professional or industrial accuracy without supporting evidence.

## 20. Technical feasibility experiments

Prioritize small isolated experiments before committing to production architecture:

1. Discover and connect to inexpensive Bluetooth calipers.
2. Decode and capture instrument readings on Android.
3. Verify functionality on the Pixel 10 Pro Fold running GrapheneOS.
4. Render persistent AR dimension annotations.
5. Associate Bluetooth readings with selected spatial features.
6. Capture and visualize ARCore depth-derived point clouds.
7. Maintain object-relative coordinate systems.
8. Recognize simple geometric primitives.
9. Generate measurement plans for rectangular objects and cylinders.
10. Determine whether a model is sufficiently constrained.
11. Reconstruct a rectangular mounting plate with holes using physical readings.
12. Export an editable parametric CAD representation.
13. Track a caliper using a printable fiducial attachment.
14. Estimate locations of the caliper measurement surfaces.
15. Automatically associate a reading with a physical geometric feature.

For each experiment define hypothesis, required hardware and software, implementation approach, success criteria, expected limitations, estimated complexity, dependencies, architectural implications and go/no-go decision criteria. Rank by ability to reduce major project risks.

## 21. Development roadmap

- **Phase 0 — Research and architecture:** existing projects, hardware compatibility, feasibility, architecture, UX, risks and experiment planning.
- **Phase 1 — Connected measurement foundation:** Bluetooth integration, manual capture, structured logging, local projects, provenance, CSV/JSON export.
- **Phase 2 — Visual measurement guidance:** photo annotations, live viewfinder, manual feature selection, guided sequences, Bluetooth association, dimensioned sketches.
- **Phase 3 — Spatial measurement:** ARCore, anchored annotations, camera poses, approximate AR dimensions, object-relative tracking.
- **Phase 4 — Intelligent measurement planning:** simple feature recognition, primitive models, dynamic planning, constraint dependency analysis, missing-measurement detection, completeness tracking.
- **Phase 5 — Scanning and constrained reconstruction:** point-cloud capture and visualization, geometry fitting, physical measurement fusion, constrained reconstruction, incremental refinement.
- **Phase 6 — CAD interoperability:** parametric generation, FreeCAD, OpenSCAD/CadQuery export, STEP, optional Linux reconstruction.
- **Phase 7 — Spatially tracked instruments:** printable fiducials, pose estimation, calibrated jaw tracking, automatic association and intelligent capture.
- **Phase 8 — Advanced spatial computing:** Android XR, hands-free guidance, advanced recognition, multi-instrument workflows, CAD inspection and complex geometry.

Challenge this sequence if research identifies a better approach. Each phase must have concrete deliverables, acceptance criteria, dependencies, risks and testable completion requirements.

## 22. Minimum viable product

Evaluate an Android-native application supporting at least one inexpensive Bluetooth caliper, local projects, a camera viewfinder, manual object and feature selection, spatial or photograph-based annotations, guided sequences, dynamic planning for simple objects, automatic association with the active measurement, confirmation and correction, completeness tracking, basic parametric reconstruction and at least one editable CAD export.

Initially restrict geometry to rectangular blocks, cylinders, mounting plates, simple brackets, circular holes and basic slots.

Explicitly evaluate whether the MVP provides meaningful value without a full 3D scanning engine. Do not require fully automatic object recognition, arbitrary organic geometry, advanced AI, automatic caliper pose tracking, dedicated XR hardware, industrial accuracy or mandatory remote processing. The MVP must be useful independently of the most ambitious research objectives.

## 23. Repository deliverables

Create the following documentation:

### Root
- `README.md`
- `AGENTS.md`
- `LICENSE` — only after evaluating license compatibility.

### Research
- `docs/RESEARCH.md`
- `docs/RELATED_PROJECTS.md`
- `docs/COMPETITIVE_LANDSCAPE.md`
- `docs/SOURCES.md`
- `docs/PRIOR_ART.md`

### Hardware
- `docs/HARDWARE_COMPATIBILITY.md`
- `docs/BLUETOOTH_PROTOCOLS.md`
- `docs/INSTRUMENT_TRACKING.md`
- `docs/PRINTABLE_FIXTURES.md`
- `docs/CALIBRATION.md`

### Spatial computing
- `docs/ANDROID_XR.md`
- `docs/GRAPHENEOS_COMPATIBILITY.md`
- `docs/SPATIAL_ANNOTATIONS.md`
- `docs/OBJECT_TRACKING.md`
- `docs/FEATURE_RECOGNITION.md`

### Core capabilities
- `docs/GUIDED_METROLOGY.md`
- `docs/MEASUREMENT_PLANNER.md`
- `docs/MEASUREMENT_FUSION.md`
- `docs/CONSTRAINT_ENGINE.md`
- `docs/RECONSTRUCTION_OPTIONS.md`
- `docs/CAD_INTEGRATION.md`

### Architecture and UX
- `docs/ARCHITECTURE.md`
- `docs/DATA_MODEL.md`
- `docs/PROJECT_FORMAT.md`
- `docs/VIEWFINDER_UX.md`
- `docs/UX_WORKFLOWS.md`
- `docs/LINUX_COMPANION.md`

### Planning
- `docs/VALIDATION.md`
- `docs/EXPERIMENTS.md`
- `docs/MVP.md`
- `docs/ROADMAP_RESEARCH.md`
- `docs/TECHNICAL_RISKS.md`
- `docs/OPEN_QUESTIONS.md`
- `docs/DECISION_MEMORANDUM.md`
- `docs/adr/`

Use Mermaid diagrams where appropriate: system context, component architecture, measurement acquisition sequence, guided viewfinder state machine, measurement-planning feedback loop, geometric constraint graph, reconstruction data flow, Bluetooth driver architecture, Android-to-Linux processing and development dependency graph.

Avoid generating excessive documentation merely to satisfy filenames. Each document should contain substantive research, decisions or implementation guidance.

## 24. Agentic research workflow

Parallelize independent workstreams using subagents if supported:

1. Existing products, applications and prior art.
2. Bluetooth instruments and communication protocols.
3. Android ARCore, XR and GrapheneOS.
4. Computer vision and geometric feature recognition.
5. Mobile 3D scanning and reconstruction.
6. Dynamic measurement planning and constraint solving.
7. Precision measurement fusion.
8. Spatial instrument tracking and calibration.
9. CAD interoperability and parametric reconstruction.
10. Android architecture and viewfinder UX.
11. Linux companion architecture.
12. Licensing, dependency compatibility and privacy.
13. Accuracy testing and technical feasibility.

Each workstream should produce independently documented findings. Conduct a synthesis pass identifying contradictions, duplicate work, dependencies, reuse opportunities, unverified assumptions, major risks and recommended decisions.

Use primary sources wherever possible. Inspect actual source code for promising candidates. Record source URLs, repository commit identifiers where relevant and research dates. If internet access or necessary research capability is unavailable, document the limitation rather than inventing findings.

Distinguish verified facts, existing implementations, demonstrated capabilities, plausible approaches, untested hypotheses and future research objectives.

## 25. Final decision memorandum

Answer the following questions:

1. Does an existing application already accomplish this mission?
2. What is the closest existing commercial or open-source product?
3. Which existing projects should we reuse or fork?
4. What is genuinely novel or underserved?
5. Is the guided measurement viewfinder technically feasible?
6. Can the application determine which measurements are required for simple geometric objects?
7. Can physical measurements meaningfully constrain smartphone-derived geometry?
8. Can inexpensive Bluetooth calipers be reliably integrated?
9. Which specific calipers provide the best initial development platform?
10. What can realistically run entirely on Android?
11. What works on GrapheneOS?
12. What requires an external workstation?
13. What achievable accuracy is supported by existing evidence?
14. Can printable fiducial attachments enable useful instrument tracking?
15. Which geometric constraint solver should we use?
16. Which CAD generation approach should we use?
17. What should the MVP contain?
18. What should we explicitly exclude from the MVP?
19. What are the largest unresolved technical risks?
20. Which five feasibility experiments should we execute first?
21. What architectural decisions must be made before implementation?
22. Is Métrologie technically viable?
23. Is there a better approach to achieving the same user experience?

Provide a clear evidence-supported recommendation. End with a prioritized implementation backlog that can be handed directly to subsequent coding agents.

## 26. Instructions for execution

Begin by inspecting the current repository and development environment. Create a research plan and maintain a checklist of completed and outstanding workstreams. Conduct research before committing to architecture. Do not prematurely select frameworks, libraries or reconstruction algorithms.

Do not begin full application implementation during Phase 0. Small disposable feasibility prototypes may be proposed and documented, but production implementation should await review of research findings. Recommend integration of existing open-source components rather than creating replacements where appropriate. Challenge assumptions throughout.

The governing product objective is:

**Point the phone at a physical object. Let the intelligent viewfinder determine what needs to be measured. Follow its instructions using Bluetooth-enabled precision instruments. Progressively reconstruct an accurate, editable engineering model.**

Métrologie is not simply another 3D scanning application. It is an intelligent, spatially aware engineering measurement and reverse-engineering assistant.
