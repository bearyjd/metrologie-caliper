# Rules for Phase 0 research agents

Project root: /home/user/workspace/bearyjd/metrologie-caliper. Full brief: docs/PHASE0_BRIEF.md (read the sections named in your assignment, plus §1–3).
Today is 2026-12-06. Your training knowledge may be stale: use WebSearch / web-fetch for anything version-, date- or availability-dependent, and prefer primary sources (official docs, repo source, papers, datasheets).

## Evidence discipline
- Label every non-trivial claim: VERIFIED (primary source or code you inspected), DEMONSTRATED (working implementation/video/benchmark by others), PLAUSIBLE (reasoned, untested), HYPOTHESIS, FUTURE.
- Never trust a README's claims; open source, dependencies, commit dates, issues, releases. Record repo URL, commit hash inspected, license, last commit date, access date.
- If you cannot verify something or a tool/network is unavailable, say so in the doc. Do NOT invent findings, URLs, version numbers, or specs. "Not found" is a valid result.
- Challenge the brief's assumptions where evidence disagrees.

## Safety for cloned code
- Clone untrusted repos only with `git clone --depth 1` into /tmp/metrologie-research/<name>/ (separate empty dir each). Read only. Never run their scripts, installers, or build tools. Do not copy code into the project; note licenses.

## Output
- Write only the docs named in your assignment under /home/user/workspace/bearyjd/metrologie-caliper/docs/ (plus your sources file). Do not edit other docs or the brief.
- Sources: write docs/sources/<WS-id>.md as a table: URL | what it is | date accessed | used for | reliability. Every doc cites sources by URL inline or by number.
- Substantive content only: findings, comparisons, decisions, recommendations, risks, open questions. No filler to satisfy filenames. Use Mermaid diagrams where the brief asks and they add value.
- Each doc ends with "## Recommendations" and "## Open questions / unverified".
- Also write docs/workstreams/<WS-id>-summary.md: ≤60 lines — top findings, key recommendations, contradictions with the brief, things other workstreams must know, unresolved risks.
- Your final reply to the orchestrator: ≤15 lines (files written, 5 headline findings, blockers). The docs are the deliverable, not the reply.
