"""`python -m atelier build <bundle> --out <dir>` and `python -m atelier envoi --host <host> <file.gcode>`.

Exit code 0: consistent, or uploaded; 1: a check failed, or the server did not confirm; 2: refused.
"""

import argparse
import sys
from pathlib import Path

from atelier import envoi
from atelier.build import TITLE, build
from atelier.bundle import BundleRefused
from atelier.files import UnsafeFile
from atelier.sandbox import SandboxFailed


def main(arguments: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="atelier", description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    command = commands.add_parser("build", help="write STEP, 3MF and consistency.json from an export bundle")
    command.add_argument("bundle", type=Path)
    command.add_argument("--out", type=Path, required=True)
    command.add_argument("--expected", type=Path, help="hand-derived parameters and probe points")
    command.add_argument("--timeout", type=float, default=120, help="seconds allowed for each worker (default 120)")
    command.add_argument(
        "--allow-unsandboxed", action="store_true",
        help="run without bwrap when it is not usable; only for bundles you trust",
    )
    command = commands.add_parser(
        "envoi", help="upload a sliced G-code file to Moonraker without starting a print",
        description=f"Upload a G-code file you sliced; a person starts the print at the printer. An API key is read "
        f"from {envoi.KEY_VARIABLE} only. Plain HTTP: use it on a network you trust.",
    )
    command.add_argument("file", type=Path)
    command.add_argument("--host", required=True, help="the printer's host name or IP address")
    command.add_argument("--port", type=int, default=envoi.DEFAULT_PORT, help="Moonraker port (default %(default)s)")
    command.add_argument(
        "--timeout", type=float, default=envoi.DEFAULT_TIMEOUT_S,
        help="seconds the connection may stay silent (default %(default)s)",
    )
    options = parser.parse_args(arguments)

    if options.command == "envoi":
        return _envoi(options)
    try:
        report = build(options.bundle, options.out, options.expected, options.timeout, options.allow_unsandboxed)
    except (BundleRefused, SandboxFailed, UnsafeFile, OSError) as error:
        print(f"atelier: refused: {error}", file=sys.stderr)
        return 2
    if report["sandbox"] == "none":
        print("atelier: warning: bwrap is not usable here; the workers ran without a sandbox", file=sys.stderr)
    for check in report["checks"]:
        if not check["passed"]:
            print(f"atelier: FAILED {check['subject']}: {check['name']}: {check['detail']}", file=sys.stderr)
    print(f"{report['exportId']}: {'consistent' if report['passed'] else 'NOT consistent'} ({TITLE})")
    return 0 if report["passed"] else 1


def _envoi(options) -> int:
    try:
        stored = envoi.send(options.host, options.port, options.file, options.timeout)
    except (envoi.Refused, UnsafeFile, OSError) as error:
        print(f"atelier: refused: {error}", file=sys.stderr)
        return 2
    except envoi.Failed as error:
        print(f"atelier: envoi failed: {error}", file=sys.stderr)
        return 1
    print(
        f"uploaded gcodes/{stored} to {options.host}; the server reports that nothing was started or queued. "
        "Check the file at the printer and start it there."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
