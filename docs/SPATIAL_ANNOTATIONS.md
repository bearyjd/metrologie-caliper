# Persistent spatial annotations in the viewfinder

Workstream WS-C. Research date: 2026-12-06. `[S#]` refers to `docs/sources/WS-C.md`. Companion docs: `OBJECT_TRACKING.md` (registration, movement), `ANDROID_XR.md` (APIs, `SpatialPerception`), `GRAPHENEOS_COMPATIBILITY.md` (ARCore-free mode).

**Labels:** VERIFIED, DEMONSTRATED, PLAUSIBLE (reasoned, untested), HYPOTHESIS, FUTURE.
**Method limits:** no on-device tests were run, no source repos inspected. Numbers marked "computed" are arithmetic on stated assumptions, not measurements.

---

## 1. What has to be drawn

From the brief (section 8), the annotation vocabulary is:

| Primitive | Geometry (object frame) | Status styling (brief section 8) |
|---|---|---|
| Linear dimension | two endpoints, offset direction, extension lines, arrowheads, text | confirmed = green solid, next = amber (animated), pending = neutral dashed |
| Diameter / radius | circle (centre, axis, radius), leader, symbol | same |
| Angle | vertex, two rays, arc | same |
| Feature highlight | face polygon, edge polyline, hole circle | outline or tint |
| Caliper placement hint | jaw contact points, measurement direction arrow | amber |
| Uncertainty / provenance tags | text or band on the dimension | distinct glyph per class |

**Value classes must be visually distinct, not just coloured:** instrument reading, visual estimate, mathematically inferred, user-assumed (brief section 3). Use line style, glyph, and text prefix as well as colour so colour-blind users and bright light are covered (PLAUSIBLE).

## 2. Coordinate strategies compared

| Strategy | How it works | Strengths | Failure modes | Verdict |
|---|---|---|---|---|
| A. World anchors only | Create ARCore anchors at hit-test points and attach annotations | Simple. Uses stock ARCore | Anchors exist only for the app instance, drift as ARCore refines its model, and should stay within 8 m of content [S21]. The ARCore world frame resets on pause/resume. Literature reports position errors above 10 cm for virtual objects on the best phones [S47]. Loop-closure jumps are reported [S46]. Tiny textureless objects give hit-tests poor depth [S6] | Rejected as the sole strategy |
| B. Object-frame via fiducial board | A printed AprilTag/ArUco/ChArUco board rigidly fixed to the object or its platen defines frame O. Annotations are stored in O. Per-frame PnP gives T_camera_object | Drift-free while the board is visible. Metric scale comes from the printed size. Persists across sessions. Independent of ARCore, so it also works in an ARCore-free build | Needs the board in view. Marker corner error and rotation error translate to overlay error (section 5). Occlusion of the board by hands and tools. Needs a fixture or a rigid placement of the object | **Primary** |
| C. Hybrid | B for registration. ARCore pose (or IMU) carries the camera between marker sightings. ARCore anchors serve only as a short-lived cache | Robust to marker dropout, smooth rendering, graceful degradation | Complexity of the fusion. A wrong T_world_object estimate looks worse than a frozen one | **Recommended (B with C as an add-on)** |

### 2.1 Transform chain

```mermaid
flowchart LR
  O["Object frame O (board-defined, stored in project)"]
  W["ARCore world frame W (valid for one worldEpoch)"]
  C["Camera frame C (per frame)"]
  O -- "T_C_O via marker PnP (when board visible)" --> C
  O -- "T_W_O (estimated, filtered)" --> W
  W -- "T_C_W via ARCore pose (always while tracking)" --> C
  A["Annotation (points in O)"] --> O
```

Per frame, choose the renderer transform T_C_O by quality ladder:
1. **Fresh marker PnP** (reprojection error and area above threshold): use it directly. It also updates T_W_O with a robust filter.
2. **No marker, ARCore TRACKING, T_W_O confident:** T_C_O = T_C_W * T_W_O. Mark annotations "bridged" (slightly dimmed, uncertainty halo grows with time since last marker).
3. **Tracking lost or T_W_O stale:** freeze annotations as a screen-space ghost with a "re-acquire board" prompt. **Never** keep them world-locked at a stale pose, because a wrong overlay is worse than none.

