# What Métrologie claims, and what it does not

As of 2026-12-22. Labels as in [AGENTS.md](../AGENTS.md): VERIFIED means read in the code, DEMONSTRATED means it ran in the stated way. The rules behind this page are [MVP.md](MVP.md) section 6, including the list of words and phrases the product must not use.

## What it does

| Statement | Basis | Limit |
|---|---|---|
| The dimensions of a model come from your readings. A photo or a typed guess is an estimate and is labelled so | VERIFIED; JVM tests | The position and size of cut-outs, and a tapped outline, are estimates from a picture and do shape the case. How far a plug stands out is a number you type |
| Each reading is stored with its source, instrument, time and what the caliper sent or you typed | DEMONSTRATED in JVM tests | A keyboard caliper sends no unit; millimetres are assumed |
| It says which sizes are still missing and when the readings fix every size ("determined") | DEMONSTRATED in JVM tests | Determined is not checked |
| It writes scripts, drawings, meshes, readings and a provenance record on the phone | DEMONSTRATED in JVM tests; a case STL was made on the owner's phone | Scripts were not run in OpenSCAD, CadQuery or build123d as part of the app; see STATUS for which files any slicer has opened |
| The `foss` build has no internet and no location permission | VERIFIED: CI checks the permissions of the debug APK | If you share a file or a photo to another app, that app may send it. The `arcore` build has the internet permission and sends a photo to an online service you choose, with your key, only when you press to send it |
| No accounts and no analytics | VERIFIED (read) | - |

## What it does not claim

- **No accuracy figure.** Every uncertainty is `PLACEHOLDER`. A 0.01 mm display step is not 0.01 mm accuracy. How much the app itself changes a value has not been measured.
- **No fit.** No case has been printed. Wall, clearance, lip, corner radius and cut-out margin are assumed constants. Printed size depends on your printer and material, which have not been measured.
- **No tight fits.** Do not rely on it for parts that must press or slide together closely.
- **No standard.** The project claims no conformance to any measurement standard and no traceability of any reading.
- **Not any caliper.** See [INSTRUMENT_SUPPORT.md](INSTRUMENT_SUPPORT.md) for what has run, which is very little.
- **Not any object.** It works from a few templates and from an outline you tap. It does not scan, and it does not recognise objects by itself.
- **No sizes from the camera.** The **Camera** tool shows a live view and an experimental board detector that has only run on synthetic images; it adds no measurement.

## Open questions / unverified

- No one other than the author has reviewed this page.
- No CI check scans the app's strings for prohibited words; the test `UserDocsTest` covers only the README and these user documents.
