# ADR-0006: Instrument-tracking ladder with go/no-go gating

Date: 2026-12-06. Related: ADR-0002, ADR-0007, [ARCHITECTURE.md](../ARCHITECTURE.md) §7.

## Status

Proposed.

## Context

Brief §13 lists six progressively advanced approaches (guided capture to intelligent capture) and §22 says advanced instrument tracking must not be required for the MVP. The brief's roadmap puts fiducials in Phase 7 (§21).

Evidence:

- Tag tracking provides "where", not "how big"; the caliper still supplies the dimension. Association only needs about 1 mm-class localisation to say which feature the jaws touch (INSTRUMENT_TRACKING §0).
- First-order model (HYPOTHESIS, no published study of this exact case): a 25 mm AprilTag at 25-40 cm on the Pixel main camera at 12 MP gives 0.3-0.7 mm 1-sigma at the jaw tip, about 0.6-1.2 mm in 3D with calibration and intrinsics (INSTRUMENT_TRACKING §4).
- Resolution is decisive: error scales as 1/f; ARCore's 640x480 CPU image would give about 2.5 mm versus about 0.4 mm at 12 MP (INSTRUMENT_TRACKING §4.2, §8).
- A single coplanar tag has a near-face-on weak zone (1.5 mm versus 0.4 mm at 35 degrees in the model); a two-face roof mount fixes it (INSTRUMENT_TRACKING §5).
- AprilTag-class tags (tag36h11, tagStandard41h12; BSD-2) are best supported; default OpenCV ArUco corners are poor; ChArUco belongs on the board (INSTRUMENT_TRACKING §1, §10).
- No open-source marker-tracked caliper exists; this is novel and unproven (INSTRUMENT_TRACKING §3).
- Board and mat fiducials (object frame, scale, calibration) are independent of the caliper and belong in Phase 2/3 (SYNTHESIS C2; ADR-0002).
- The stable-reading plus static-tag capture rule helps ordinary capture even with no tracking (INSTRUMENT_TRACKING §6, recommendation 8).

## Decision

1. **Levels 1 and 2 (guided capture, confirmed capture) are the MVP.** Level 3 (visual instrument recognition) is optional and dropped if detection is below 90 percent on a test set.
2. **Board fiducials are in the MVP** (ADR-0002). They are not the same thing as the caliper tag and carry no dependency on Level 4.
3. **Levels 4-6 sit behind a feature flag and behind explicit gates**, each with the thresholds written in INSTRUMENT_TRACKING §7:
   - Exp 13 (tag jitter, 2-4 day spike, run early and independently of Phase 7): detection at least 95 percent of static frames, jitter at most 0.3 mm lateral and 0.8 mm depth at 12 MP, ambiguity flips below 2 percent, reprojection RMS below 0.5 px. NO-GO if jitter exceeds 2 mm or flips exceed 5 percent.
   - Exp 14 (jaw-surface localisation): RMS 3D at most 1.0 mm, 95th percentile at most 2.0 mm, remount recalibration under 2 minutes.
   - Exp 15 (auto-association): at least 95 percent correct for features at least 10 mm apart over at least 200 trials, false auto-capture at most 1 percent, with confirmation still required.
4. Architectural commitments that cost little now: a dedicated at least 1080p tag stream owned by the `FrameSource` with AF locked and OIS/EIS off; pose published with covariance, ambiguity ratio and exposure timestamp; both IPPE solutions requested; calibration records for tag geometry, mount transform and timing stored per mount (DATA_MODEL §5); the capture-eligibility rule (stable BLE count within +-1 for at least 300 ms, static tag, unambiguous pose) implemented as a user-facing quality gate from Level 1.
5. Default instrument fiducial: a roof bracket with two AprilTag faces tilted +-25-35 degrees, per-mount calibrated; paper-on-rigid-carrier tags rather than multicolour FDM tags until the latter are tested.

## Consequences

Positive: the MVP carries no unproven tracking risk; the cheapest high-value experiment (Exp 13) is scheduled early and its measured pixel noise replaces the largest assumption in the error model; the data model and camera pipeline do not need rework if Levels 4-6 pass.

Negative: automatic association and hands-free capture arrive late or never; the tag stream constraint (a separate high-resolution stream) rules out running tag tracking on ARCore's CPU image, so Levels 4-6 may require the `foss`/MarkerOnly path or a working Shared Camera configuration.

## What would reverse this decision

- Exp 13 GO with margin and Exp 14 GO would justify promoting Level 4-5 into an earlier phase (visual overlay of the caliper first, then association).
- Exp 13 NO-GO (jitter above 2 mm or flips above 5 percent) removes Levels 4-6 from the roadmap; the product ships at Level 2 with "suggested association" prompts.
- User testing shows the confirm-every-reading flow is unacceptable even with the plausibility gate: then Level 6 (auto-capture) becomes a priority despite its cost.
- A calibrated depth or time-of-flight sensor on future hardware (Android XR glasses) makes a different tracking approach cheaper; this ADR would then be superseded for that hardware only.
