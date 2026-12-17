# Store sweep: Google Play and F-Droid (2026-12-17)

Follow-up to [MARKET_AND_UX_STUDY.md](MARKET_AND_UX_STUDY.md), which did not search the stores directly (backlog LF-19, task A4). Docs only; no code changed. Sources and access dates: [sources/2026-12-17-store-sweep.md](sources/2026-12-17-store-sweep.md); numbers in square brackets cite it.

Labels (AGENTS.md): VERIFIED = a page was fetched and read in this sweep. PLAUSIBLE = search snippet or a third-party mirror only. HYPOTHESIS = untested inference. "Not found" means this sweep did not find it, not that it does not exist. Queries used generic terms only (caliper, Bluetooth, phone case, STL, 3D print); no project, person or personal detail was in any query.

## Method and limits

- Google Play listing pages could not be read: fetching `play.google.com` pages returned only a truncation placeholder [1]. So no Play install count, rating, price or permission list is VERIFIED from Play itself. Where a number appears, it comes from a third-party mirror (chrome-stats.com) and is labelled so.
- F-Droid was searched with its own search page for `caliper`, `digimatic`, `micrometer`, `openscad`, `stl`, `3d print` and `phone case` [2]. Results are what the index returned on 2026-12-17.
- Web search snippets are US-only and not exhaustive. No claim of absence is made.

## Findings

### Android apps that connect to Bluetooth calipers

| App | What it does | Evidence | Label |
|---|---|---|---|
| Caliper Voice (IDEA Engineering) [3] | Reads and speaks caliper measurements aloud with a large display. Mirror page: price 1.99 (USD in structured data), version 1.4, last updated 2026-09-19. An earlier search snippet said 0.99 and version 1.2 from the same mirror family, so price and version change and must be re-checked on Play. | Mirror page fetched; Play page not readable | VERIFIED for the mirror's text; PLAUSIBLE for what Play shows now |
| Speaking Caliper (Hackaday article, GitHub) [4][5] | Open-source Android app that reads a Bluetooth caliper or micrometer and speaks it. Article names package `com.xhbtech.speakingcaliper` and says it is on Play. Repository page shows GPL-3.0 and "2 Commits"; article recommends an iGaging Bluetooth caliper in a comment. Whether the Play listing still exists was not checked. | Article and repository page fetched | VERIFIED (article, licence on the repo page); Play availability PLAUSIBLE |
| Hoffmann HCT Mobile App | Free, iOS and Android, live view, preset and zero, CSV | Already VERIFIED in the earlier study [see study ref 1] | VERIFIED (earlier) |
| Mitutoyo U-WAVE Navi, U-WAVEPAK-BM | Free apps for Mitutoyo U-WAVE Bluetooth transmitters; step-by-step mode with GO/NG; CSV; Android 7.0+ for Navi. Names come from search results; the Play pages were not read. | Search result only | PLAUSIBLE |
| Mitutoyo CZ guide to Android [6] | Not an app: a guide that logs instrument data on Android with generic tools (serial terminal, text editor, spreadsheet). This one guide suggests, but does not show, that vendor-neutral logging is often improvised (HYPOTHESIS). | Fetched | VERIFIED for the page content only; the generalisation is HYPOTHESIS |
| EngView mCaliper, DialRead, DIGITAL TOOLS | QC and data transfer apps from search results; DialRead's found listing was on the Apple App Store, not Play | Search result only | PLAUSIBLE |

None of these apps, as described, knows which feature a number belongs to, and none generates a part. That is consistent with the earlier study.

### Android apps that make 3D printable parts or phone cases

- Dedicated Android app that generates a phone case STL from measurements: not found on Google Play by search [7]. HYPOTHESIS-level absence only, because Play could not be browsed.
- SoykaDev "AI Photo to 3D: CAD & Slicer" (`dev.soyka.cad`) is on Play per search snippets: parametric CAD with a dimension panel, STL and other exports, an offline slicer, and AI generation with the user's own API key. It is a general CAD tool, not a measure-then-generate flow, and the Play page was not read [1][7][8]. PLAUSIBLE.
- BoxGen (`nik.boxgen.app`): parametric box maker aimed at laser, router and plasma cutting. The mirror page does not mention 3D printing; version 3.1, last updated 2026-11-13 per the mirror [9]. VERIFIED (mirror text); not a printing tool.
- Desktop and web tools remain the precedent: Cuttlephone (OpenSCAD), MakerWorld customizers, CaseStudio (see the earlier study).

