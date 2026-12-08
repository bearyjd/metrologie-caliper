# Marker detector: synthetic robustness sweep

Evidence label: **DEMONSTRATED on synthetic images only** (`perception/fiducial` jvmTest `SyntheticSweep`). No real camera, printed board, lens, rolling shutter or motion blur is involved. These numbers say nothing about accuracy, only about whether markers are found.

Setup: `BoardLayout.PLACEHOLDER` (4 x 3 markers, 30 mm on a 40 mm pitch), 640 x 480 luma, pinhole f = 0.8 x width, 3 x 3 supersampled render, one fixed roll of 8 degrees, seed 3. Cell shows markers found out of 12.

| Condition | Result (found / 12) |
|---|---|
| Yaw tilt at 330 mm: 0, 20, 40, 55, 65, 75 deg | 12, 12, 12, 10, 6, 0 |
| Distance (yaw 10, pitch 10): 200, 330, 500, 700, 900, 1200 mm | 12, 12, 12, 10, 0, 0 |
| Gaussian noise sigma 0, 5, 10, 20, 30 grey levels | 12 for all |
| 3 x 3 blur with noise 10 at 600 mm | 12 |
| Contrast gain 1.0, 0.6, 0.3, 0.15 (+20 offset) | 12, 12, 12, 0 |
| Horizontal illumination gradient +-0%, 25%, 50%, 75% across frame | 12 for all |
| Dim (gain 0.25) with noise 6 | 12 |

## What this means for the Thursday test (PLAUSIBLE, from the synthetic limits)

- The limiting factor is marker size in pixels, not noise or lighting. A 30 mm marker at 640 x 480 stops decoding between about 700 and 900 mm; hold the camera within about 0.5 m.
- Keep the board within about 45 degrees of face-on; it degrades from 55 degrees.
- Very low contrast (about 30 grey levels between black and white) fails: print solid black, use matte paper, avoid glare.

## Recommendations

1. Treat 0.5 m and 45 degrees as the first-test working envelope, then replace it with real-camera numbers.
2. Re-run the sweep when the layout, resolution or thresholding changes; the test asserts only the floors above.
3. If 640 x 480 proves too coarse on the phone, raise the analysis resolution before changing the detector.

## Open questions / unverified

- Real lens distortion, autofocus blur, rolling shutter and printed-paper gloss are not modelled.
- The on-device frame time (about 630 ms on a debug build) is unexplained; see the timing line in the Camera tab.
- Behaviour of the final printed board (marker size is a PLACEHOLDER design) is untested.
