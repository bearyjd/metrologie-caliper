# Guided viewfinder UX (Wave 2: UX synthesis)

Date: 2026-12-06. Scope: the guided viewfinder as the primary interface (brief §4, §8, §16). Companion docs: `UX_WORKFLOWS.md` (end-to-end flows, application modes), `GUIDED_METROLOGY.md` (how guidance is computed and worded).

**Method and limits.** This is a synthesis of the wave-1 documents. No new web research was done, nothing was prototyped, no screen was tested with a user, and nothing was run on a Pixel. Source documents are cited by file and section. Evidence labels follow `workstreams/_RULES.md`: VERIFIED, DEMONSTRATED, PLAUSIBLE, HYPOTHESIS, FUTURE. Anything labelled PLAUSIBLE or HYPOTHESIS here is a design claim to be tested in the usability trials listed in section 14. Every numeric accuracy figure inherited from wave 1 is a placeholder until the experiments in `SYNTHESIS.md` replace it.

**Decision baseline.** `SYNTHESIS.md` §6 lists nine decisions. This document refers to them as D1 to D9:

| ID | Decision | UX consequence |
|---|---|---|
| D1 | Board-first, ARCore-optional spatial layer; annotations in the object (board) frame | Registration state is a first-class UI element. Annotations never depend on ARCore anchors |
| D2 | Caliper-authoritative dimensions; provenance ESTIMATED / MEASURED / INFERRED / ASSUMED is first-class | The visual language must make four value classes distinguishable without colour |
| D3 | Template-driven planner; "determined" is not "verified" | The status line has four states, not a percentage |
| D4 | Three driver families (HID wedge, vendor GATT, ESP32 open profile) | Capture methods differ per family; hands-free options depend on the driver |
| D5 | `foss` and `arcore` flavours | The same UI must run without ARCore; degradation is a normal state |
| D6 | CAD export by code generation plus DXF/SVG/STL/3MF on device | Export is a screen in the flow, not a mode |
| D7 | Companion optional | Nothing in the viewfinder may need a network |
| D8 | Tracking ladder: Levels 1-2 MVP; caliper tag Levels 4-6 behind Exp 13 | MVP guidance shows where to measure; it does not watch the jaws |
| D9 | Kotlin, KMP common module for planner/model | The viewfinder renders a planner state; it computes no geometry or DOF itself |

---

## 1. The thesis, adapted to the evidence

The brief's governing sentence is: point the phone at an object, let the viewfinder decide what to measure, and guide the user. Seven independent investigations converge on a narrower mechanism (`SYNTHESIS.md` §1): **the caliper supplies the dimensions, and vision supplies identity, association and layout.** The realistic viewfinder is a *board-registered, template-driven guidance surface*, not free-space AR.

What this means for the interface:

1. **The viewfinder is a guidance surface, not a measuring surface.** Overlay error is not measurement error and must never be written into a value (`SPATIAL_ANNOTATIONS.md` §5). A 1 degree pose rotation error is about 5 mm of overlay error at 0.3 m (computed, WS-C). The overlay tells the user *where to put the jaws*. The number on screen comes from the instrument.
2. **A template, not object recognition, starts the session.** The user picks or confirms a part template (block, plate with holes, cylinder, stepped shaft, flange, L-bracket, slot). A light classifier may propose one later. Discrete choices (hole count, pattern) enter as marked assumptions (`MEASUREMENT_PLANNER.md` §3.3).
3. **A printed board is the datum** (D1). The viewfinder must show whether the board is registered, because that is what makes annotations trustworthy.
4. **The planner decides what is next; the viewfinder displays it** (D3, D9). The viewfinder is a pure function of a planner state plus a registration state plus an instrument state (contract in `GUIDED_METROLOGY.md` §2).
5. **Everything must degrade to a checklist.** With no board, no ARCore and no recognition, the same planner runs over a schematic (`MEASUREMENT_PLANNER.md` §11, brief §4 last paragraph). The degradation ladder is section 13.

### 1.1 Brief §4, step by step

| Brief §4 step | What the evidence supports | UX treatment |
|---|---|---|
| 1. Open viewfinder, point at object | Viewfinder yes. The part should sit on or beside a board (D1) | First screen after project setup: live preview with a "find the board" prompt |
| 2. App identifies the object, estimates geometry | Identification: user picks a template (PLAUSIBLE route). Estimates from a calibrated 2D view only, about 0.05-0.15 mm hypothesis (`FEATURE_RECOGNITION.md` §1). ARCore depth cannot see holes under about 100 mm | Template picker plus optional ghost proposals from recognition. No estimate shown as a value without the estimated encoding (section 3) |
| 3. User moves around the object | Not required by the planner. Best vision geometry is near-orthographic (top-down). Oblique views raise parallax terms (`FEATURE_RECOGNITION.md` §3.2) | Default is a "plan view" with guidance to hold the phone nearly face-on. Orbiting is optional, for context and for hidden faces |
| 4-5. Recognise features, build a preliminary model | Proposals only (confirm / reject / correct). Template geometry gives the preliminary model | Ghost overlays; template schematic is the model preview |
| 6-8. Planner chooses; dimensions appear; next is highlighted | Supported: planner on templates (D3) | Core of the interface (sections 3 and 6) |
| 9-11. Position caliper, instrument transmits, app associates | Association by the *active planned item* (Level 1-2). Jaw tracking is research (Levels 4-6) | One amber item at a time; capture binds to it |
| 12-14. Model updates, planner recalculates, missing / redundant / inconsistent / uncertain | Supported | Status line, DOF counter, redundancy count, conflict flags |
| 15-16. Sufficiently constrained; review, edit, export | Supported. "Sufficient" needs an accuracy class | Review screen and export gate (`UX_WORKFLOWS.md` §7) |

---

## 2. Screen architecture

### 2.1 Layers (bottom to top)

