# First printed board and inch-mode refusal on hardware (2026-12-11)

One informal session. Pixel 10 Pro Fold, `profile` build, GemRed Bluetooth caliper (uncalibrated; its uncertainty is still PLACEHOLDER). Nothing here is an accuracy result.

## Observations

| Observation | How it was seen | Evidence |
|---|---|---|
| First board print: the 100 mm scale bar measured 90.03 mm | Owner's caliper reading | DEMONSTRATED, one print |
| With that print: ACQUIRING, 5 of 12 markers, corner residual over 1.5 px, about 30 ms per frame | Screen capture | DEMONSTRATED, one frame |
| Reprint on US Letter from an exact-size PDF: scale bar measured 99.5 mm | Owner's caliper reading | DEMONSTRATED, one print |
| The reprinted board reached REGISTERED | Owner's report; status text not captured | PLAUSIBLE until captured |
| Inch-mode press `3.1530` inside a "Rectangular block" project was refused with the inch-mode notice; nothing was recorded (0 unconfirmed) | Screen capture, build at f5718d5 | DEMONSTRATED, one press |

## Not yet tested

- A millimetre press becoming a pending reading inside a project, and confirming it.
- The six-length printed board check, repeatability, and any camera-derived dimension.

## Recommendations

- Treat a printed SVG as unsized until its scale bar has been measured: the first print was about 10% small. Consider offering a PDF with the exact page size from the app (the PDF used here was made with a one-off script that is not in the repository).
- Apply the printed-scale result to detection, or refuse metric output from an unchecked print: the check currently affects only its own view.

## Open questions / unverified

- Why the first print was small (which file and which print settings were used is not known).
- Whether the remaining 0.5% is printer scaling or caliper placement on printed edges.
- Why the first print did not register (hand motion, paper flatness, camera model and corner precision are all untested candidates).