### F-Droid [2]

- `caliper`: one result, openScale (`com.health.openscale`, "Weight and body metrics tracker, with support for Bluetooth scales"). It matched on body-fat calipers entered by hand, not a measuring-tool integration. VERIFIED (search page fetched).
- `digimatic`, `micrometer`, `openscad`, `3d print`, `phone case`: no results on this search page on 2026-12-17. VERIFIED only as "that query returned that page"; not evidence that no such app exists.
- `stl`: five results, all viewers or general CAD (`space.nish.stlviewer`, `org.andresoviedo.dddmodel2`, `sh.fieldsmith.app`, `uk.org.retallack.claymodeler`, `com.materializr.app`). None takes caliper input or makes a phone case. Summaries only; the package pages were not read. VERIFIED for the listing text.
- A broader earlier web search for Bluetooth caliper apps on F-Droid returned only scale and wearable apps (openScale, Gadgetbridge). PLAUSIBLE.

## Reading of the evidence

- PLAUSIBLE: the seven F-Droid queries listed in Method (one search front end, 2026-12-17) returned no Bluetooth caliper app and no phone-case or OpenSCAD generator. That is a search result, not proof of absence: `bluetooth`, `vernier`, `project box` and `enclosure` were not tried, and IzzyOnDroid and other repositories were not searched.
- PLAUSIBLE: on Google Play, caliper apps are readout, voice or QC logging tools, often vendor-tied, and some are paid (Caliper Voice, price per the mirror). No measure-to-printable-case app was found.
- HYPOTHESIS: the positioning "guided caliper to case with honest provenance, offline, FOSS" is not contradicted by this sweep, but the sweep is a search, not a catalogue. Play could not be enumerated.
- Speaking Caliper is GPL-3.0 per its repository page. This project is AGPL-3.0-or-later (OQ-19/OQ-20), and GPL-3.0 code can be combined with AGPL-3.0 code, but no code is to be copied without a licence review. The repository has few commits and was not inspected for the protocol. Do not copy from it. For this project's own BLE drivers, `docs/LICENSING_AND_PRIVACY.md` records the permitted sources: reading and adapting the Apache-2.0 `SylvacCalipers`, and the project's own reverse engineering; this sweep did not audit how any driver was written.

## Recommendations

1. Keep the positioning as a HYPOTHESIS in docs and store text; do not claim "first" or "only". Say "not found in our search on 2026-12-17".
2. Before any store listing, redo the Play check by hand (owner or a browser-capable session): search terms in the Open questions below, record install counts and ratings from the page, and fix the date.
3. Check whether Speaking Caliper still has a live Play listing and what protocol it assumes, as a reading of the user-facing description only; do not clone it.
4. Treat Mitutoyo U-WAVE and Hoffmann as the compatibility baseline users will compare against (Hoffmann's app is free, VERIFIED in the earlier study; the Mitutoyo apps are free per search snippets only, PLAUSIBLE); we do not need to out-feature them on capture, only on feature-aware guidance and provenance.
5. Keep F-Droid as the natural channel for the `foss` flavour; an apparently empty field (PLAUSIBLE, see above) would mean little discoverability risk, but also gives no evidence of demand.
6. Update LF-19 as done with this doc; leave the market-size question as is (not found, not a driver).

## Open questions / unverified

- Play install counts, ratings, current prices, last-updated dates and permissions for every app above: not read (Play pages unfetchable). The Caliper Voice figures are from a mirror and disagree with an earlier snippet.
- Whether Speaking Caliper is still on Play, its date of last update, and its BLE protocol: not found.
- Mitutoyo U-WAVE Navi and U-WAVEPAK-BM Play pages: not fetched.
- Whether any Android app exists that generates a phone case or enclosure from calipers readings under search terms not tried (for example "project box", "OpenSCAD Android", "vernier", "Digimatic"): not found by this sweep; only some of these were tried on F-Droid.
- Apps hidden from US-only search or listed under other languages: not covered.
- Third-party F-Droid-compatible repositories (IzzyOnDroid and others) were not searched.