1. Camera preview (ARCore background, or CameraX `PreviewView` in the ARCore-free build; `SPATIAL_ANNOTATIONS.md` §3).
2. Registration layer: board outline, detected tag count, quality ring.
3. Feature layer: ghost proposals (recognition), confirmed feature outlines, datum markers.
4. Dimension layer: dimension lines, diameters, leaders. Drawn in a Compose `Canvas` from object-frame points projected with the same camera model as the marker PnP (PLAUSIBLE, `SPATIAL_ANNOTATIONS.md` §3).
5. Active-item layer: amber contact endpoints, measurement direction arrow, jaw-mode icon.
6. HUD: instrument chip, live reading, progress and model status, registration chip.
7. Controls and sheets: capture banner, item list, model preview, settings.

An optional GL/Filament pass supplies the 3D proxy model for tier-1 occlusion. Everything else is 2D, so text stays crisp and TalkBack semantics, haptics and hit targets work in one toolkit (`SPATIAL_ANNOTATIONS.md` §3).

### 2.2 Wireframe A: portrait, unfolded or phone-sized, live view

```text
+--------------------------------------------------+
| [BLE] Sylvac S_Cal  * connected  bat 80%   [REG]  |  <- status row: instrument chip, registration chip
|   mode: OUTSIDE        live  12.34 mm   (stable) |
+--------------------------------------------------+
|                                                  |
|     camera preview, board visible at edges       |
|                                                  |
|        ==== plate outline (confirmed) ====       |
|        |                                  |      |
|        |   (o)         (o)                |      |   (o) = hole ghost, hole 1..4
|        |    <-- 8.02 -->                  |      |   (solid green, check badge = measured)
|        |   (o)         (o)                |      |
|        ==================================       |
|     |<-- 59.98 ---------------------->|        |   green: measured L
|     |<-- [ 40 ]  ........ ?  ......... |        |   dashed neutral: pending W
|     >>> AMBER: ligament edge -> hole 1 >>>       |   amber: ACTIVE item with contact points
|                                                  |
+--------------------------------------------------+
| NEXT 4/9  Edge ligament X, outside jaws          |
| "Close the jaws on the left plate edge and the   |
|  near wall of hole 1."          [Skip] [Why?]    |
+--------------------------------------------------+
| DETERMINED 3/8  checks 0/4   status: UNDER       |  <- segmented bar + status text
| [list] [model] [undo]            [capture: BTN]  |
+--------------------------------------------------+
```

### 2.3 Wireframe B: capture banner (after a reading arrives)

```text
+--------------------------------------------------+
| CAPTURED  8.02 mm   outside jaws   item 4/9      |
| plausible (within expected range)                |
|                                                  |
|   [Confirm]    [Retake]    [Reassign...]         |
|   auto-confirms in 1.5 s  (say "retake" to stop) |
+--------------------------------------------------+
```

### 2.4 Wireframe C: landscape tabletop / inner display split

```text
+------------------------------+-----------------------------+
| LIVE VIEW (plan view)        | PLAN                        |
| board registered  q=good     |  1 L   59.98 ±0.04  [M] v   |
|                              |  2 W   40.01 ±0.04  [M] v   |
|   (annotated part)           |  3 T    4.02 ±0.04  [M] v   |
|                              |  4 d    8.02 ±0.07  [M] v   |
|                              |> 5 edge lig X   ...   NEXT  |
|                              |  6 edge lig Y   ...  pending|
|                              |  ...                        |
| [instrument chip] 12.34 mm   | MODEL  (schematic + 3D)     |
|                              |  status: DETERMINED, UNVER. |
+------------------------------+-----------------------------+
```

### 2.5 Wireframe D: cover screen, compact "caliper coach"

Used when the phone is folded (cover display) or when the user wants a minimal view. The cover display's size is not recorded in the repo (`ANDROID_XR.md` §3 notes the cover camera spec was not found), so this layout is size-agnostic.

```text
+----------------------------+
| NEXT 5/9   OUTSIDE jaws    |
| Edge ligament X            |
| [diagram: jaws on edge     |
|  and hole wall]            |
|                            |
| live  12.34 mm   (stable)  |
| [Confirm]  [Retake]  [Skip]|
| 3/8 determined  UNDER      |
+----------------------------+
```

The cover layout has **no camera overlay**. It is the guided-checklist surface (rung L4 in section 13) and also the hands-free coach: large text, large buttons, audio on.

---

## 3. Annotation visual language

### 3.1 Two orthogonal axes

The brief mixes two different things under "colour": the **workflow status** of a planned reading, and the **provenance class** of a value (brief §3: visual estimate, instrument reading, inferred, user assumption). They must not share one channel.

- **Status** (what the user should do): PENDING, ACTIVE, CAPTURED (unconfirmed), CONFIRMED, CONFLICT, WAIVED. These map to `PlannedMeasurement.status` (`MEASUREMENT_PLANNER.md` §5).
- **Provenance** (what the number is): MEASURED, INFERRED, ESTIMATED, ASSUMED (D2, `MEASUREMENT_PLANNER.md` §4).

**Rule G1: green means a confirmed instrument reading and nothing else.** Visual estimates, inferred values and assumptions are never green. This protects the honesty principle (brief §3) and keeps "green" meaning "a human verified a caliper number".

### 3.2 Status encoding

| Status | Colour (design choice, Okabe-Ito based) | Line | Terminator | Badge glyph | Text prefix | Motion |
|---|---|---|---|---|---|---|
| PENDING | grey, 60% opacity | dashed (6 on, 4 off px) | open arrow | empty circle | none, value shown as `?` or hidden | none |
| ACTIVE (next) | amber `#E69F00` | thick solid, with a double bracket at the contact endpoints | filled arrow plus jaw icon | solid triangle (play) | `NEXT` | slow pulse, with a static alternative (thicker ring) when reduce-motion is set |
| CAPTURED, unconfirmed | amber, solid | solid, thin | filled arrow | question mark in circle | `?` after value | none |
| CONFIRMED | bluish green `#009E73` | solid | filled arrow | check mark in circle | none (clean number) | one 300 ms flash on commit |
| CONFLICT | vermillion `#D55E00` | solid with a zig-zag break | open arrow | triangle with exclamation | `!` before value | none (never blinking) |
| WAIVED | grey | dotted | none | slashed circle | strike-through | none |

