# ARCore scale spike (throwaway)

Collects numbers for the "phone scale" experiment in `docs/PHONE_CASE_PLAN.md` section 2. Not product code, not in the main build (the ARCore AAR is proprietary, ADR-0002/0008). Makes no accuracy claim.

Build: `cd spikes/arcore-scale && ./gradlew assembleDebug` (needs the same JDK/SDK as the main project).
Use: lay the phone flat on a textured table, move the camera slowly until a plane is found, tap the four corners in order, compare the four edge lengths with the caliper's length and width. Repeat at three distances and two lighting conditions, three times each. Logs use tag `ARSCALE`.

## Open questions / unverified
Depth-image coordinate mapping and the 16-bit value format were written from memory of the ARCore API and need checking on a device; whether Play Services for AR runs on the test phone is unknown.
