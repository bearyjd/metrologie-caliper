# ARCore scale spike, first attempt (2026-12-13)

Device: Pixel 10 Pro Fold. App: `spikes/arcore-scale` (throwaway). Evidence class: DEMONSTRATED for what happened; nothing here is an accuracy figure.

## What happened
- ARCore (Play Services for AR) installed and ran; depth mode AUTOMATIC was accepted.
- Run 1 (plain surface, dim): plane count stayed 0, tracking paused with INSUFFICIENT_LIGHT / INSUFFICIENT_FEATURES; every tap answered "no plane".
- Run 2 (after adding a depth-point fallback; three rounds of four taps): hit lists mixed plane hits at 0.05-0.17 m with depth-point hits at 0.5-0.8 m and plane hits at about 0.9 m. Corners were therefore taken from different surfaces. Resulting edge lengths: 745.5, 813.8, 450.0, 164.6 mm; 616.4, 67.2, 633.9, 219.4 mm; 422.0, 550.6, 426.5, 216.3 mm. None of these is usable. The depth-image value at the taps (507-837 mm) was within about 20% of the depth-point hit distance (545-811 mm), not tighter.
- Caliper truth supplied by the owner afterwards: length 115.49 mm, width 75.70 mm (so the "roughly 150 x 70 mm" above was only a guess). Against that truth no round came close: the shortest edge in each round was 164.6, 67.2 and 216.3 mm (+43%, -11%, +87% against the nearest of L or W), and every other edge was larger than 200 mm or unrelated to the phone. The one edge within 11% (67.2 mm) joined two taps that hit a plane about 5 cm from the camera, which was not the table, so it is a coincidence, not a measurement.

## Reading
This attempt is invalid as a measurement (mixed hit kinds, no stable table plane, no ground truth). It does not show what ARCore can do under good conditions. It does show that ARCore did not give a stable table plane under this setup, which is the practical risk for a phone-sized object.

## Recommendations
Do not build ARCore scale into the product on this evidence. If tried again: one hit kind only, a textured well-lit table, record the caliper L and W first, and fix the tap order. Prefer a known-size reference (card or printed scale bar) in the same photo.

## Open questions / unverified
Whether any ARCore route beats the 2% prior sigma (HYPOTHESIS: no); the depth-image coordinate mapping used in the spike is unchecked.
