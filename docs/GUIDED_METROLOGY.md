# Guided metrology: how guidance is computed and communicated (Wave 2: UX synthesis)

Date: 2026-12-06. This document specifies the contract between the measurement planner and the viewfinder, the wording of caliper instructions, ergonomic ordering, the capture and association rules for incoming readings, completeness metrics, and the uncertainty messaging that stops a 0.01 mm display from implying 0.01 mm accuracy. Companions: `VIEWFINDER_UX.md` (screens, visual language), `UX_WORKFLOWS.md` (flows), `MEASUREMENT_PLANNER.md` (planner), `BLUETOOTH_PROTOCOLS.md` (drivers), `VALIDATION.md` (error budget).

**Method and limits.** Synthesis of wave-1 documents. No new web research, no implementation, no user test, nothing run on a Pixel. Source documents are cited by file and section. Labels follow `workstreams/_RULES.md`. Every number below that is not cited is a proposal (HYPOTHESIS) with a test attached. All instrument sigma values in the planner are placeholders (`MEASUREMENT_PLANNER.md` §9). Machinist technique statements (rocking the caliper, taking the smallest or largest value) are general practice, not verified by any source in this repo, and are labelled PLAUSIBLE. Decisions D1-D9 are the nine items of `SYNTHESIS.md` §6 (D1 board-first/ARCore-optional, D2 caliper-authoritative with provenance classes, D3 template planner with determined-vs-verified, D4 three driver families, D5 flavours, D6 CAD export by code generation, D7 optional companion, D8 tracking ladder with Levels 1-2 in the MVP, D9 Kotlin with a KMP common module).

---

## 1. Principles

1. **The caliper supplies the number; guidance supplies the place** (D2). Nothing on screen that comes from vision or the overlay may be stored as a measurement.
2. **The planner decides, the viewfinder displays** (D3, D9). The UI holds no geometry, rank or ranking logic.
3. **Intent beats inference.** A button press on the instrument is an intent signal. Inferred capture (stable-reading) is weaker and gets more checks.
4. **Every capture is provisional until confirmed.** Confirmation can be implicit and timed, but is always reversible (append-only revisions).
5. **A reading is bound to an item by a documented rule**, with a visible chooser whenever the rule is ambiguous. Silent mis-association is the failure to avoid, because a wrong association looks like a bad reading to the estimator (`MEASUREMENT_PLANNER.md` §6.4).
6. **Never say more than the evidence supports.** Resolution, accuracy, repeatability and uncertainty are different words with different places on screen (`VALIDATION.md` §1).

---

## 2. Planner-to-viewfinder contract

### 2.1 Roles

```mermaid
flowchart LR
  subgraph Core["KMP common module (D9)"]
    PL[Planner / estimator]
    AS[Association and capture-rule engine]
  end
  subgraph Drivers
    DR[Driver: Transport + ProtocolDecoder + raw log]
  end
  subgraph Spatial["Spatial layer (optional, D1)"]
    OF[ObjectFrameTracker: registration state + camera model]
  end
  subgraph UI["Android UI (Compose)"]
    VF[Viewfinder / list / schematic / audio]
  end
  DR -- "Reading" --> AS
  AS -- "bound reading" --> PL
  PL -- "GuidanceState (revisioned)" --> VF
  OF -- "RegistrationState, T_C_O, camera model" --> VF
  VF -- "UserEvent" --> AS
  AS -- "plan edits" --> PL
  OF -. "registrationQuality at capture" .-> AS
```

The renderer joins three streams (guidance state, registration state, instrument state) but never derives planner values from the camera. The registration quality is attached to each association event as provenance metadata only.

### 2.2 `GuidanceState` (proposed shape; reconcile with `DATA_MODEL.md` when it exists)

```kotlin
data class GuidanceState(
  val revision: Long,                       // monotonic; UI drops anything older
  val status: ModelStatus,                  // UNDER, DETERMINED_UNVERIFIED, VERIFIED, INCONSISTENT
  val completeness: Completeness,           // section 9
  val active: GuidanceItem?,                // at most one
  val queue: List<GuidanceItem>,            // ordered, with stage and mode-group labels
  val unassigned: List<UnassignedReading>,  // tray, with ranked suggestions
  val conflicts: List<ConflictHint>,        // suspects + proposed actions
  val proposals: List<FeatureProposal>,     // ghost features from recognition (confirm/reject/correct)
  val assumptions: List<AssumptionView>,    // on/off, tested?, test item
  val datumPrompt: DatumPrompt?             // non-null until datum confirmed
)

data class GuidanceItem(
  val id: PlanItemId,                       // stable across replans
  val role: Role,                           // REQUIRED, REFINEMENT, CHECK, ASSUMPTION_TEST
  val status: ItemStatus,                   // PENDING, ACTIVE, CAPTURED, CONFIRMED, CONFLICT, WAIVED, SUPERSEDED
  val featureRef: FeatureId,
  val technique: TechniqueRef,              // type, jaw mode, contact surfaces
  val jawMode: JawMode,                     // OUTSIDE, INSIDE, DEPTH, STEP
  val contact: ContactGeometry,             // object-frame points, normals, measurement direction, face height z
  val instruction: InstructionSpec,         // structured slots, not a prose string (section 3)
  val captureRule: CaptureRule,             // STABLE, PEAK_HOLD, MIN_HOLD, BUTTON_ONLY, TYPED
  val dependsOn: List<PlanItemId>,          // HARD / SOFT, drives "pending d"
  val value: ValueView?,                    // value, class, U, basis, digits (section 8)
  val predicted: PredictedRange?,           // h(theta_hat) +/- k sigma; hidden in UI until mismatch (section 7.3)
  val alternatives: List<AlternativeStrategy>,
  val mapsToOutputs: List<OutputRef>        // which output dimensions this reading improves (for "why")
)
```

Design points:

- `InstructionSpec` carries slots (verb, jaw mode, contact A, contact B, orientation, cautions), so the same item renders as an overlay label, a spoken sentence, a cover-screen card or a TalkBack description without parsing prose, and can be localised.
- `ValueView` carries the value, provenance class (MEASURED / INFERRED / ESTIMATED / ASSUMED), U and its basis, so the renderer never decides digits (section 8).
- `predicted` is present in the state, and hidden by the UI by policy (section 7.3). The policy is a UI setting, not a data omission, so tests and expert mode can use it.
- No ARCore types, no world poses (D1).

### 2.3 User events (UI to core)

