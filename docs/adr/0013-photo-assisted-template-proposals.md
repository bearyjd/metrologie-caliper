# ADR-0013: Photo-assisted template proposals

Date: 2026-12-12. Related: ADR-0001, ADR-0002, ADR-0003, [PHOTO_ASSISTED_TEMPLATES.md](../PHOTO_ASSISTED_TEMPLATES.md), [FEATURE_RECOGNITION.md](../FEATURE_RECOGNITION.md) §1, §5, [MVP.md](../MVP.md) §2.3.

## Status

Proposed. Requested by the owner on 2026-12-12 after the first real session; not yet accepted. If accepted it narrows the MVP out-of-scope line "Automatic object or feature recognition" (see Consequences).

## Context

- The first session on real hardware (2026-12-11/12, `docs/results/`) showed that starting a project is the weakest step: the user picks from a text list of template names, then the app judges readings against the template's built-in default sizes. That second problem was a defect (a 60 x 40 x 20 mm default was treated as the user's estimate; fixed in PR #30 by treating a default as no prediction at all).
- The owner wants to photograph a part, have the app guess the template, and then be walked through the measurement steps.
- `FEATURE_RECOGNITION.md` already concluded that recognition's role is proposal and association, not measurement; that a calibrated near-orthographic photo on a printed board is the most accurate phone-only route (PLAUSIBLE, unmeasured); that ARCore depth cannot see features under about 100 mm; and that vision-language models give class-level hints only and, on-device, depend on Google services (S20, S21).
- Project rules: vision, depth and companion output are never MEASURED (DATA_MODEL I-4); a proposal is never silently applied; the `foss` flavour and the `airgap` build carry no Google Play services, ML Kit or network.

## Decision

1. **Proposals, not decisions.** The app may suggest a template and rough sizes from one photo. The suggestion is a ranked list (at most three) with the basis shown. Nothing is created until the user picks one. A picture-based manual chooser is always available and is the fallback whenever the proposal is absent, wrong or unavailable.
2. **Rough sizes are visual priors.** Sizes read from the photo enter the project as `ESTIMATED` values, source `VISION`, with a stated uncertainty. They condition the estimator and the plausibility check but never count toward "determined" and are never shown as measured (DATA_MODEL I-4, ADR-0001). A template default stays source `TEMPLATE_DEFAULT` and gives no prediction.
3. **Deterministic 2D analysis first, in pure Kotlin, offline.** The first implementation is a rule-based classifier on the part's outline and its holes, computed from a rectified photo of the part lying on a printed board of verified scale. It runs on-device in every flavour. No network, no depth, no ARCore, no learned model in the first version.
4. **No scale, no sizes.** Without a registered board (or with an unverified print scale) the app may still propose a template from shape alone but must not show sizes.
5. **One question beats a guess.** Where the photo cannot separate two templates (a rectangle can be a block or a shaft lying down), the app asks one plain question instead of ranking blindly.
6. **A proposer interface for later.** Proposal providers sit behind one interface (`TemplateProposer`). A vision-language model provider is FUTURE: only if it can run offline with an open licence, never in the `airgap` build over a network, and only ever producing a proposal chip.
7. **The photo stays on the device.** It is processed in memory. It is stored in the project only if the user keeps it as a reference photo (see open question), and any share-export strips EXIF as for every image.
8. **No accuracy claim from this feature.** Proposal quality is reported only from the experiment in the design doc (top-1 and top-3 template accuracy, size error against the caliper), and until it has run the feature is labelled as an unmeasured suggestion in the app and the docs.

## Alternatives considered

| Alternative | Why not (now) |
|---|---|
| Vision-language model first | Weak at sizes (S20); the on-device option needs Google's AICore and an unmodified device, so it cannot be in `foss`/`airgap` and is unverified on GrapheneOS; open models are heavier and not researched. Kept as FUTURE behind the proposer interface. |
| ARCore or Jetpack XR depth | Cannot resolve features under about 100 mm; proprietary; excluded from `foss` (ADR-0002, ADR-0003). |
| Learned CAD or point-cloud reconstruction | Research-grade, GPU-bound, mostly non-commercial licences (FEATURE_RECOGNITION §2.4, §6). |
| Picker only, no photo | Fixes the text-list problem but gives no sizes, so the plausibility check has no real prior. Kept as step 1 and as the permanent fallback. |
| Cloud recognition | Violates the privacy rules and the `airgap` build. |

## Consequences

Positive: a quicker, less confusing start; real priors instead of template defaults (which lets the early gross-error check work again); the whole path works offline and under the AGPL with no proprietary dependency.

Negative / costs:
- The current printed board has no free area for a part (12 markers fill the board; the scale bar sits below). A new board variant is needed (markers framing a blank stage). This is a dependency, not yet designed in detail (design doc §4).
- Rule-based classification covers only the templates that have a clear outline signature; others fall back to the picker. Misclassification is possible; the confirm step and the one-question rule are the guard.
- Documentation changes: the MVP note "automatic object or feature recognition is out of scope" becomes "a narrow, proposal-only form is in scope if this ADR is accepted".

## Revisit if

- The experiment shows top-3 template accuracy too low to be useful (the proposal becomes noise; fall back to the picker only).
- Size estimates from the photo are not better than the template default for the plausibility check (drop sizes, keep template proposals).
- An open, offline, permissively licensed vision model proves useful on the Pixel (add a provider behind `TemplateProposer`).

## Recommendations

1. Accept the ADR, then build in the order of the design doc: picture chooser, board with a stage, outline classifier, holes and slots, optional extras.
2. Run the design doc's experiment before any wording in the app implies the suggestions are reliable.

## Open questions / unverified

- Whether to keep the photo in the project (privacy versus provenance); owner decision (OQ-44).
- Whether the board variant with a stage fits the marker dictionary (16 ids) and keeps the 12-marker registration quality; unmeasured.
- Everything about proposal accuracy: no measurements exist.