`worldEpoch` (see `ANDROID_XR.md` section 8) resets T_W_O whenever ARCore reinitialises (pause/resume, fold/unfold, tracking loss).

### 2.2 Registration state machine

```mermaid
stateDiagram-v2
  [*] --> UNREGISTERED
  UNREGISTERED --> ACQUIRING: board detected
  ACQUIRING --> REGISTERED: N consecutive valid PnP with low residual
  REGISTERED --> BRIDGED: board lost, ARCore tracking
  BRIDGED --> REGISTERED: board re-seen, residual small
  BRIDGED --> REACQUIRE: tracking lost or timeout
  REGISTERED --> OBJECT_MOVED: object-vs-board inconsistency
  OBJECT_MOVED --> ACQUIRING: user confirms / auto re-register
  REACQUIRE --> ACQUIRING: board detected
```

## 3. Rendering approach

**Pipeline (PLAUSIBLE design, not prototyped):**
1. Camera feed: ARCore `GLSurfaceView` background (or CameraX `PreviewView` in the ARCore-free mode).
2. Per-frame inputs: `PerceptionFrame` (pose, camera model, optional depth) from `SpatialPerception`.
3. Compute T_C_O and project annotation points with the camera model. Use the **same** distortion model as used for the marker PnP. Mixing a pinhole projection for overlay with a distortion-corrected PnP creates systematic offsets (PLAUSIBLE; the ARCore docs page for intrinsics does not mention distortion [S17]).
4. **2D overlay in Compose `Canvas`.** Lines, arrowheads, text, hit targets, and accessibility semantics. This keeps text crisp, allows haptics and TalkBack, and keeps styling in one UI toolkit.
5. **Optional GL/Filament pass** for the 3D proxy model (solid for occlusion, translucent for preview). Filament has Android AARs and active releases (v1.81.1 on 04 Dec) [S44]. SceneView wraps Filament and ARCore (Apache-2.0, v4.79.0, 2026-12-02) [S43] and is a fast prototype route, but does not need to be a permanent dependency.
6. Use the camera pose of the **same frame** as the image. Compose/GL latency of one frame is acceptable for slowly moved scenes. Fast hand motion will show swim (PLAUSIBLE).

**Dimension-line construction (deterministic):** extension lines offset from the feature by a fixed screen-space gap, dimension line offset in the plane nearest to the camera, arrowheads sized in screen pixels (not metres) to stay legible, text billboarded to the screen with a background halo, and automatic flipping to avoid text upside-down. Place the text outside the line when the projected length is shorter than the text.

**Level of detail:** cap simultaneous annotations (show next one fully, confirmed ones thin, pending ones minimal). Clutter is a core usability risk (see VIEWFINDER_UX owner).

## 4. Occlusion and depth

**What the platform offers.** ARCore depth is designed for occlusion of virtual content (VERIFIED) [S23]. The Raw Depth API adds a confidence image (0 to 255), where textureless regions usually get zero confidence [S7]. The depth range is 0 to 65 m with best accuracy at 0.5 to 5 m, and low-texture surfaces are imprecise [S6].

**Why that is not enough here (PLAUSIBLE):**
- Objects are 10 to 300 mm and viewed at about 0.2 to 0.6 m, at or below the documented sweet spot.
- Depth image resolution and error at this scale are unknown (on-device test D-4 in `ANDROID_XR.md`). An external study reports 23 to 30 cm error against LiDAR on a OnePlus 6 in a room scene [S48], which is the wrong regime but shows how coarse the output can be.
- Thin dimension lines (2 to 4 px) against a depth edge that is blurred over many pixels will flicker.
- Metal and glossy parts (typical for the target use) and textureless parts yield sparse raw depth.