```kotlin
sealed interface UserEvent {
  data class SelectItem(val id: PlanItemId) : UserEvent
  data class DeclareJawMode(val mode: JawMode, val instrument: InstrumentId) : UserEvent
  data class Confirm(val captureId: CaptureId) : UserEvent
  data class Retake(val captureId: CaptureId) : UserEvent
  data class Reassign(val captureId: CaptureId, val toItem: PlanItemId) : UserEvent
  data class EditValue(val captureId: CaptureId, val typed: Quantity) : UserEvent
  data class Waive(val id: PlanItemId, val reason: String) : UserEvent
  data class Skip(val id: PlanItemId) : UserEvent
  data class ToggleAssumption(val id: AssumptionId, val on: Boolean) : UserEvent
  data class ConfirmDatum(val spec: DatumSpec) : UserEvent
  data class Proposal(val id: ProposalId, val action: ConfirmRejectCorrect) : UserEvent
  data class MarkPartMoved(val newFrame: FrameSpec?) : UserEvent
  data object Undo : UserEvent
}
```

Every event carries an `eventId` (idempotent), the `revision` of the state the user saw, and the current registration quality. If the revision is stale (the planner replanned while the user tapped), the core re-validates the event against the new state rather than discarding it, and asks if the target changed.

### 2.4 Sequence: one replan

```mermaid
sequenceDiagram
  participant Dr as Driver
  participant AS as Association engine
  participant PL as Planner
  participant VF as Viewfinder
  Dr-->>AS: Reading(value, method, t_recv, rawRef)
  AS->>AS: bind to item (section 6), plausibility (section 7)
  AS->>PL: Capture(itemId, reading, verdict)
  PL-->>VF: GuidanceState r+1 (item CAPTURED)
  VF->>AS: Confirm(captureId, rev r+1)
  AS->>PL: Confirm
  PL->>PL: WLS fit, rank, residual test, redundancy, ranking with hysteresis
  PL-->>VF: GuidanceState r+2 (status, completeness, next item)
```

### 2.5 Invariants and budgets

| Invariant | Reason |
|---|---|
| The UI never computes DOF, rank, status or ranking | D3: rank and "determined" come from readings plus assumptions only, never from visual priors |
| `revision` is monotonic and applied atomically | Prevents half-updated screens (a green value with an old status) |
| ESTIMATED values never change item status or completeness | The visual prior never counts toward "determined" (`MEASUREMENT_PLANNER.md` §4) |
| The same state drives viewfinder, list, schematic, audio and cover screen | Degradation (`VIEWFINDER_UX.md` §13) must not change meaning |
| Planner replan target: under 50 ms for n up to 30 | Exp 9 hypothesis, unmeasured |
| Reading-to-annotation update: p95 under 100 ms | Phase 8 placeholder (`VALIDATION.md` §7.1) |

---

## 3. Instruction text patterns

### 3.1 Four fields per instruction

| Field | Length | Use |
|---|---|---|
| Title | up to 6 words | Banner header, cover screen, spoken first |
| Action | up to 25 words | Banner body, spoken on request |
| Technique cue | one sentence, collapsible | Shown once per session per technique, or on "Why?" |
| Caution | conditional, one sentence | Shown only when the item has a known risk (small hole, soft material, mode switch, uncalibrated mode) |

### 3.2 Naming contacts

Left/right and up/down vary with the camera view and the user's hand. Contacts are named by **object-frame labels shown on the overlay**: datum faces and edges (A, B, C), hole numbers, step numbers, ends of the part. Example: "datum edge B", "near wall of hole 1 (toward B)". The overlay draws the same label next to the feature (`VIEWFINDER_UX.md` §3). Directional words ("left", "top") are used only in plan view with a registered board, where the screen and the part orientation agree.

### 3.3 Patterns per jaw mode

Slots in braces. These are the proposed English patterns, not final copy; a UX writing pass is a follow-up. Technique cues are PLAUSIBLE general practice and are tested in the Gauge R&R and the guided-trial (section 11).

**Outside jaws (lower jaws)**

| Item type | Title | Action | Technique cue |
|---|---|---|---|
| Overall length, width, thickness | `Outside jaws: {feature}` | `Close the outside jaws across {face A} and {face B}. Keep the jaws square to both faces.` | `Close the jaws gently with the thumb wheel until they just touch. A tilted caliper reads long.` |
| Ligament between an edge and a hole | `Outside jaws: edge {B} to hole {n}` | `Put the fixed jaw on edge {B} and the other jaw tip inside hole {n} on the wall nearest {B}. The jaws clamp the material between them.` | `The jaw tip must fit inside the hole. If it does not, use the other method.` |
| Ligament between two holes | `Outside jaws: hole {n} to hole {m}` | `Put one jaw tip in each hole, on the walls facing each other. The jaws clamp the web of material between them.` | same |
| Outside diameter of a round part | `Outside jaws: diameter {feature}` | `Close the jaws across the round part at {position}. Rock the caliper slightly across the part.` | `Take the smallest stable value while rocking.` (capture rule MIN_HOLD, section 5.2) |

The contact logic (outside jaws touch surfaces whose outward normals point away from each other) is the planner's compatibility filter (`MEASUREMENT_PLANNER.md` §6.5) and is the reason a hole's near wall is reachable by outside jaws and its far wall is not.

**Inside jaws (upper knife-edge jaws)**

| Item type | Title | Action | Technique cue | Caution |
|---|---|---|---|---|
| Hole diameter | `Inside jaws: hole {n} diameter` | `Put the upper (inside) jaws into hole {n} and open them until both edges touch opposite walls.` | `Rock gently and take the largest stable value.` (capture rule PEAK_HOLD) | `Small hole: inside-jaw readings are less certain.` shown when d is under a threshold. The NPL table (`MEASUREMENT_FUSION.md` §2, VERIFIED table) gives an offset error matching B squared over 2d, with B the offset between the inside-jaw contact faces: for B = 0.5 mm, 0.016 mm at 8 mm and 0.042 mm at 3 mm. It can be corrected for, at the cost of its own uncertainty. The threshold and B depend on the caliper model and are to be set by the instrument profile |
| Slot width, internal width | `Inside jaws: slot width` | `Put the inside jaws in the slot at {position}, square to the walls, open until they touch.` | `Keep the jaws parallel to the slot walls.` | |
| Span across two holes, far walls | `Inside jaws: span hole {n} to hole {m}` | `Put one inside jaw edge on the far wall of hole {n} and the other on the far wall of hole {m}.` | | `This reading is the pitch plus one diameter.` (shown on "Why?") |

Many calipers include a built-in offset so that the display equals the inside dimension; the exact behaviour per model has to be confirmed with a setting ring or inside gauge (`INSTRUMENT_TRACKING.md` §6, PLAUSIBLE). The first inside-jaw use in a project therefore triggers a one-time check: "Close the inside jaws: your display should show the profile's inside offset." Profile data, not the app, owns this offset.

