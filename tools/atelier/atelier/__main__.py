"""`python -m atelier build <bundle> --out <dir>`. Exit code 0: consistent; 1: a check failed; 2: refused."""

import argparse
import sys
from pathlib import Path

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
    options = parser.parse_args(arguments)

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


if __name__ == "__main__":
    sys.exit(main())