Okabe-Ito colours are chosen because the palette was designed to be distinguishable under common colour-vision deficiencies (general knowledge, not verified in this repo; PLAUSIBLE). The exact hex values are a starting point to check with a colour-vision simulator (test V3).

### 3.3 Provenance encoding (applies on top of status)

| Class | Meaning (planner rule) | Value text | Line / geometry | Badge | Notes |
|---|---|---|---|---|---|
| MEASURED | A direct reading equals this parameter, captured and confirmed | `12.34` plain, instrument digits | solid, filled terminators | circle with check ("M") | typed values from a non-connected instrument: same class, with a pencil glyph and `typed` in the long-press detail (open question in section 15) |
| INFERRED | Determined by several readings, none of which is the parameter | `(40.02)` in parentheses, derived digits (see `GUIDED_METROLOGY.md` §8) | double line (two parallel strokes) | "fx" badge | Parentheses follow the drawing convention for reference dimensions (principle only; the standard was not read) |
| ESTIMATED | Visual prior only, no reading supports it | `≈ 8` coarse digits, tilde | wavy or dotted line, hollow terminators | tilde badge | never green, never counted as progress (planner rule: prior never counts toward "determined") |
| ASSUMED | Fixed or tied by a user-accepted assumption (e.g. equal diameters) | `8.02 =` with equals sign, plus assumption name on long-press | solid but hatched band under the line | lock / pin badge | tap opens the assumption with its test reading ("test: measure hole 2") |

Four channels carry the class: line pattern, terminator shape, value text format and a badge glyph. Colour is a fifth channel and is allowed to fail.

### 3.4 Colour-independence and legibility rules

1. Every status and every class is distinguishable in a greyscale screenshot (test V3). If two states collide in greyscale, the encoding is wrong.
2. Text is never the only carrier of "this is estimated": the badge and line pattern also change.
3. Every annotation gets a **halo** (dark outline around light text, light outline around dark text). Bright bench light, metal glare and printed boards make a single-colour thin line unreadable (PLAUSIBLE; test V2 outdoors/bright).
4. Touch targets 48 dp minimum, regardless of the on-screen size of the feature. A hole 4 mm across may be 30 px on screen. The hit target is a leader pill beside it, not the hole.
5. Text size follows system font scale. Dimension text is billboarded to the screen and flipped to stay upright (`SPATIAL_ANNOTATIONS.md` §3).
6. Reduce-motion: no pulsing, no flashes. Replace by static emphasis.
7. TalkBack: every annotation is an accessibility node with a full-sentence label, for example "Plate length, confirmed instrument reading, 59.98 millimetres, plus or minus 0.04, outside jaws." (Compose semantics. Whether TalkBack is realistic while operating a caliper is untested.)
8. Dark/light themes are separate palettes. Contrast is checked per theme, not assumed.

### 3.5 Clutter and level of detail

From `SPATIAL_ANNOTATIONS.md` §3: show the ACTIVE item fully, CONFIRMED items thin with value only, PENDING items minimal (dash plus badge). Hard cap on simultaneous full annotations (proposal: 1 active, 6 confirmed with values, rest collapsed into the list). Hidden-face dimensions are drawn dashed through the model (engineering convention) and never z-tested against ARCore depth in the MVP (section 9).

### 3.6 Legend

A one-tap legend sheet shows all 6 statuses x 4 classes. First-run shows it once (`UX_WORKFLOWS.md` §2). The legend is also the test fixture for greyscale checks.

---

## 4. Uncertainty indicators

Four different uncertainties must not be blended:

| What | Source | Where shown | Channel |
|---|---|---|---|
| **Value uncertainty** (U, k=2, with basis) | Instrument profile + technique budget (`VALIDATION.md` §2.3) | Next to the value, second line, small: `±0.04` plus basis badge (`datasheet`, `gauge-checked`, `assumed`) | Text, plus error-bar tick marks on the dimension line for ESTIMATED/INFERRED |
| **Resolution** (display step) | Instrument (Sylvac reports it in-band; HID does not) | Instrument chip only | Text. Never next to a dimension value, so that a 0.01 mm step is not read as accuracy |
| **Registration quality** (overlay error) | `ObjectFrameTracker`: tag count, reprojection RMS, time since last marker (`OBJECT_TRACKING.md` §6) | Registration chip and the opacity/halo of the whole annotation layer | Ring colour plus text (`good`, `bridged`, `lost`) plus opacity (100%, 60%, ghost) |
| **Model status** | Planner (DOF, redundancy, residual test) | Status line | Text from a fixed set of four states (section 6) |

Rules:

- **Value uncertainty** for ESTIMATED values is a *visible band* around the dimension line (width = k sigma in object mm, minimum 6 px). For MEASURED values no band is drawn, because the uncertainty (about 0.04 mm) is far below what a 2D overlay can show. Drawing a hairline band there would imply precision the overlay does not have. The numeric U is enough.
- **Registration quality** is a property of the overlay, not of any measurement, and is never stored as one. It is stored in `registrationQuality_at_creation` for provenance only (`SPATIAL_ANNOTATIONS.md` §8).
- A reading is never shown as more precise than the technique warrants. The 0.01 mm display step appears only in the live-reading widget, which is explicitly "what the instrument shows". Detailed wording in `GUIDED_METROLOGY.md` §8.

---

## 5. Instrument status and live reading

### 5.1 Instrument chip (always visible)