**Depth rod**

| Item type | Title | Action | Technique cue | Caution |
|---|---|---|---|---|
| Blind hole depth, pocket depth, step height from a rim | `Depth rod: {feature}` | `Rest the end of the beam flat on {reference surface}. Slide the depth rod down until it touches the bottom of {feature}.` | `Hold the beam square to the reference surface. The rod must be square to the bottom.` | `Which end is the reference differs between models: check the first depth reading against a known height.` |
| Through vs blind check | `Depth rod: is hole {n} through?` | `Lower the rod into hole {n}. A reading equal to the part thickness means through.` | | `Not a dimension; recorded as a check.` |

**Step mode**

Step geometry differs between caliper models and is not modelled generically (`INSTRUMENT_TRACKING.md` §6). Pattern:

`Title: Step mode: {feature}` / `Action: Use your caliper's step faces as shown in the diagram for {model}. Seat them on {upper surface} and {lower surface}.` / `Caution: Step offsets for this caliper are {unverified | verified on date}.` If the instrument profile has no verified step offsets, the planner prefers an equivalent depth-rod technique or a different strategy, and says so.

**Zero check (all modes)**

`Title: Zero check` / `Action: Close the jaws and clean them. The display should read 0.00. Press the data button.` Offered at connect, after each mode switch, and in the quick recalibration (`UX_WORKFLOWS.md` §9). A zero offset of 0.01-0.03 mm is a plausible systematic (`VALIDATION.md` §2.2), so the app records the zero reading as a measurement of type `ZERO_CHECK` and shows the offset; it does not silently subtract it.

**Mode-switch interstitial**

`Title: Switch to inside jaws` / `Action: Change to the upper jaws. Tap Done when ready.` The caliper cannot report its jaw mode, so only the user can declare it (WS-B). The declared mode is displayed in the live-reading widget as "you set" (`VIEWFINDER_UX.md` §5.2).

### 3.4 Spoken form

The spoken form is Title, then Action. The technique cue is spoken only on first use of a technique in a session or on "why". Numbers are spoken only for confirmed readings ("Eight point zero two, confirmed"). The expected value is never spoken unless a mismatch is flagged (section 7.3).

### 3.5 Alternatives and "why"

The "Why?" sheet shows what the reading buys: the parameters it determines, the output dimensions it improves, and alternatives (for example, "pitch from ligament plus diameter: ±0.064; pitch from ligament plus span: ±0.032", placeholders from `MEASUREMENT_PLANNER.md` §6.5 and §9). The sheet states which numbers are placeholders until the instrument is characterised.

---

## 4. Ergonomic ordering

### 4.1 Layers

The planner orders items in stages (`MEASUREMENT_PLANNER.md` §6.3): (1) rank-increasing single-parameter readings (stock dimensions, which also establish the datum), (2) coupled readings whose other parameters are now determined, (3) redundant checks and assumption tests, (4) optional refinement. The ranking score divides information gain by effort (time, switching, handling, risk), and adds hysteresis so the highlighted item does not jump after each reading. The viewfinder adds three presentation rules.

### 4.2 Presentation rules

1. **Group by jaw mode and part orientation.** Costs for changing jaw mode (`cost_switch`) and re-orienting the part (`cost_handling`) are encoded in the planner. The interface shows a *mode strip*: `Outside x9  >  Inside x4` so the user sees the plan for tool changes.
2. **Show "next, then".** The banner displays the current item and the next one, so the user can pre-position and, for hands-free use, so the spoken prompt can say "Then hole one's diameter, inside jaws."
3. **User override is one tap.** Tapping any pending item makes it ACTIVE (`SelectItem`). The planner does not fight the override; hysteresis only prevents the *planner* from switching on its own.
4. **Turning the part over** (orientation change) is a visible step with a re-registration prompt (`OBJECT_TRACKING.md` M2). The planner minimises turns.
5. **Dependencies are visible, not blocking.** A reading whose interpretation needs another (`ex` needs `d`) may be taken first and shows "pending d" (`MEASUREMENT_PLANNER.md` §11).

### 4.3 Worked example: 4-hole plate, two orderings

