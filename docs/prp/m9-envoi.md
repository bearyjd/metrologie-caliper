# PRP M9: Desktop send

Status: 2026-12-14. Roadmap: [../ROADMAP.md](../ROADMAP.md).

## Problem
No path to the printer; the app may not use the network in foss.

## Approach
ADR first. Desktop-only upload of a sliced file to Moonraker with `print=false`; a person starts the print.

## Interfaces
`atelier envoi --host <h> file`.

## Test plan
Fake HTTP server; assert no start call.

## Risks
U1 LAN authorisation needs the owner's check (H4).

## Amendments after the plan review (2026-12-14; these override the text above)
- There is no slicing stage: `envoi` accepts only a G-code file the user sliced. Tests allow-list exact HTTP method, path and fields and fail on any other request. The API key comes from an environment variable and is never stored.