| State | Chip text | Icon | When |
|---|---|---|---|
| NONE | `No instrument` | slashed gauge | Manual-only. Typed entry enabled |
| SCANNING | `Searching...` | animated radar (static in reduce-motion) | BLE scan (`BLUETOOTH_SCAN` with `neverForLocation`) |
| CONNECTING | `Connecting <name>` | spinner | GATT connect |
| IDLE | `<name> connected` | gauge | Connected, no valid value yet |
| STREAMING | live value shown | gauge with pulse | Sylvac SDS notify, or ESP32 stream |
| BUTTON-ONLY | `<name> (button)` | hand-press icon | HID wedge or indicate-only. No live value exists |
| KEY-SINK ARMED | `Keyboard caliper ready` | keyboard icon | HID wedge: foreground key sink active, device filter set |
| STALE | `No data for N s` | warning | Streaming driver silent |
| LOW BATTERY | `bat 12%` | battery | Battery service (Sylvac `0x180F`) |
| LOST | `Reconnecting...` | broken link | Disconnected. App retries; captures paused |

States STREAMING vs BUTTON-ONLY are the important distinction. **HID wedge calipers deliver one value per button press** and no live value, no unit and no resolution (`BLUETOOTH_PROTOCOLS.md` §4). The live-reading widget is therefore *absent* for them, not zero. The UI says so ("This caliper sends a value when you press its data button") instead of showing an empty field.

### 5.2 Live reading widget

```text
 LIVE   12.34 mm        mode: OUTSIDE (you set)    [hold: peak]
 ........|########|....   stability ring: filling = stable
```