**Tiered occlusion strategy:**
| Tier | Method | Determinism | Use |
|---|---|---|---|
| 1 | **Model-based**: render the fitted primitive or CAD proxy into a depth buffer and depth-test annotations against it | High | Primary, available once a primitive is chosen (rectangular block, cylinder) |
| 2 | **Plane-based**: hide anything below the table plane (ARCore plane, or the board plane) | High | Always |
| 3 | **Depth-map soft occlusion**: sample raw depth only where confidence exceeds a threshold, fade rather than cut | Low | Large features only, optional |
| 4 | **Engineering convention**: hidden features drawn dashed, and an "X-ray" toggle | n/a | Default for hidden faces |

Because dimension lines for opposite faces are by definition hidden for part of the orbit, drawing them dashed through the model (convention) is both honest and robust.

## 5. Error budget and drift (what we know)

**Published numbers** (see `ANDROID_XR.md` section 2.7 for detail):
- ARCore on an LG V60 (ARCore 1.29): final drift error 0.07 to 0.12 m on 84 to 514 m indoor and outdoor walks, 3.98 m on a stair sequence, 140 m on a 3 km drive. It diverged under fast motion or poor light [S45] (DEMONSTRATED).
- Position error of virtual objects above 10 cm, even on the best smartphones [S47] (VERIFIED abstract).
- ARCore's more aggressive visual loop closure produced track "jumps" in ADVIO [S46] (search snippet only).
- Tag benchmarks: AprilTag position error about 2.9 mm and rotation about 0.03 deg, ArUco about 8 to 10 mm and 0.08 to 0.25 deg in one benchmark. A drone study reports 12 to 16 mm median position error and 3.4 to 8.8 deg orientation error at 640x480 to 1280x720 [S57] (DEMONSTRATED, not phones, not a printed board at close range).
- AprilTag error is dominated by viewing-geometry effects (yaw about the vertical axis) [S58].

**Computed lateral overlay error from a rotation error** (arithmetic, assumption: lever arm equals camera-to-feature distance d):
| Pose rotation error | at d = 0.3 m | at d = 0.5 m |
|---|---|---|
| 0.1 deg | 0.5 mm | 0.9 mm |
| 0.5 deg | 2.6 mm | 4.4 mm |
| 1.0 deg | 5.2 mm | 8.7 mm |
| 3.0 deg | 15.7 mm | 26.2 mm |

So a few degrees of marker-pose rotation error gives centimetre-level overlay error, which is why board size, number of tags, camera resolution, and corner-refinement matter (OBJECT_TRACKING E7-B).

**Framing that must be preserved in the product.** The overlay guides the user. It is not a measurement. Dimension values come from the caliper (instrument readings) and the model. Overlay error must therefore never be written into a measurement as if it were data.

## 6. Relocalization

- **ARCore has no persistent local map.** Anchors are stored in the app and valid only for that app instance [S21]. Cloud Anchors and Geospatial require network and Google services [S14][S15], and are excluded by the offline-first principle.
- **After pause/resume, tracking loss, or fold/unfold,** the world frame restarts (PLAUSIBLE; confirm with D-9). Relocalisation is therefore **re-detection of the board** (strategy B).
- **ARCore Augmented Images** can act as a coarse, built-in relocaliser. Up to 20 images tracked, minimum reference 300x300 px, quality score at least 75, moving images supported, physical size improves tracking [S13]. Pose accuracy is not documented, so use it for **initial acquisition**, then refine with PnP on tag corners.
- **Feature-only registration** (no board) would need stored keyframes plus local features or a point-cloud match. It is possible but not demonstrated here (FUTURE). The MVP should require the board, or the user taps three reference points (manual registration).
- **Jetpack XR (FUTURE):** ARCore for Jetpack XR 1.0.0 has persistent anchors [S4] on Android XR devices, and OpenXR on Android XR lists marker/AprilTag tracking and object tracking [S27]. A future provider may relocalise natively.

