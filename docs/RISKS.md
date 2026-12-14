# Top risks

Status: 2026-12-14. Research-phase risks stay in [TECHNICAL_RISKS.md](TECHNICAL_RISKS.md). L/I = likelihood / impact (H, M, L), judgement not data.

| # | Risk | L | I | Mitigation | Check |
|---|---|---|---|---|---|
| 1 | A measured value is silently dropped or replaced between ledger and file (seen: plate `ey`/`sy`) | H | H | session-to-export tests per template that use distinct values for every parameter | M0, M4 |
| 2 | BLE protocol uncertainty: one caliper, keyboard mode, five strings read outside the parser; inch mode sends no unit | H | H | refuse ambiguous bursts; user confirms every HID reading; traces (M1) | H2 |
| 3 | Uncertainty placeholders read as accuracy | M | H | banners in every artefact; no VERIFIED status without measured budgets | claims tests |
| 4 | 3MF or STL wrong for the slicer (never opened in one) | M | H | lib3mf round-trip in CI; manifold gate | H3 |
| 5 | Printed part does not fit: fit constants are assumed | H | M | coupon first (M6); measure the print (M7) | H3 |
| 6 | AI or vision dimensions presented as facts | M | H | proposals cannot determine a parameter; labelled; confirmation recorded | M11 test |
| 7 | AR/camera scale treated as ground truth; anchors drift | M | H | ADR-0001/0002; no dimension from AR | review |
| 8 | Two geometry implementations (on-device mesh, build123d) diverge | M | M | atelier compares them in CI | M3 |
| 9 | Licence contamination (CC-BY-SA case generators, unlicensed caliper firmware, model weights) | L | H | ideas only; dependency licences recorded; no copied code | PR review |
| 10 | Running a script from a shared bundle executes hostile code on a computer | L | H | hash check, AST allow-list, documented "own exports only" | atelier tests |

## Recommendations
Risks 1 and 4 are cheapest to retire now; 2 and 5 need one hardware session.

## Open questions / unverified
Likelihoods are unmeasured judgement.