- Large monospace digits as displayed by the instrument (instrument digits, so the user can compare with the caliper's LCD).
- Unit, and instrument-reported measuring mode if known (Sylvac Parameters bitmap: min / max / delta, bits 1-0, `BLUETOOTH_PROTOCOLS.md` §3.1). A non-normal instrument mode is shown prominently, because a "max" reading would otherwise be treated as a normal length (`BLUETOOTH_PROTOCOLS.md` §8).
- **Jaw mode is user-declared**, not instrument-reported (WS-B: calipers report outside/inside/depth only by user context). The widget shows "you set" and the planner item's required mode. If they differ, the widget shows a mismatch note. The app cannot detect a wrong mode by itself.
- Stability ring: fills while the value is within the stable window (`GUIDED_METROLOGY.md` §5). Absent for button-only drivers.
- Zero-check chip: after connecting and after each mode switch the app offers "close jaws, check zero" (zero offset of 0.01-0.03 mm is a plausible systematic, `VALIDATION.md` §2.2).

---

## 6. Progress, completeness and model status

### 6.1 Status line (four states, from the planner)

| Status | Meaning | Text shown | Colour / glyph |
|---|---|---|---|
| UNDER-CONSTRAINED | DOF > 0: some parameter rests on a visual prior | `UNDER: 3 of 8 determined` | neutral, open circle |
| DETERMINED, UNVERIFIED | DOF = 0, redundancy 0 | `DETERMINED, not verified: add checks` | amber, half-filled circle |
| VERIFIED | DOF = 0, assumptions tested, redundancy above threshold, accuracy class met | `VERIFIED for <class>` | green only if every counted value is MEASURED or INFERRED from confirmed readings; check-in-shield glyph |
| INCONSISTENT | Residual test failed | `INCONSISTENT: 1 suspect reading` | vermillion, warning triangle |

**Rule G2: there is no single "percent complete".** A model with DOF 0 and no checks is "determined, unverified", not done (`MEASUREMENT_PLANNER.md` §4, recommendation 6). The progress control is a *segmented bar with two counts*:

```text
 determined  [########..]  8/8   (DOF 0)
 verified    [##........]  2/5   checks passed (redundancy 2)
 accuracy    class: functional print   dims in class 6/8
```

The counts come from the planner: rank over parameter count, passed checks over planned checks, output dimensions within the class target (`MEASUREMENT_PLANNER.md` §7). The numbers 8 and 5 above are the worked 2x2 plate example, not measured.

### 6.2 Item list ("Plan")

A bottom sheet lists every `PlannedMeasurement` with role (REQUIRED, REFINEMENT, CHECK, ASSUMPTION_TEST), status glyph, provenance badge and value with U. Sorting follows planner order. Tapping an item makes it ACTIVE, which is how the user overrides the planner. Dependencies are shown inline: `pending d` for a reading that cannot yet be interpreted (`MEASUREMENT_PLANNER.md` §11).

### 6.3 Why additional readings would help

The brief asks the viewfinder to say whether more readings would improve accuracy. The planner can report, per output dimension, current sigma versus the class target and which reading would close the gap. The UI surfaces this as one line: `Hole pitch X: ±0.064 now, ±0.032 with one extra span reading [Add]` (placeholder numbers from `MEASUREMENT_PLANNER.md` §9).

---

## 7. Confirm and correct flows

### 7.1 Captured reading

Every incoming reading becomes CAPTURED (proposed). The capture banner (wireframe B) shows value, item, mode and a plausibility verdict. Confirmation policy depends on capture method (full matrix in `GUIDED_METROLOGY.md` §5.3):

- Instrument-button press on a streaming caliper: timed auto-confirm (default 1.5 s, cancellable) when plausible. Waits for a tap when implausible.
- HID wedge: always waits for a tap or voice confirm (`BLUETOOTH_PROTOCOLS.md` §4, recommendation 4).
- Auto-stable capture: waits for a tap in the MVP, until the false-capture rate is measured (`INSTRUMENT_TRACKING.md` §6).

### 7.2 Correct

| Intent | Gesture | Result (append-only, `Measurement.supersedes`) |
|---|---|---|
| Wrong reading, same feature | Retake (button, voice "retake") | Previous reading superseded, retained in the log |
| Right reading, wrong item | Reassign: choose from a list ranked by closeness of `h(theta)` to the reading | New revision with new association; planner replans |
| Typo or HID parse fault | Edit value | New revision, provenance flagged `typed correction`; raw frame retained |
| Feature wrongly proposed by recognition | Reject (stored as an observation, suppresses re-proposal) | Ghost removed (`FEATURE_RECOGNITION.md` §5) |
| Feature wrongly extended or classed | Drag/retype extent or class | Feature `Corrected` then `Confirmed` |
| Skip a reading | Skip, or Waive with a reason | WAIVED; planner lists consequence ("pitch X stays estimated") |
| Assumption doesn't hold | Relax assumption | Adds parameters; planner replans |

Undo is always one tap (and a voice command), and walks back through the revision log. No reading is deleted.

### 7.3 Conflicts

On INCONSISTENT status the viewfinder highlights the suspect readings (vermillion), lists leave-one-out candidates ranked by normalised residual and low redundancy number, and offers a proposed disambiguating reading (`MEASUREMENT_PLANNER.md` §6.4). The user is never silently overridden. Flow: `UX_WORKFLOWS.md` §6.

---

## 8. Model preview

- **MVP (Phase 2):** a 2D schematic generated from the template's geometry program, drawn next to or under the live view. Dimensions colour/pattern-coded with the same provenance encoding. Parameters not yet determined are drawn at their prior value with the ESTIMATED style (wavy outline).
- **Later (Phase 3+):** a 3D proxy with orbit, X-ray toggle for hidden dimensions, and a section-view toggle. The proxy is also used as the tier-1 occlusion mask in the live view (`SPATIAL_ANNOTATIONS.md` §4).
- The preview updates on every planner state change (target latency: the Phase 8 criterion of p95 under 100 ms reading-to-annotation, `VALIDATION.md` §7.1, is a placeholder).
- The preview carries the export-readiness stamp: status line text plus the list of active assumptions.
- The preview never "heals" unconfirmed values. An ESTIMATED parameter stays visibly estimated in the model even if it looks plausible.

---

## 9. Occlusion and relocalisation

### 9.1 Occlusion (from `SPATIAL_ANNOTATIONS.md` §4)

| Tier | Method | UX consequence |
|---|---|---|
| 1 | Model-based: depth-test annotations against the fitted proxy | Dimension lines on far faces disappear behind the part, or are dashed. Needs a chosen template |
| 2 | Plane-based: hide anything below the board plane | Always on |
| 3 | Depth-map soft occlusion (confidence-gated) | Off by default. ARCore depth is cm-level at bench scale, so thin lines would flicker |
| 4 | Convention: hidden features dashed, X-ray toggle | Default for hidden faces |

Because the depth route is weakest exactly where the user works (10-300 mm parts at 0.2-0.6 m), the MVP draws hidden dimension lines dashed rather than trying to hide them.

**Hands, caliper and board.** The user's hands and the caliper will cover the board and the feature being measured. Evidence-based mitigations: a board layout that leaves the centre free and keeps at least 3 tags visible from any bench azimuth (`OBJECT_TRACKING.md` §3); ARCore bridging across dropouts when available; and the "hold steady" prompt when registration is lost. Interface rule: **while the jaws are in contact, the viewfinder may not depend on seeing the contact area**. The ACTIVE annotation is drawn but the user is not asked to look at the screen to capture (hands-free section 10).

### 9.2 Registration states and what the user sees

States are the machine from `SPATIAL_ANNOTATIONS.md` §2.2.

| State | Trigger | Annotation treatment | Chip text | Prompt |
|---|---|---|---|---|
| UNREGISTERED | No board seen | None drawn, schematic fallback available | `No board` | "Put the part on the board. Need 3 corners visible." |
| ACQUIRING | Board detected, N consecutive valid PnP not yet reached | Ghost outline only | `Locking...` | "Hold still" |
| REGISTERED | Fresh marker pose, low residual | Full (100%) | `Registered, good` | none |
| BRIDGED | Board lost, ARCore tracking | 60% opacity, halo widens with time since marker | `Bridged 3 s` | none, then "Show the board" after a timeout |
| REACQUIRE | Tracking lost or bridge timed out | **Ghost frozen in screen space**, never world-locked | `Lost board` | "Show the board to continue" |
| OBJECT_MOVED | Object-vs-board inconsistency | Annotations dimmed, capture paused | `Part may have moved` | "Did the part move? [It moved: re-register] [No]" |

**Rule G3 (from WS-C): a wrong overlay is worse than none.** The renderer never keeps annotations world-locked at a stale pose. In the ARCore-free build there is no bridging beyond a short gyro integration, so BRIDGED collapses to ACQUIRING/REACQUIRE.

Capture is **not** blocked in BRIDGED, REACQUIRE or while the screen is a ghost: readings do not depend on registration (D2). The capture banner records the registration state at capture (`registrationQuality_at_creation`).

### 9.3 Object movement

The MVP requires a rigid or located setup (`OBJECT_TRACKING.md` recommendation 2): a 3-2-1 jig or L-stops on the board, so object motion equals board motion (case M1). Movement detection for loose parts is by (1) the instrument-consistency check (a reading far from the model prediction), (2) an explicit "I moved the part" gesture, and (3) optional appearance checks only where reliable. Metal and textureless parts give little signal for (3) (E7-C). Turning the part over is a first-class gesture: "Re-register: pick a known face and edge", after which annotations rebind to the new part sub-frame.

### 9.4 Fold and unfold

Fold/unfold changes window size and the active physical camera, and may restart the ARCore world frame (`ANDROID_XR.md` §3; D-9 unverified). Because annotations live in the object frame (D1), this costs a REACQUIRE, not lost work. The UI must say "Re-acquiring board", never fail silently.

---

## 10. Hands-free interaction

Both hands are busy: one holds the caliper, the other holds or steadies the part (brief §8). The screen is a glance surface, not an input surface, during a reading.

### 10.1 What each capture method needs

| Capture method | Needs a streaming driver | Works with HID wedge | Notes |
|---|---|---|---|
| Instrument data button | No | Yes (the only method) | Intent signal, strongest. Sylvac DataSend indicates it; HID types the value |
| Stable-reading auto-capture | **Yes** (live values) | **No** | One value per press means nothing to stabilise (`BLUETOOTH_PROTOCOLS.md` §4) |
| Voice "capture" | **Yes** (app must read the current value) | **No** | The app cannot trigger a HID caliper. For HID, voice can only confirm, reject, skip, undo |
| Remote app trigger | Driver specific | No | Sylvac `STO` freeze display; Digimatic request line on the ESP32 adapter |
| Screen tap | n/a | n/a | Last resort. Needs a free hand |

**Challenge to the brief:** brief §8 lists stable-reading detection and voice-triggered capture as hands-free options. WS-B found that cheap Bluetooth calipers are overwhelmingly HID keyboards. For that class, hands-free means *button capture plus voice or audible confirmation*, not automatic capture. Only Sylvac GATT and our own ESP32 profile can stream (D4).

### 10.2 Voice

- Commands (proposed, small vocabulary): `confirm`, `retake`, `undo`, `skip`, `next`, `repeat`, `what is next`, `capture` (streaming only), `zero check`.
- Instructions are read aloud on request and optionally on each new item (text from `GUIDED_METROLOGY.md` §3).
- **Unverified on this platform.** GrapheneOS ships without Google services, and the speech and text-to-speech engines available to the app are not documented in the repo. Recognition must be offline (principle: local-first, no mandatory cloud). Candidates and their licences have not been evaluated by wave 1. A probe is listed in section 15. Workshop noise (grinders, compressors) is likely to degrade recognition (PLAUSIBLE), so voice is never the only input.
- Privacy: no audio leaves the device, no audio is stored. The microphone permission is requested only when the user enables voice.

### 10.3 Audible cues (earcons)

| Event | Cue | Notes |
|---|---|---|
| Reading received | short tick | Immediate, before any plausibility result |
| Plausible and confirmed | rising two-tone | Confirmed |
| Implausible, needs attention | low double tone plus spoken `Check: 8.02, expected about 12` | Expected value spoken only on mismatch (section 7 of `GUIDED_METROLOGY.md`) |
| Item advanced | spoken item title | Optional |
| Registration lost | soft descending tone, once | Not repeated |
| Instrument lost | distinct tone plus speech | |

Sound is the primary feedback channel when the user is looking at the part, not the phone.

### 10.4 Haptics

Phone haptics are only felt if the phone is in the hand or on a surface that conducts to the hand. With the phone on a stand and both hands on caliper and part, **haptic feedback is unlikely to be felt** (PLAUSIBLE reasoning; test V6). It is useful when the phone is held, and as an audible buzz on the bench. A caliper-side haptic does not exist for commodity instruments. Therefore haptics are a secondary channel in this design, not a primary one. Wearable (watch) haptics are FUTURE.

### 10.5 Stand and tripod

- A fixed phone improves registration stability, avoids OIS-triggering vibration and frees both hands (`PRINTABLE_FIXTURES.md` §2.3: 250-400 mm above the work plane, 1/4-20 mount).
- UX consequences: screen wake lock during a session; the app asks "Is the phone on a stand?" once, which enables the longer BRIDGED tolerance and lowers the "hold still" prompts; the screen brightness is set so that the user can read from arm's length; font size follows a "bench distance" setting.
- A phone fixed overhead cannot be touched, so the whole loop must work with the instrument button, audio and (for streaming) auto-capture.

### 10.6 Future glasses

Android XR glasses are FUTURE (D1 design, `ANDROID_XR.md`). Nothing in this document depends on them. The planner-to-viewfinder contract (`GUIDED_METROLOGY.md` §2) is deliberately renderer-agnostic so that an XR renderer could consume it.

---

## 11. Foldable posture considerations

The target device is a Pixel 10 Pro Fold (`ANDROID_XR.md` §3). Facts from the repo: logical camera may switch physical cameras with fold state (`LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID`; do not cache characteristics) (VERIFIED); `FoldingFeature` gives state (FLAT, HALF_OPENED), orientation and bounds, **not the hinge angle** (VERIFIED); fold/unfold triggers a configuration change and may restart the ARCore session (PLAUSIBLE, D-9). No sustained-thermal data exist for the Pro Fold.

| Posture | Layout | Best use | Risks |
|---|---|---|---|
| Folded, cover screen | Wireframe D (coach, no overlay) | Checklist and hands-free coach, one hand | Cover size and cover camera spec unknown; the preview may use a different physical camera |
| Unfolded flat, hand-held | Wireframe A or C (viewfinder + sheet) | Registering the board, taking the plan photo, reviewing | Hand-held means vibration and OIS effects on markers. Not for sustained guidance |
| Half-open "tabletop" (horizontal hinge), on a table | Viewfinder in the upper pane, controls and plan in the lower pane (the pattern in the Google camera codelab) | Hands-free: phone stands itself | See challenge below |
| Unfolded on a tripod/stand | Wireframe C landscape | Primary guided session | Weight of the foldable on a printed stand; stand design unverified |

**Challenge to `ANDROID_XR.md` ("tabletop as phone-stand mode").** In half-open tabletop posture the rear camera is on the back of one half. Which half, and therefore where the camera points, is not documented in the repo. If the camera sits on the upper half, it looks roughly horizontally or slightly upward, **away from the bench**, which is the wrong geometry for a top-down, near-orthographic view of a board lying flat (PLAUSIBLE geometric reasoning, unverified). Possible resolutions to test: (a) a board and part stood up on a vertical or inclined fixture facing the phone; (b) a stand that holds the phone flat, camera down, overhead (section 10.5); (c) using tabletop only for the *screen* (coach) and a separate stand for the camera. Test D-9 plus a posture probe (section 15) must record where the camera actually points in each posture before any posture is promised in the UI.

Posture rules:
- Handle `configChanges` explicitly or re-register after resume; never recreate the session on fold (D-9).
- Re-read camera characteristics on every posture change.
- The UI layout switch never changes the planner state or the active item.
- The user can pin a layout manually, so a posture misdetection is not a trap.

---

## 12. Instrument tracking in the viewfinder (Levels 1-6)

D8 sets the MVP at Levels 1-2. What the viewfinder does at each level (`INSTRUMENT_TRACKING.md` §7):

| Level | Viewfinder behaviour | Status |
|---|---|---|
| 1 Guided capture | Highlights the item. The next reading binds to it | MVP |
| 2 Confirmed capture | User confirms feature and reading | MVP |
| 3 Visual instrument recognition | Optional hand/caliper hint | Optional; drop below 90% detection |
| 4 Fiducial tracking | Overlay of the caliper pose, no association | Behind Exp 13 |
| 5 Calibrated jaw tracking | Jaw faces drawn on the part; "jaws are on feature X" hint | Behind Exp 14 |
| 6 Intelligent capture | Auto-association, auto-capture | Behind Exp 15; confirmation still required |

Regardless of level, the **capture-eligibility rule** (stable reading, optionally static tag) improves manual capture quality and is used in the MVP without tracking (`INSTRUMENT_TRACKING.md` recommendation 8; `GUIDED_METROLOGY.md` §5).

---

## 13. Failure and degradation ladder

The viewfinder has two independent ladders: **spatial** (what the camera layer provides) and **instrument** (how readings arrive). The user can always continue one rung down. Degradation is announced, never silent.

### 13.1 Spatial ladder

```mermaid
flowchart TD
  L0["L0 Board + ARCore + recognition proposals (full guidance)"]
  L1["L1 Board + ARCore, no recognition: manual feature select, tap-to-fit"]
  L2["L2 Board marker-only, no ARCore (foss build): short gyro bridging, freeze/ghost"]
  L3["L3 Rectified plan photo: board used once, overlay on a still photo"]
  L4["L4 Template schematic checklist: no camera"]
  L5["L5 Free-capture tray: numbers only, assign later"]
  L0 -- "recognition unavailable or rejected" --> L1
  L1 -- "ARCore missing, fails, or flavour foss" --> L2
  L2 -- "board not found / too small / bad light / no camera permission" --> L3
  L3 -- "no photo possible or user declines camera" --> L4
  L4 -- "no template fits" --> L5
```

| Rung | Needs | Provides | Loses | UI message |
|---|---|---|---|---|
| L0 | Board, ARCore, recognition | Live overlay, ghost proposals, bridging | nothing | none |
| L1 | Board, ARCore | Live overlay, manual selection | automatic proposals | "Select features by tapping" |
| L2 | Board, camera | Live overlay while the board is visible | Bridging across dropouts | "Overlay hides when the board is out of view" |
| L3 | Board once, camera once | Dimensions drawn on a still, rectified photo (brief §22 photograph-based annotation) | Live view | "Photo guidance: tap to take a new photo" |
| L4 | Template | Ordered checklist over a schematic, same planner | Camera | "Checklist mode" |
| L5 | Nothing | Typed or captured numbers in a tray | Planning and guidance | "Free capture: assign readings later" |

**Preserved at every rung:** the planner, DOF and redundancy logic, provenance, the raw frame log, export. **Lost progressively:** liveness and visual association. Rung L3 is the evidence-backed workhorse for flat parts, since the near-orthographic photo is the most accurate vision route (`FEATURE_RECOGNITION.md` §1) and needs no live tracking. L4 meets the brief's requirement for immediate usefulness (brief §4, §22).

Automatic fall-downs:

- ARCore not installed or failing on GrapheneOS (installation fragility, WS-C): L1 to L2 at session start, with a one-line notice. No error dialog loops.
- Fold/unfold: L0/L1 to REACQUIRE (section 9), not down a rung.
- Thermal throttling (`PowerManager` thermal status): drop frame rate or marker resolution, and tell the user. A sustained 30-minute session below SEVERE is a Phase 8 criterion (`VALIDATION.md` §7.1), not a measured fact.
- Camera permission denied: L4.

### 13.2 Instrument ladder

| Rung | Method | Available hands-free options |
|---|---|---|
| I0 | Streaming GATT (Sylvac SDS) or ESP32 stream | Stable auto-capture, voice capture, button |
| I1 | Button-only GATT (DataSend indicate) | Button |
| I2 | HID wedge key sink | Button (always user-confirmed) |
| I3 | HID wedge via invisible text field fallback | Button |
| I4 | Typed entry | Voice confirm only |

The data model records `CaptureMethod` per measurement (`BLUETOOTH_PROTOCOLS.md` §8), so the confirmation policy follows the rung automatically.

---

## 14. Usability validation tests (proposed)

None has been run. Thresholds are proposals tied to existing criteria.

| ID | Question | Method | Pass (proposed) |
|---|---|---|---|
| V1 | Can novices complete the 2x2 plate with the checklist and with the viewfinder? | Task trial, 5 users (Exp 9 has the same: at least 4 of 5 complete without asking what is next) | at least 4 of 5; wrong-feature rate at most 2% across 100 measurements (`VALIDATION.md` Phase 2) |
| V2 | Is the overlay legible in bench light, on glossy metal, outdoors? | Photos at 3 lighting levels and 3 surfaces | all six statuses identifiable by 5 of 5 viewers |
| V3 | Are statuses and classes distinguishable in greyscale and under colour-vision simulation? | Screenshot test of the legend | no collisions |
| V4 | Is confirmation friction acceptable (timed auto-confirm vs tap)? | A/B, 30 captures each | median time per item, error rate of accepted wrong readings |
| V5 | Does hands-free work at the bench? (button + audio, voice noise) | 100 trials with grinder noise | phase 8 criterion: at least 95% hands-free capture success (`VALIDATION.md` §7.1) |
| V6 | Are haptics noticed on stand vs hand-held? | Trial | decides whether haptics stay in the design |
| V7 | Does the posture layout work (tabletop camera direction)? | Posture probe | camera aim documented per posture |
| V8 | Do users misread the 0.01 mm display as accuracy after seeing the messaging? | Comprehension test, 10 users | at least 9 of 10 can state the displayed number's uncertainty |
| V9 | Does the registration chip and ghost behaviour prevent trust in stale overlays? | Scripted board dropouts | no user acts on a stale overlay |
| V10 | Are mode-mismatch and mis-association recoveries discoverable? | Scripted errors | at least 90% recover without help |

---

## Wave-2 challenges

Where the evidence disagrees with the brief or with another document, and how this design resolves it.

1. **Brief §4 steps 2-3 (identify object, move around it) vs WS-C/WS-D.** Identification is a user template choice, and the most accurate vision geometry is near-orthographic and top-down. Orbiting is optional. Resolution: plan view is the default; orbit is a review layer. The two evidence bases (WS-C orbit overlay, WS-D top-down photo) optimise for different viewpoints; the UX must support both and does not claim one view does both.
2. **Board layout is described three ways.** `OBJECT_TRACKING.md` §3 recommends a picture-frame ring with a free centre. `CALIBRATION.md` §5 specifies an A4 ChArUco board (8 x 12 squares, 24 mm) that fills the centre. `FEATURE_RECOGNITION.md` §3 puts the part on the ChArUco board. A part on a full ChArUco board hides the board's centre, and the part's height raises the measured face above the board plane (t/Z about 2% for 6 mm at 300 mm, plus hole-edge parallax of about 1 mm for a 6 mm plate, 50 mm off-axis; WS-D). UX consequence: the working board is a frame layout, the full ChArUco board is the calibration target, and the overlay plane must be the face height. This is why the planner's first readings (thickness T with the stock dimensions) also fix the overlay plane: the UI asks for T early. Maximum part size on an A4 frame is not computed anywhere in the repo.
3. **Brief §8 lists stable-reading detection and voice-triggered capture as hands-free options.** Both need a streaming driver. HID wedge calipers, the dominant cheap class, give one value per press and cannot be remotely triggered (section 10.1). Hands-free for them is button plus voice/audible confirmation.
4. **`ANDROID_XR.md` recommends tabletop posture as a phone stand.** The camera direction in tabletop posture is undocumented and plausibly points away from the bench (section 11).
5. **Brief §8 specifies green/amber/dashed, mostly by colour.** WS-C already says colour cannot be the only channel. The design adds four non-colour channels and reserves green for confirmed instrument readings (G1).
6. **Brief §4 asks the viewfinder to show estimated dimensions.** The only plausible phone-only estimate for small features is a calibrated 2D view, about 0.05-0.15 mm as a hypothesis with no phone benchmark (`FEATURE_RECOGNITION.md` §3). Until the 2D-photo experiment passes, estimated values appear only with the ESTIMATED encoding, coarse digits and never count toward progress. If depth is the source, only extent and planes qualify (cm-level).
7. **Haptic feedback (brief §8).** Both hands are busy; haptics on a stand-mounted phone are unlikely to be felt. Demoted to secondary.
8. **Instrument association with the part (brief §4 steps 9-11) implies the viewfinder watches the jaws.** D8 puts that behind Exp 13; the MVP viewfinder shows *where to measure* and the user confirms *what was measured*.

## Recommendations

1. Build the viewfinder as a pure rendering of three inputs: planner state, registration state, instrument state. No geometry, DOF or value logic in the UI layer (D3, D9).
2. Adopt the two-axis visual language: status (colour-led, with line and glyph) and provenance (line pattern, terminator, text format, badge). Reserve green for confirmed instrument readings (G1).
3. Replace "percent complete" with the segmented determined / verified / accuracy-class display and the four-state status line (G2).
4. Make plan view (near face-on) the default guidance view; keep orbit as an optional review layer.
5. Make the checklist-over-schematic (rung L4) and the rectified-photo mode (L3) first-class from Phase 2, not an afterthought. They carry the product when ARCore or the board fails.
6. Treat registration state as UI: chip, opacity, ghosting. Never world-lock at a stale pose (G3).
7. Build hands-free around instrument-button capture plus audible/voice confirmation. Offer stable auto-capture and voice capture only on streaming drivers.
8. Separate resolution, value uncertainty, registration quality and model status in the interface (section 4).
9. Define the layout per posture and keep planner state independent of posture. Run the posture probe before promising tabletop mode.
10. Run tests V1-V10 alongside Experiments 9 and E4/E5.

## Open questions / unverified

- Actual overlay error on a Pixel with a printed board at 0.3-0.6 m (E4, E7-B). All legibility and annotation-size assumptions here are untested.
- Which half of the Pixel 10 Pro Fold carries the rear camera and where it points in each posture; cover display size and cover camera behaviour.
- Whether ARCore keeps tracking in half-open posture and across fold/unfold (D-9).
- Offline voice recognition and text-to-speech availability and quality on GrapheneOS; speech models and their licences were not evaluated.
- Whether TalkBack is usable while operating a caliper at all; accessibility needs of users with low vision or colour-vision deficiency were reasoned, not researched.
- Whether Okabe-Ito based colours stay distinguishable under bright light on this display (V2, V3).
- Whether parentheses and boxed values conflict with the drawing conventions users know (a boxed dimension means "basic" in GD&T; the standard was not read). The assumed-value encoding may need renaming after tests.
- How typed values from a non-connected instrument (a micrometer) should be classed: MEASURED with a flag, or a separate class. The data model has `MANUAL_ENTRY` as a provenance value (`BLUETOOTH_PROTOCOLS.md` §8) while the planner lists four classes.
- Thermal behaviour of camera + ARCore + detection + BLE over a 30-minute session on the Pro Fold (no review found).
- Whether plan view needs the phone on a stand to be face-on enough for near-orthographic geometry, or whether hand-held use is enough. No benchmark exists.
- The expected-value display policy (hide until mismatch) is a design hypothesis. Its effect on anchoring and error rates is untested.
