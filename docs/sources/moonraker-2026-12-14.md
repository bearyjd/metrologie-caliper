# Sources: Moonraker file upload (M9)

Accessed 2026-12-14. Shallow clones outside the repository, read only, nothing executed, no code copied.

| Repository | Commit | Licence file | Read |
|---|---|---|---|
| https://github.com/Arksine/moonraker | `73e8d797660c157ba5740820bef4238c5537e731` | GPL-3.0 | `docs/external_api/file_manager.md` (File upload), `docs/external_api/authorization.md`, `moonraker/components/application.py` (`FileUploadHandler`), `moonraker/components/file_manager/file_manager.py` |
| https://github.com/Snapmaker/u1-moonraker | `ed7b3752a9a938c87ee086f3b7b21a9352a2a0c9` | GPL-3.0 | `lava/moonraker.conf`, the same two Python files, `moonraker/components/authorization.py`, `moonraker/components/snapmakercloud.py` |

Found (VERIFIED in these files, not on a printer):

- Form fields read by the server: `root`, `print`, `path`, `checksum`, `file`. A print is started or queued only if `print` equals `true`.
- A checksum mismatch gives 422; a file that is loaded for printing gives 403; success gives 201 with `item`, `print_started`, `print_queued`, `action` (not wrapped in `result`).
- An API key is sent in the `X-Api-Key` header.
- `lava/moonraker.conf`: port 7125, all interfaces, private ranges and `192.0.0.0/8` trusted.

## Recommendations

Re-read these files against the firmware version on the owner's printer before first use.

## Open questions / unverified

Which commit, if either, the printer's firmware is built from.
