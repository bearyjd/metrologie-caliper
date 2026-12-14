# ADR-0017: Desktop upload of sliced G-code to Moonraker, never starting a print

Date: 2026-12-14. Related: ADR-0005, ADR-0009, ADR-0014, [ARCHITECTURE-PIPELINE.md](../ARCHITECTURE-PIPELINE.md), [prp/m9-envoi.md](../prp/m9-envoi.md). Sources: [moonraker-2026-12-14.md](../sources/moonraker-2026-12-14.md).

## Status

Proposed. Part of the 2026-12-14 build (roadmap M9); the owner has not accepted it. Gate H4 (check the printer's authorisation settings) is open.

## Context

- There is no path from the project to the printer. The `foss` flavour has no network code or `INTERNET` permission (AGENTS.md), so the phone cannot be that path.
- The project has no slicer. A person slices the exported 3MF or STL and gets a G-code file.
- Moonraker accepts `POST /server/files/upload` (multipart `file`, optional `root`, `path`, `checksum`, `print`). It starts or queues a print only when `print` is the string `true` (VERIFIED in the server source, upstream and Snapmaker's fork, at the commits in the source record).
- Snapmaker's published fork trusts private-range clients without a key and serves plain HTTP (VERIFIED in the file). That the U1's shipping firmware uses it unchanged is PLAUSIBLE.

## Decision

1. `python -m atelier envoi --host <h> [--port 7125] <file>.gcode`, in `tools/atelier`, run on a computer. No app module gets network code.
2. **One request.** `POST /server/files/upload` with exactly `root=gcodes`, `print=false`, `checksum` (SHA-256) and `file`. There is no option to print, and no code for any other endpoint: no start, no queue, no list, no delete. A person starts the print at the printer.
3. **Input.** Only a `.gcode` file that the user sliced: a regular file (not a link), plain ASCII name, no NUL byte, at least one `G` or `M` command line, at most 512 MiB. These checks catch a wrong file; they do not show that the G-code is safe to run.
4. **Content in the name.** The stored name is `<name>-<first 12 hex of the SHA-256>.gcode`, so two different local files get different names (up to a collision of that 48-bit prefix). The upload has no create-only condition: a file under that name that was changed on the printer, or put there by another client, is overwritten.
5. **API key** only from the environment variable `MOONRAKER_API_KEY`, sent as `X-Api-Key`; optional, because a trusted client needs none. There is no command-line option and no config file. The key is not written anywhere. When a key is set, no text from the server is printed, only the status code and the kind of error, because an echoed key can be encoded beyond recognition.
6. **Direct connection.** No redirects are followed and proxy variables are ignored, so the key goes only to the host named.
7. **Answer checked.** Success means status 201 with `print_started` and `print_queued` both `false`. A 201 answer shorter than its announced length does not count. Anything else exits non-zero and says to check the printer.
8. **Relation to ADR-0009.** This is not the companion: it listens on nothing, pairs with nothing and the phone is not involved. ADR-0009's "no plain HTTP" rule concerns the companion's own service; `envoi` is a client of the printer's existing one. ADR-0009 is unchanged.
9. **Tests** use a fake server on the loopback address that accepts only that method, path, header set and field set, and records anything else as a failure. No test contacts a printer.

## Alternatives considered

| Alternative | Why not |
|---|---|
| Upload from the phone | Needs `INTERNET` in `foss`, and the phone has no slicer. |
| Slice in the tool (Orca CLI), then upload | No slicer is installed or verified; no profile may be invented. |
| Start the print too (`print=true` or Snapmaker's WebSocket method) | A heated machine must not be started by a tool that cannot see it. |
| Look up the name first and refuse if it exists | A second request and a second endpoint; a content-derived name does the job. |
| HTTPS | The printer's published configuration serves HTTP; not researched further. |

## Consequences

Positive: a file reaches the printer without a USB stick, and `envoi` asks for nothing to move or heat. What the printer then does is unverified.

Negative: the connection is plain HTTP, so the key and the file are readable by others on that network. Someone on the path can also change the request, including `print=false` into `print=true`, and forge the success answer; the checksum travels in the same request and covers only the file bytes. "Never starts a print" describes what `envoi` asks for, not what reaches the printer. Use it only on a network you trust. Where the printer trusts the whole LAN, anyone on it can already print, whatever this tool does (check this: H4). Uploading the same file again replaces whatever the printer holds under that name. The whole file is held in memory.

## Open questions / unverified

- Never run against a U1 or any Moonraker server: DEMONSTRATED only against the fake server.
- What the U1's shipping firmware runs, its authorisation defaults, and whether its cloud component reports a new file anywhere (the fork registers a file-list notification) are unverified.
- A server can be configured or modified to act on an upload by itself; the answer check reports only what the server says.

## Recommendations

Before first use: do H4, then upload one file with the printer in sight and confirm that nothing starts.