## 7. Moving or rotating objects
See `OBJECT_TRACKING.md`. Summary: when the object is rigidly bound to the board, object motion equals board motion, and PnP handles it. When the object sits on a fixed board and is moved, a separate consistency check is needed.

## 8. Persisted annotation record (proposal for the data-model owner)
```text
Annotation {
  id, kind: LINEAR|DIAMETER|RADIUS|ANGLE|HIGHLIGHT|CALIPER_HINT,
  frame: "object",                       // always object frame O, millimetres
  geometry: { points[], axis?, normal?, offsetDir? },
  valueClass: INSTRUMENT_READING | VISUAL_ESTIMATE | INFERRED | ASSUMED | PENDING,
  measurementId?: ref, plannedMeasurementId?: ref, uncertainty_mm?,
  registrationQuality_at_creation: {source, residual_px, boardId, boardPoseSigma},
  createdAt, supersedes?
}
```
Never store ARCore anchor IDs or world poses as truth. They are reproducible only within a `worldEpoch`.

## 9. Experiments (briefs experiments 4 and 5)

### E4. Persistent AR dimension annotations (brief experiment 4)
- **Hypothesis (HYPOTHESIS):** annotations authored in an AprilTag-board frame stay within 3 mm median of the true feature over 10 orbits at 0.3 to 0.6 m, and survive tracking loss and re-acquisition.
- **Setup:** Pixel 10 Pro Fold, ARCore SDK 1.57.0 sample plus OpenCV/AprilTag. A 3D-printed or machined step block with 1 mm-precision features on a printed A4/A3 board.
- **Metrics:** overlay error measured in image by projecting known corner positions versus detected corners; time to re-acquire; frame time of the overlay.
- **Success:** median at most 3 mm, 95th percentile at most 6 mm at 0.4 m, re-acquire within 1 s, overlay under 8 ms per frame.
- **Go/no-go:** if the median exceeds 5 mm after fusion, fall back to photo-based 2D annotation (roadmap Phase 2) and ship the spatial overlay as "approximate". Complexity: medium (about 2 to 3 weeks).

### E5. Associate readings with selected spatial features (brief experiment 5)
- **Hypothesis:** a touch-selected feature (edge, hole) in the object frame can be bound to the active planned measurement, and a mock BLE reading attaches to it deterministically.
- **Success:** 100% correct association over 50 scripted trials, with one-tap correction, and the stored record carries object-frame geometry, registration quality, and the instrument value.
- **Go/no-go:** failure is a UX problem, not feasibility. Complexity: low to medium. Depends on the data-model owner.

---

## Recommendations
1. Adopt **object-frame annotations with fiducial registration (B), fused with ARCore pose (C)**. Never persist world poses.
2. Make 2D Compose overlay the primary annotation renderer. Add a small Filament/GL pass only for the proxy model and tier-1 occlusion.
3. Use **model-based and plane-based occlusion first**, depth-based soft occlusion last, and dashed hidden lines as the default convention.
4. Show registration quality visibly (fade or halo) and refuse to world-lock at stale poses.
5. Run E4 early. It decides whether spatial overlay is a Phase 3 feature or demoted to photo annotation.
6. Keep the annotation record free of ARCore types. Store `registrationQuality_at_creation` for provenance.
7. Use SceneView only as a prototype shortcut. It has a single named maintainer [S43].

## Open questions / unverified
- Actual overlay error on the Pixel with a printed board at 0.3 to 0.6 m (E4, E7-B).
- Whether ARCore's CPU image is distortion-corrected and what its real intrinsics are (D-5).
- Depth map resolution and noise at bench scale (D-4).
- Whether a Compose overlay over a GL camera surface keeps pace at 30 fps on Tensor G5 with ARCore and marker detection running (D-8).
- ARCore tracking behaviour in tabletop posture and across fold/unfold (D-9).
- No published ARCore orbit-scale drift numbers on Pixel hardware were found. The literature is walking-scale on older phones.
- Jetpack XR `SpatialAnnotation` (experimental) was not evaluated beyond its API page [S24].