Eight required readings plus checks (numbers from the planner's worked example A; counts below are arithmetic on that example). Techniques: outside (O) and inside (I).

| Order | Sequence | Mode switches |
|---|---|---|
| **Interpretable-first** (planner default per §9 of the planner doc) | O: L, W, T → I: d → O: pitch lig x, pitch lig y, edge lig x, edge lig y, opposite-edge lig x, y, grid-test lig → I: d of hole 2, span x, span y | 3 |
| **Mode-minimal** | O: L, W, T, pitch lig x, pitch lig y, edge lig x, edge lig y, opposite-edge x, y, grid-test lig → I: d, d of hole 2, span x, span y | 1 |

With mode-minimal ordering the inferred pitches and offsets are shown as "pending d" until the diameter is read, because they depend on `d` (`MEASUREMENT_PLANNER.md` §9). The set of readings, and therefore the final accuracy, is identical in either order; only early feedback, error detection and effort differ (planner design claim, §6.3). The planner doc leaves open which order users prefer.

**Proposal (to test in Exp 9's user trial and V1):** default to mode-minimal. Reason: readings are never lost and interpretation can lag, while a jaw-mode switch costs hands-on time and a re-check of zero. Offer "interpret as I go" as a setting. PLAUSIBLE; not tested.

### 4.4 Ordering constraints from reach and visibility

Contact surfaces must be visible and not occluded. Initially this is a manual flag in the template; later it can use recognised geometry (`MEASUREMENT_PLANNER.md` §8). The viewfinder's "can't reach" action lets the user mark an item infeasible and ask for an alternative strategy (for example gauge pin instead of inside jaws), which the planner then replans.

---

## 5. Capture rules

### 5.1 The stable-reading capture rule (streaming drivers only)

Applies to drivers that deliver live values: Sylvac SDS notifications, and an ESP32 adapter if its profile streams (D4). It cannot apply to HID wedge calipers, which send one value per button press (`BLUETOOTH_PROTOCOLS.md` §4, §6).

A reading `v(t)` is **stable** at time `t` when all of the following hold:

| # | Condition | Default (HYPOTHESIS unless cited) |
|---|---|---|
| S1 | Over the last window `W`, every sample is within `±k` counts of the window median. A count is the instrument resolution step (reported in-band by Sylvac Parameters, else from the profile) | `W` = 300 ms and `k` = 1 count (the figures in `INSTRUMENT_TRACKING.md` §6 capture-eligibility rule). `k` adjustable 1-3 in settings |
| S2 | At least `n_min` samples in `W` | `n_min` = 3. The notification rate is not stated by any source read (`BLUETOOTH_PROTOCOLS.md` §3.1, "measure it"), so `W` and `n_min` need the measured rate |
| S3 | No invalid samples in `W` (`0x7FFFFFFF`, `INT_MIN`) | VERIFIED rule in the Sylvac sample (`BLUETOOTH_PROTOCOLS.md` §3.1) |
| S4 | The value is outside the "jaws closed" band unless the active item is a zero check | Band = about ±0.05 mm of zero |
| S5 | The driver is **armed**: not within `R` of the last auto-captured value since the last capture or item change | `R` = 1.0 mm, so a resting caliper does not capture twice. Re-arms when the value leaves ±R or the active item changes |
| S6 | Measuring-mode flag is `normal`. If the instrument is in min/max/delta mode (Sylvac Parameters bits 1-0), the capture is allowed but typed as such (`BLUETOOTH_PROTOCOLS.md` §8), and app-side hold rules are disabled | |
| S7 (optional, Level 4+) | The caliper tag is visible with the ambiguity ratio acceptable, and tag speed under 5 mm/s | `INSTRUMENT_TRACKING.md` §6 (HYPOTHESIS thresholds); only with tracking (D8) |
| S8 | The reading is not **implausible** (section 7.2) | Implausible values are discarded from capture (kept in the raw log) with an on-screen note, not stored as a Measurement |

When S1-S8 hold, the engine emits a CAPTURED event with `CaptureMethod = STREAM_STABLE_AUTO`.

The rule parameters (`W`, `k`, `n_min`, `R`, rule version) are **stored with the measurement** as part of provenance, so that later analysis can tell which rule captured a value.

Two uncertainties the rule cannot remove: hand tremor and finger pressure at 0.01 mm resolution can prevent S1 from ever holding for `k` = 1, and a slowly drifting value (thermal, creeping grip) can satisfy S1 over a 300 ms window while still moving. Both are empirical: the thresholds are tuned in the caliper characterisation (`VALIDATION.md` P1) and the stable-capture user trial (V5).

### 5.2 Capture rules by technique

| Rule | When the item uses it | Behaviour | Evidence |
|---|---|---|---|
| `BUTTON_ONLY` | HID wedge, button-only GATT, or user preference | Value is the one sent at the press. No stability annotation if the stream is absent | The only method for HID (`BLUETOOTH_PROTOCOLS.md` §4) |
| `STABLE` | Lengths, widths, thickness, depth | Section 5.1 | |
| `MIN_HOLD` | Outside diameters of round parts | During a hold window (default 1.5 s after the first non-zero stable sample), track the minimum. The user presses the data button, or the minimum stays unchanged for 600 ms after having been updated, and that minimum is captured | PLAUSIBLE: rocking an outside caliper across a round part and taking the smallest value approximates the true diameter. Not verified in this repo |
| `PEAK_HOLD` | Inside diameters of holes | Same, tracking the maximum | PLAUSIBLE: the largest value while rocking approximates the diameter, since the chord is shorter than the diameter off-centre. Not verified |
| `TYPED` | No instrument connected, or a non-connected instrument | Value typed, Enter to commit | |

Notes:

- The cosine error of a tilted caliper is always positive for parallel faces (a tilted caliper reads long, `VALIDATION.md` §2.2). A plain `STABLE` capture can accept a tilted, stable, wrong reading. `MIN_HOLD` for lengths is therefore an option to test, not a default. The technique cue "keep the jaws square" is the MVP mitigation.
- Instrument-side min/max modes (Sylvac Parameters) and app-side hold must not be combined: if the instrument is in a hold mode, app-side hold is off and the measurement type carries the flag.
- The capture rule is part of the plan item (`PlannedMeasurement.capture`: `BUTTON`, `AUTO_STABLE`, `VOICE`, `MANUAL` in `MEASUREMENT_PLANNER.md` §5). `MIN_HOLD`, `PEAK_HOLD` and `TYPED` are proposed extensions.

### 5.3 Confirmation policy

The planner doc says a reading goes CAPTURED to CONFIRMED when "user confirms or auto-stable accepted". The Bluetooth doc says HID readings are always user-confirmed. The tracking doc says button or voice confirmation stays required until false-capture rate is measured. This table reconciles them.

| Capture method | Plausible | Suspicious | Implausible |
|---|---|---|---|
| `BUTTON_ON_INSTRUMENT` (streaming or indicate GATT) | **Timed confirm**: auto-CONFIRMED after 1.5 s unless Retake or voice "no" | Wait for tap or voice | Hold. Show chooser (section 7) |
| `HID_WEDGE` | **Tap or voice confirm** (always, since no unit and no frame integrity) | Wait | Hold. Chooser |
| `STREAM_STABLE_AUTO` | **Tap or voice confirm** in the MVP. May become timed confirm after a measured false-capture rate at most 1% (Exp 15 criterion) | Wait | Discarded from capture (rule S8), noted |
| `STREAM_USER_TAP` | Confirmed at the tap | Confirmed at tap with a note | Wait |
| `APP_TRIGGER` (voice "capture", streaming only) | Voice "confirm" or timed | Wait | Hold |
| `TYPED` | Confirmed with Enter | Warn then Enter | Hold |
| Level 6 auto-capture (D8, future) | Still requires button or voice confirmation until Exp 15 shows at least 95% correct association and false auto-capture at most 1% | | |

Timed confirmation is a *negative confirmation*: silence confirms. The 1.5 s default is a HYPOTHESIS; it trades hands-free speed against the risk that a wrong reading is accepted unnoticed (V4 measures this). A global setting offers STRICT (always explicit) and TIMED. Safety defaults: first reading of every item type in a project and every reading following a mode switch use explicit confirmation.

### 5.4 Latency and timestamps

BLE notifications arrive tens of milliseconds after the physical event (WS-B). The driver stores the monotonic receive time and the data model carries `poseTimeOffsetMs` for the pose interpolation (`BLUETOOTH_PROTOCOLS.md` §8). HID bursts are assembled until Enter or 400 ms of silence (the `Blind-Calipers` pattern, `BLUETOOTH_PROTOCOLS.md` §4); the reading's timestamp is the arrival time of its **first** character, because that approximates the button press. The association timing rules (section 6) use this timestamp.

---

## 6. Association rule: binding a reading to the active PlannedMeasurement

### 6.1 Inputs

- Reading `r`: value (SI), instrument id, capture method, receive time `t_r`, raw reference.
- The ACTIVE item `a` (or none), and the time `t_a` it became ACTIVE.
- An unconfirmed CAPTURED item `c`, if any, with its capture time.
- The declared jaw mode `D` for the instrument (the user's last `DeclareJawMode`).
- The planner's prediction for each pending item (`h(theta_hat)`, with sigma) for plausibility ranking.

### 6.2 Rule

```mermaid
flowchart TD
  R[Reading r arrives at t_r] --> DU{Duplicate? same value, same method within 1.0 s of last capture}
  DU -- yes --> DROP[Ignore, log raw frame, show tick]
  DU -- no --> ACT{ACTIVE item a exists?}
  ACT -- no --> TRAY[Unassigned tray with ranked suggestions]
  ACT -- yes --> UNC{Unconfirmed capture c exists?}
  UNC -- yes --> SAME{c belongs to a?}
  SAME -- yes --> RET[Treat r as retake of a; supersede c, keep both in log]
  SAME -- no --> ASK1[Chooser: retake of c, or for a, or elsewhere]
  UNC -- no --> RECENT{a became ACTIVE within 500 ms before t_r?}
  RECENT -- yes --> ASK2[Contested: chooser between previous and a]
  RECENT -- no --> MODE{Declared jaw mode D equals a.jawMode and instrument matches?}
  MODE -- no --> ASK3[Mode mismatch prompt before binding]
  MODE -- yes --> BIND[Bind r to a as CAPTURED]
  BIND --> PL[Plausibility check, section 7]
```

### 6.3 Rules in words

1. **One ACTIVE item, one binding.** A reading binds to the item that was ACTIVE at `t_r`, never to an item that became ACTIVE later.
2. **Contested window.** If the ACTIVE item changed (by user tap, by auto-advance, or by a replan) within 500 ms before `t_r`, the reading is "contested" and the chooser appears. The 500 ms is a HYPOTHESIS, chosen to be well above the tens-of-milliseconds BLE latency and well below human decision time. It is measured in the association trial (E5, Exp 15).
3. **Settle delay.** After an item is CONFIRMED, the next item becomes ACTIVE only after a settle delay of 800 ms (HYPOTHESIS), with an earcon and spoken title. A late duplicate press then falls inside the duplicate window and is ignored instead of being bound to the next item.
4. **Duplicate window.** The same value from the same method within 1.0 s of the last capture is ignored and logged (HID key bounce, double press). A different value within the window is not a duplicate: it is a retake or a new reading and follows rule 5.
5. **Second reading while unconfirmed.** If `c` exists for the same item, the new reading is a retake (supersedes `c`, both kept). If the ACTIVE item has changed meanwhile, the chooser appears.
6. **No ACTIVE item** (free capture): the reading goes to an unassigned tray with the item list ranked by `|z|`, where `z = (r - h(theta_hat)) / sqrt(sigma_pred^2 + sigma_read^2)`, filtered by jaw-mode compatibility (`MEASUREMENT_PLANNER.md` §11). Automatic assignment is allowed only when exactly one candidate has `|z| < 3` and the runner-up has `|z| > 6`; thresholds borrowed from the spatial association rule in `INSTRUMENT_TRACKING.md` §6 (HYPOTHESIS) and applied to values rather than positions. Even then the MVP asks for a confirmation.
7. **Instrument match.** If the ACTIVE item needs an instrument class that did not send the reading (a depth gauge rather than a caliper), the chooser appears.
8. **Mode mismatch.** If `D` differs from the item's jaw mode, the user is asked before binding: "You are in outside mode; this item needs inside jaws. Bind anyway?" The app knows `D` only from the user's last declaration. It cannot detect a wrong mode itself (WS-B), so the mismatch prompt depends on the interstitial discipline. The planner's plausibility check provides a second line of defence (section 7).
9. **Repeats are explicit.** By default a new reading for an item is a retake, not an average. When the planner asks for several readings of one target (for example, diameters at two azimuths), these are separate items with their own positions (`MEASUREMENT_PLANNER.md` §10).
10. **Spatial association** (Level 5-6, behind Exp 13-15): the Mahalanobis distance from the jaw-face contact patch to each candidate feature is computed with propagated pose, calibration and feature covariances. Automatic association needs the best candidate at distance under 3 and the second best over 6 (HYPOTHESIS, `INSTRUMENT_TRACKING.md` §6). The candidate ranking and covariances are stored with the measurement. This does not exist in the MVP (D8).

---

## 7. Plausibility, mis-association detection and recovery

### 7.1 Why this matters

A wrong association is indistinguishable from a bad reading to the estimator, and symmetric features (which hole is hole 1) cannot be told apart by value (`MEASUREMENT_PLANNER.md` §11). Redundancy catches some errors; datum confirmation prevents the symmetric swap; plausibility catches gross errors early.

### 7.2 Plausibility verdict at capture

For a bound reading, compute `z = (r - h(theta_hat)) / sqrt(sigma_pred^2 + sigma_read^2)` using the posterior predictive of the planner, **including the visual prior** (the estimator conditions on it, `MEASUREMENT_PLANNER.md` §6.2).

| Verdict | Condition (HYPOTHESIS) | Effect |
|---|---|---|
| Plausible | `|z| < 3`, within instrument range, above minimum feature size | Normal flow |
| Suspicious | `3 <= |z| <= 6` | Wait for tap. Show a note |
| Implausible | `|z| > 6`, negative, beyond range, or in the jaws-closed band for a non-zero item | Hold. Show chooser and suggestions |

Implementation note (2026-12-11): the template defaults (a 60 x 40 x 20 mm block, say) are not the user's visual prior, because the app does not yet ask for one. Until every parameter an item touches has been determined by confirmed readings, the verdict is UNKNOWN (a tap is needed, typed and tapped entries included; a correction typed on the confirmation sheet still confirms), no "expected" value is shown, the streaming stable-reading gate lets it through, and only the range and jaws-closed checks apply. Found on the first real caliper session, where honest readings of a part of another size would have been called implausible against the template's guess. A user-entered visual prior (viewfinder or the new-project form) would restore the early gross-error check; that is open.

Limits: early in a project the prior is weak (sigma0 of the order 2 mm for plate dimensions in the planner example), so the check catches only gross errors, such as 40 mm for a 5 mm hole. It cannot detect a 0.3 mm swap between two similar holes. The residual test in the estimator does that later, once redundancy exists.

### 7.3 Expected-value display policy

**Do not show the expected value by default.** Showing "expect about 8.0" before the reading invites the user to read to the expectation (anchoring), and defeats the purpose of an independent measurement (PLAUSIBLE; unmeasured effect). The expected value appears (1) when a reading is suspicious or implausible, as "expected about X", and (2) in an expert setting. The plan state still carries `predicted` so the policy is a UI choice (`VIEWFINDER_UX.md` §10.3).

### 7.4 Detection patterns after the fact

| Pattern | Detector | Proposed action |
|---|---|---|
| Value fits a different pending item far better than the active one | Ranked `|z|` list at capture | Chooser: "Looks like hole 2's diameter" |
| Two consecutive readings fit each other's items better than their own | Pairwise swap test on the last two captures | "Swap these two readings?" |
| Confirmed reading disagrees with checks | Estimator residual and redundancy number (`MEASUREMENT_PLANNER.md` §6.2) | INCONSISTENT flow (`UX_WORKFLOWS.md` §6) |
| Datum swap on symmetric features | Not detectable by value | Prevented by datum confirmation as first step (`UX_WORKFLOWS.md` §3) |
| Reading in the wrong jaw mode | Offset against prediction of a typical size, only if the prior is tight | Mode mismatch prompt, technique cue |
| Part moved | Instrument consistency check (reading vs model), jig contact, user gesture | "Did the part move?" (`OBJECT_TRACKING.md` §5) |

### 7.5 Recovery

```mermaid
sequenceDiagram
  actor U as User
  participant V as Viewfinder
  participant AS as Association engine
  participant PL as Planner
  U->>V: "Reassign" (tap on banner, list, or voice: "that was hole two")
  V->>AS: Reassign(captureId, toItem)
  AS->>AS: new Measurement revision, supersedes old, same raw ref
  AS->>PL: replace association
  PL->>PL: refit, recompute status; dependent CONFIRMED items rechecked
  PL-->>V: new state; possible CONFLICT or newly determined parameters
  V->>U: summary of what changed ("2 values updated, 1 check now passes")
```

Rules:

- **Recovery never edits history.** The original capture remains, linked by `supersedes`, with the raw frames. Edits are revisions (`BLUETOOTH_PROTOCOLS.md` §8).
- **Undo** is a single action and a voice command, and steps back through revisions.
- **A reassigned reading is re-checked** against plausibility for its new item. If it is implausible there too, it stays in the tray.
- **Cascades are shown.** After a reassign, the UI lists the items whose status changed (for example, "pitch X is now inferred", "check 3 now fails").
- **Mis-association statistics are logged locally** (reassign count, retake count, duplicate-ignored count) to drive the usability metrics: wrong-feature rate at most 2% in 100 measurements (`VALIDATION.md` §7.1, Phase 2), 100% correct association over 50 scripted trials with one-tap correction (E5).

---

## 8. Tolerance and uncertainty messaging

The central rule: **a 0.01 mm display never implies 0.01 mm accuracy.** The error budget in `VALIDATION.md` §2 shows why. A typical careful reading on steel has a combined standard uncertainty of about 0.02 mm and an expanded uncertainty of about 0.04 mm (k=2); printed or soft parts, inside jaws on small holes and bad technique increase it (HYPOTHESIS until the gauge-block characterisation, `VALIDATION.md` P1). The NPL worked budget behind it gives U of 0.035 mm for a 0.02 mm-specification caliper and about 0.044 mm for a +/-0.03 mm caliper (WS-D). Cheap-caliper accuracy of about +/-0.02 to +/-0.03 mm is unverified (U8).

### 8.1 Vocabulary, used consistently in the UI

| Word | Meaning in the UI | Where it appears |
|---|---|---|
| **Resolution / display step** | The smallest step of the instrument's display (for example 0.01 mm) | Instrument chip, instrument profile only |
| **Accuracy** | Bias against a reference (trueness) | Instrument profile; "gauge-checked" badge |
| **Repeatability** | Scatter of repeated readings | Gauge R&R results, instrument profile |
| **Uncertainty (U, k=2)** | Interval likely to contain the true value, about 95% (GUM style) | Next to every value |
| **Overlay accuracy / registration quality** | How well the on-screen drawing aligns with the part | Registration chip only; never in a value |

The words "precise", "exact" and "accurate to 0.01" are not used for any measurement. Resolution is called resolution.

### 8.2 Rules

| # | Rule | Rationale |
|---|---|---|
| U1 | Every displayed value is paired with its U (k=2) and a basis badge: `datasheet`, `gauge-checked <date>`, `assumed` | `Uncertainty.basis` in the data model (`BLUETOOTH_PROTOCOLS.md` §8) |
| U2 | Resolution is shown only in the instrument chip and live widget, labelled "display step", never beside a stored dimension | Stops the 0.01 mm digits being read as accuracy |
| U3 | **Digits policy.** MEASURED: instrument digits as displayed (so the user can compare with the LCD), with U beside. INFERRED: value rounded to the decimal place of U's last significant digit, U shown. ESTIMATED: at most one decimal, with the tilde, never finer than its sigma. ASSUMED: nominal digits as entered | Values do not claim more digits than their uncertainty |
| U4 | Exports write the reading as captured (no rounding) with U as metadata | App-induced error at most 0.01 mm in tier T3 (`VALIDATION.md` §7) |
| U5 | The first connection of an instrument shows a one-time card explaining display step versus uncertainty | See copy below |
| U6 | A reading from an instrument without a characterisation uses datasheet or assumed U and shows an amber `assumed U` badge until characterised (`VALIDATION.md` P1) | Honest default |
| U7 | Technique modifiers raise U and are shown as a reason: inside jaws on small holes, soft or printed parts, temperature mismatch | Contact force on printed parts may add 0.02-0.1 mm (PLAUSIBLE), a PLA part vs a steel caliper about 0.029 mm per 5 K per 100 mm (`VALIDATION.md` §2.2, arithmetic) |
| U8 | Redundancy gives consistency, not truth. VERIFIED text says "self-consistent within stated uncertainty". Errors common to all readings (caliper scale, zero, systematic technique) are not detectable by cross-checks with the same instrument | Statistical limit of redundancy. Gauge-block checking is the remedy |
| U9 | Accuracy classes are used for claims: hobbyist CAD (measured dims U at most +/-0.2 mm), functional printing (+/-0.1 mm steel, +/-0.1-0.15 mm printed or soft), clearance-fit replacement (+/-0.05 mm after caliper verification against gauge blocks). Press and bearing fits are not claimed. Professional metrology is not claimed (`VALIDATION.md` §7, tiers T2-T5) | Matches the evidence |
| U10 | The planner reports, per output, whether the class target is met and which reading closes the gap. If the target is tighter than about three times the caliper technique sigma, the app recommends a micrometer or pin gauge or says the caliper cannot reach the class (`MEASUREMENT_PLANNER.md` §8) | |
| U11 | Overlay uncertainty is displayed as opacity, ring and halo of the annotation layer, never as an uncertainty on a dimension | `SPATIAL_ANNOTATIONS.md` §5 |
| U12 | Tolerance checks (Inspect, later) use guard banding. With U about 0.04 mm and a test uncertainty ratio of 4:1, a caliper can verify tolerance bands of +/-0.16 mm or wider, roughly IT13 around 18-30 mm (`VALIDATION.md` §2.4). Results are in-tolerance, out-of-tolerance, or *indeterminate (within the guard band)* | Avoids false accept |

### 8.3 Copy examples (draft)

| Situation | Copy |
|---|---|
| First connection, U5 | "Your caliper changes in steps of 0.01 mm. That is the display step, not the accuracy. A careful reading with a caliper is typically good to about ±0.04 mm. Métrologie shows both." |
| Value row | `8.02 mm   ±0.07   (inside jaws, hole 8 mm)   datasheet` |
| Inferred row | `(40.02) ±0.06   inferred from 3 readings` |
| Estimated row | `≈ 8   ±0.3   visual estimate, not a measurement` |
| Uncharacterised instrument | `Instrument not gauge-checked: ±0.04 is a datasheet value.` |
| Small hole | `Small hole: inside jaws add error. About ±0.07 at 8 mm and ±0.1 at 3 mm. A pin gauge is better.` (numbers illustrative; derive from the profile and the B²/(2d) term) |
| Soft or printed part | `Printed parts compress under the jaws. Use light, even pressure. Add about ±0.1 to the uncertainty.` |
| Class gap | `Hole pitch X: ±0.064 now. Functional printing needs ±0.05. One extra span reading gets ±0.032.` (placeholders) |
| VERIFIED | `Verified for functional printing: all checks passed, assumptions tested. Self-consistent, not independently calibrated. Caliper gauge-check: none / 2026-01-02.` |
| Tolerance, indeterminate | `Result 8.07 ±0.04 against limit 8.10: cannot decide. Needs a more accurate instrument.` |
| Export footer | `Values are instrument readings with stated uncertainty. Not suitable for press or bearing fits.` |

Copy is a draft for the UX writing pass; the numbers shown are placeholders from the worked examples, not measurements.

---

## 9. Completeness metrics and "determined vs verified"

### 9.1 Quantities (from the planner, `MEASUREMENT_PLANNER.md` §4, §6.2, §7)

| Quantity | Definition | Source |
|---|---|---|
| `n` | Number of continuous template parameters under the active assumptions | Template |
| `rank` | Rank of the Jacobian of captured, confirmed readings plus assumption rows | Planner |
| `DOF` | `n - rank`. Computed from readings plus assumptions only, never from visual priors | Planner rule |
| Determined fraction | `rank / n` | |
| `nu` | Total redundancy: confirmed readings minus rank | |
| Checks | Items with role CHECK or ASSUMPTION_TEST: planned, captured, passed | |
| Output class gap | For each output dimension, current sigma versus the accuracy-class target; count within class | |
| Weakest link | The output with the largest sigma over target, with the reading of greatest c-optimal gain | |
| Open conflicts | Count of CONFLICT items | |
| Unconfirmed | Count of CAPTURED-unconfirmed readings | |
| Waived | Count and list | |
| Assumptions | Active, tested, failed | |

### 9.2 Model status (four states)

| Status | Condition | What the user is told | Allowed actions |
|---|---|---|---|
| UNDER-CONSTRAINED | DOF > 0 | `3 of 8 dimensions determined. Dimensions marked ≈ are visual estimates, not measurements.` | Continue, export with ESTIMATED parameters flagged |
| DETERMINED, UNVERIFIED | DOF = 0, `nu` = 0 | `All 8 dimensions determined. Nothing cross-checks them yet. Add checks to verify (about 20 s each).` | Add checks, export with "unverified" stamp |
| VERIFIED | DOF = 0, every active assumption group has a passed test, every captured reading has redundancy above threshold or a waiver, a wrong reading is likely enough to be flagged (otherwise the user sees a "weaker check" warning, ADR-0022), outputs meet the class | `Verified for functional printing. Self-consistent within stated uncertainty.` plus caliper gauge-check date | Export |
| INCONSISTENT | Residual test fails | `Readings disagree by more than their uncertainty. Suspects: ...` | Resolution flow |

**Determined is a completeness statement. Verified is a consistency statement.** Neither means accurate. "Determined" means the readings fix every parameter; "verified" means redundant readings and assumption tests agree within the stated uncertainties for the chosen class. Neither says anything about an error common to all readings, such as a caliper with a scale error, a dirty zero or a consistently tilted technique (U8). The gauge-block characterisation (`VALIDATION.md` P1) addresses that and appears as a line in the VERIFIED message.

### 9.3 Progress display

Two counts, not one percent (`VIEWFINDER_UX.md` §6):

```text
determined  8/8   (DOF 0)
verified    2/5   checks passed (redundancy 2)
class       functional print: 6 of 8 outputs in class
```

A single "percent complete" would show 100% at DETERMINED, UNVERIFIED, which contradicts planner recommendation 6.

### 9.4 Completion rule

The loop does not end by itself. At DETERMINED, UNVERIFIED the viewfinder proposes the planner's top checks and the assumption tests. It offers "Finish as is" with the status stamp. At VERIFIED it offers review and export. The user decides when to stop. There is no wizard step labelled "done" before the status line permits it.

### 9.5 What is not counted

- ESTIMATED values do not count toward `rank` or any fraction (prior never counts).
- WAIVED readings do not count; they are listed with reasons.
- ASSUMED values count only through the assumption's own rank contribution, and the assumption's test is counted as a check.
- A CAPTURED, unconfirmed reading counts as pending until confirmed.

---

## 10. Interactions with hands-free and the viewfinder

| Element | Contract |
|---|---|
| Spoken item title | Generated from `InstructionSpec` (section 3.4) when an item becomes ACTIVE |
| Earcons | Driven by the capture and status events; see `VIEWFINDER_UX.md` §10.3 |
| Voice commands | `confirm`, `retake`, `undo`, `skip`, `next`, `repeat`, `capture` (streaming only), `reassign to <item name>` map to `UserEvent`s |
| Expected value | Spoken only on mismatch (section 7.3) |
| Registration state | Not part of the guidance state. Capture does not wait for registration |
| Voice availability | Offline recognition on GrapheneOS is unverified. All voice commands have a tap equivalent |

---

## 11. Validation of the guidance rules

None of the rules above has been tested. Each carries an acceptance test.

| ID | Rule under test | Method | Pass criterion (proposal) |
|---|---|---|---|
| G-T1 | Stable-reading rule S1-S8 | Streaming caliper (Sylvac reference), 100 captures at the bench, with and without tremor, resting-caliper and drift cases | at most 1% false auto-capture (the Exp 15 criterion), no double capture, parameters logged |
| G-T2 | Duplicate and contested windows | Scripted double presses and rapid tap-then-press sequences on a simulated driver | zero lost, zero duplicated readings in 200 button-triggered captures (Phase 1 criterion), zero mis-bound readings in 50 contested trials |
| G-T3 | Association and chooser | E5: 50 scripted trials including mismatches | 100% correct association with one-tap correction |
| G-T4 | Plausibility thresholds | Injected gross and subtle errors | gross errors flagged at least 95%; false hold rate at most 5% |
| G-T5 | Confirmation policies | A/B: STRICT vs TIMED, 30 captures each | wrong reading accepted unnoticed: at most 2% (matching the wrong-feature target) |
| G-T6 | Ordering (mode-minimal vs interpretable-first) | Exp 9 user trial, 5 users | at least 4 of 5 complete without asking what is next; time per plate recorded |
| G-T7 | Technique cues and PEAK/MIN hold | Gauge R&R on a ring gauge and gauge blocks with and without cues | Variance not worse than no-cue condition; effect size recorded |
| G-T8 | Messaging comprehension | 10 users shown a value row and class messaging | at least 9 of 10 can say what the ±U means and that 0.01 is a display step |
| G-T9 | Instruction clarity | 5 users, contact naming by labels vs by direction | task errors per condition |

---

## Wave-2 challenges

1. **Confirmation policies disagree across wave-1 documents** (section 5.3). The planner says auto-stable may confirm; the Bluetooth document says HID is always user-confirmed; the tracking document requires button or voice confirmation until false-capture rate is measured. Resolved by a policy matrix keyed on capture method and plausibility.
2. **The tracking document assumes the jaw mode is known** (`INSTRUMENT_TRACKING.md` §6 per-mode geometry), while WS-B found calipers cannot report it. The guidance depends on a user declaration, a mismatch prompt and a plausibility check. Any future tracking level must treat jaw mode as user-declared state.
3. **Stable-reading detection does not exist for the most common cheap calipers.** HID wedge is one value per press (section 5.1). Brief §8's "automatic stable-reading detection" therefore only applies to Sylvac GATT and the ESP32 adapter.
4. **The stable rule and the technique conflict for round parts and small holes.** A diameter reading is an extremum while rocking, not a stable value. A plain stable-reading rule would capture a wrong stationary value. The design adds MIN_HOLD / PEAK_HOLD (PLAUSIBLE technique, untested), and the capture rule becomes part of the plan item.
5. **The planner's ordering leaves a user-experience question open.** Interpretable-first and mode-minimal give identical final accuracy (planner §6.3) but 3 vs 1 jaw-mode switches for the 4-hole plate. The planner doc defers to a trial. This document proposes mode-minimal as a default (untested).
6. **Plausibility is weak exactly when it is most needed.** The visual prior is wide early, so `z` flags only gross errors. Subtle mis-association needs redundancy, which only exists later. The mitigation is datum confirmation and early checks, not a clever threshold.
7. **Redundancy checks cannot detect common-mode instrument error.** VALIDATION makes the caliper the floor for every claim; VERIFIED in the planner means consistent, not true. The messaging adds the gauge-check date for that reason.
8. **VALIDATION tier T3 says app-induced error at most 0.01 mm**; display rounding rules must not affect exports. U3 (display digits) and U4 (export unrounded) are deliberately separate.
9. **The expected-value display is a UX choice with a measurement-science side effect** (anchoring). The planner proposes the expected value as a prediction; the UI hides it by default.
10. **The brief's "highlight the next recommended measurement" assumes the jaws can reach the contact.** Reach and visibility are a manual flag in the MVP (planner §8) and the user needs a way to say "can't reach", which the brief does not discuss.

## Recommendations

1. Implement the viewfinder as a renderer of a revisioned `GuidanceState` and send `UserEvent`s back (section 2). Keep DOF, ranking, status and association in the KMP core.
2. Represent instructions as structured slots (`InstructionSpec`) and generate overlay text, speech, cover-screen text and accessibility labels from them.
3. Name contacts by object-frame labels (datum edges, hole numbers) drawn on the overlay, not by screen direction.
4. Implement the stable-reading rule only for streaming drivers; store its parameters with each capture. Add MIN_HOLD and PEAK_HOLD as plan-item capture rules; treat them as experimental until a gauge R&R shows benefit.
5. Adopt the confirmation matrix (section 5.3) with STRICT as the safe default for the first reading of a type and after mode switches, and TIMED as an opt-in.
6. Implement the association rule with explicit windows (duplicate 1.0 s, contested 500 ms, settle 800 ms) and a chooser for every ambiguous case. Log mis-association statistics.
7. Hide the expected value by default; show it on mismatch.
8. Use the four-state status line and the two-count progress display. Include the "self-consistent, not independently calibrated" wording and the caliper gauge-check date in VERIFIED.
9. Pair every value with U and basis; separate display step from uncertainty everywhere; keep exports unrounded with U as metadata.
10. Run G-T1 to G-T9 with the Phase 1 caliper characterisation and Exp 9, 13-15.

## Open questions / unverified

- The BLE notification rate and interval of the reference caliper, which sets `W` and `n_min` for the stable rule. Not stated by any source read.
- Real hand tremor and drift at 0.01 mm resolution, and whether `k` = 1 count can ever be satisfied in practice.
- Whether MIN_HOLD / PEAK_HOLD capture improves or worsens measurement quality compared with button capture plus a technique cue.
- Whether timed (negative) confirmation is acceptable to users and what unnoticed-error rate it produces.
- Whether the 500 ms contested window, 800 ms settle delay and 1.0 s duplicate window are right. All are guesses.
- Plausibility thresholds (`|z|` of 3 and 6) are borrowed from association heuristics and are untested.
- Instrument profile data: inside-jaw offsets, step-mode geometry and depth-rod reference end per caliper model; which models will have verified profiles at launch.
- The U values quoted in copy examples are placeholders from worked examples; real values need `VALIDATION.md` P1 on the actual instrument.
- Whether `DATA_MODEL.md` will adopt `ZERO_CHECK` as a measurement type, the `captureRule` metadata and the proposed `CaptureRule` extensions.
- Whether the tolerance and class language in section 8 is acceptable to the licensing and claims reviewer (WS-G) and consistent with the brief's accuracy tiers.
- Whether the HID wedge unit and digit parse can be validated at all without the user reading the caliper's LCD (no in-band unit, resolution or integrity).
- The effect of caliper jaw-mode offsets and the B²/(2d) term for the actual jaw geometry of the reference caliper (the NPL figures were for a specific jaw model).
