# Métrologie icon

A caliper (white fixed jaw and beam, amber sliding jaw) gripping a part. Amber is the app's "next" colour (Okabe-Ito).

Single source: `scripts/make_icons.py` (geometry on the 108 x 108 Android adaptive grid; no dependencies). Re-run `python3 scripts/make_icons.py` from the repo root to regenerate everything below; do not hand-edit the outputs.

| File | Use |
|---|---|
| `metrologie-icon.svg` | Full-colour master with rounded background: README, web, stores, other platforms |
| `metrologie-icon-foreground.svg` | Transparent background: any surface you colour yourself |
| `metrologie-icon-mono.svg` | Single colour (black): themed/monochrome icons, print, favicons |
| `png/metrologie-icon-{512,192,48}.png` | Raster copies of the master |
| `app/src/main/res/drawable/ic_launcher_*.xml`, `mipmap-anydpi/ic_launcher*.xml` | Android adaptive icon incl. themed (monochrome) layer; minSdk 31, so no legacy PNG mipmaps |

Original artwork for this project, licensed with the repository.
