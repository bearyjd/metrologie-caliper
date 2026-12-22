# Sources: patent claims and prior-art re-check (BACKLOG L-1, L-4)

All accessed **2026-12-22**. Used by [../PATENT_US9342743.md](../PATENT_US9342743.md) and [../PRIOR_ART.md](../PRIOR_ART.md). "Summarising tool" means a small model answered questions about the page; its answers are weaker evidence than text read directly.

## Patents

| # | Source | How read |
|---|---|---|
| P1 | https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/9342743 (US 9,342,743 B2, 10 page images) | Read directly from the page images: title page (upper half), parts of columns 1-2, 5-8 and 11-12, and columns 13-14 with all 19 claims |
| P2 | https://data.epo.org/publication-server/rest/v1.2/patents/EP2953094NWB1/document.html (EP 2 953 094 B1) | Text read directly: title page, all 14 English claims, description in part ([0001], [0006]-[0015], [0068]-[0075], [0124]) |
| P3 | https://data.epo.org/publication-server/rest/v1.2/patents/EP2953094NWA2/document.html (EP 2 953 094 A2) | All 19 claims read directly. The A3 page (same path, `NWA3`) shows no search-report text |
| P4 | https://patents.google.com/patent/US9342743B2/en | Summarising tool: status, family, fees. Google calls its status an assumption, not a legal conclusion |
| P5 | https://patents.google.com/patent/EP2953094B1/en | Summarising tool: status, lapses, fees, no opposition |
| P6 | https://patents.google.com/patent/CN105278673B/en | Summarising tool; claim 1 paraphrased only |
| P7 | https://patents.google.com/patent/US20160040971A1/en (Bluetooth tape measure system) | Summarising tool; reported as granted (US 9774986 B2) and lapsed 2021-11-01 |
| P8 | https://patents.google.com/patent/US20140300722A1/en and https://patents.google.com/patent/US9208581B2/en | Search summary only; not opened |

## Papers and projects

| # | Source | How read |
|---|---|---|
| R1 | https://csweichel.de/papers/2015-thesis.pdf (C. Weichel, "Mixed Physical and Virtual Design Environments for Digital Fabrication", PhD thesis, Lancaster University, September 2015) | Chapter 4 (SPATA, printed pages 51-67) text read directly |
| R2 | https://pure.tue.nl/ws/files/289893671/paper.pdf (Ramakers et al., "Measurement Patterns", CHI 2023, DOI 10.1145/3544548.3581157) | Read in part: patterns 2 and 3, sections 6.2 and 7.2, start of section 10; keyword search of the rest |
| R3 | DOI 10.1145/3772318.3791414 (StoryStick++, 2026) | Abstract only, from OpenAlex |
| R4 | DOI 10.1145/3743049.3748560 (MeasureTip, 2025); 10.1145/3643834.3661523 (Integrated Calculators, 2024); 10.1145/3786995.3787070 (rulAR, 2025) | Abstracts only, from OpenAlex |
| R5 | https://api.openalex.org : works citing SPATA (DOI 10.1145/2677199.2680576), one page of results, titles read; four keyword searches, first 15 titles each | Titles read directly |
| R6 | https://gitlab.com/api/v4/projects?search= with "caliper" (first 60, not all), "digital caliper" (3), "bluetooth caliper" (0), "caliper cad" (0) | Names and descriptions read; the repositories were not opened. This search covers project names and descriptions, not code |
| R7 | https://github.com search: "bluetooth caliper" (5 results), "caliper cad android" (0) | Names and descriptions |
| R8 | https://github.com/andrefongkc-cyber/caliper | Start of README read; its sketch solver was seen in a search summary only |

## Not readable or not found

| Item | Result |
|---|---|
| Hasselt thesis (Meurs), https://documentserver.uhasselt.be/handle/1942/47187 and its PDF | **Not readable.** 503; the page says access is restricted to staff on campus or VPN because of crawler traffic. A web search summary confirmed author, title, supervisor, year 2024-2025 and the research question. No workaround was tried |
| SPATA paper, https://eprints.lancs.ac.uk/72694/1/paper194.pdf | **Not readable**: no answer from the server. The author's thesis chapter was read instead (R1) |
| ARCAD, https://devpost.com/software/arcad | **Not readable**: 403. Search summary only. No public source repository found in one search |
| Codeberg search (API and page) | **Not searchable**: 429 and a bot check. A web search limited to codeberg.org was used instead |
| Google Scholar | **Not searchable**: redirect to a Google sync page, not followed. OpenAlex and three general web searches were used instead; they are not equivalent |
| European Patent Register, https://register.epo.org/application?number=EP15168488 | **Not readable**: 403 |
| Reddit | Not searched in this pass |
