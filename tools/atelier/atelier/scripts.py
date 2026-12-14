"""Run a bundle's OpenSCAD and CadQuery scripts and check each solid against the parameters of export.json.

Meant for bundles `:banc:fixtures` has just generated from the repository's fixtures, as CI does: unlike the build123d
script, these scripts are not compared with an accepted grammar before they run. Each still runs in the bwrap sandbox
of `sandbox`, and OpenSCAD runs as a separate process. This checks geometry consistency only, not the physical part.

`python -m atelier.scripts <bundle>... [--expected-dir DIR]`, with the CadQuery environment of
`requirements-cadquery.txt` and `openscad` installed. Exit code 0: every script agrees; 1: a check failed; 2: refused.
"""

import argparse
import json
import math
import sys
from pathlib import Path

from atelier.build import _results, _worker, read_expected
from atelier.bundle import Bundle, BundleRefused, load
from atelier.files import UnsafeFile
from atelier.sandbox import SandboxFailed

SCAD_SUFFIX = ".scad"
CADQUERY_SUFFIX = "_cadquery.py"
CASE_SCAD_SUFFIX = "_phone_case" + SCAD_SUFFIX
SCRIPTED_TEMPLATES = frozenset({"rect_plate_4_holes", "rect_block", "cylinder"})
"""The templates that have OpenSCAD and CadQuery writers (`Scripts`, export module)."""


def case_amounts(values: dict[str, float]) -> tuple[tuple[float, float, float], float]:
    """Outer size and volume of a phone case without openings: the outer rounded box minus the pocket and the screen
    opening, which starts 0.01 below the pocket floor and continues above the pocket through the rim."""
    fit, wall, lip, lip_t, corner = (values[n] for n in ("fit", "wall", "lip", "lip_t", "corner"))
    cavity = (values["L"] + 2 * fit, values["W"] + 2 * fit)
    outer = (cavity[0] + 2 * wall, cavity[1] + 2 * wall)
    depth = values["H"] + 2 * fit
    height = wall + depth + lip_t

    def rounded(x: float, y: float, radius: float) -> float:
        radius = max(0.01, min(radius, min(x, y) / 2 - 0.01))
        return x * y - (4 - math.pi) * radius**2

    volume = (
        rounded(*outer, corner + fit + wall) * height
        - rounded(*cavity, corner + fit) * depth
        - rounded(cavity[0] - 2 * lip, cavity[1] - 2 * lip, max(0.01, corner + fit - lip)) * (lip_t + 0.01)
    )
    return (*outer, height), volume


def _wanted(bundle: Bundle, script: str, expected: dict | None) -> dict:
    """What the solid of one script has to be."""
    if script.endswith(CASE_SCAD_SUFFIX):
        case = bundle.case
        if case is None or case.opening_count:
            raise BundleRefused(f"{script}: only a phone case without openings can be checked")
        upper, volume = case_amounts({n: bundle.parameters[n] for n in ("L", "W", "H")} | case.constants)
        lower, probes = (0, 0, 0), {}
        expected = expected and expected["case"]
    else:
        part = bundle.part
        lower, upper, volume = part.lower, part.upper, part.volume
        probes = {"feature probes": [part.solid, part.empty]}
    if expected:
        probes["expected probes"] = [expected["solid"], expected["empty"]]
    return {"script": script, "lower": lower, "upper": upper, "volume": volume, "probes": probes}


def check(directory: Path, expected_path: Path | None = None, timeout: float = 300,
          allow_unsandboxed: bool = False) -> list[dict]:
    """The checks of every OpenSCAD and CadQuery script of one bundle, and of those that should be there."""
    bundle = load(directory)
    expected = read_expected(expected_path) if expected_path else None
    present = sorted(name for name in bundle.files if name.endswith((SCAD_SUFFIX, CADQUERY_SUFFIX)))
    needed = set()
    if bundle.template_id in SCRIPTED_TEMPLATES:
        needed = {bundle.stem + SCAD_SUFFIX, bundle.stem + CADQUERY_SUFFIX}
        if bundle.case is not None:
            needed.add(bundle.stem + CASE_SCAD_SUFFIX)
    checks = [
        {"subject": name, "name": "listed in the bundle", "passed": False, "detail": "the template has this script"}
        for name in sorted(needed - set(present))
    ]
    for script in present:
        inputs = {"job.json": json.dumps(_wanted(bundle, script, expected)).encode(), script: bundle.files[script]}
        try:
            _, produced = _worker("scripts_worker", inputs, {"checks.json": 1024**2}, timeout, allow_unsandboxed)
            checks += _results(produced["checks.json"])
        except SandboxFailed as error:
            checks.append({"subject": script, "name": "runs", "passed": False, "detail": str(error)})
    return checks


def main(arguments: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="atelier.scripts", description=__doc__)
    parser.add_argument("bundles", type=Path, nargs="+")
    parser.add_argument("--expected-dir", type=Path, help="holds <bundle directory name>.expected.json")
    parser.add_argument("--allow-unsandboxed", action="store_true", help="run without bwrap when it is not usable")
    options = parser.parse_args(arguments)

    ran, failed = set(), False
    for directory in options.bundles:
        expected = options.expected_dir and options.expected_dir / f"{directory.name}.expected.json"
        try:
            checks = check(directory, expected, allow_unsandboxed=options.allow_unsandboxed)
        except (BundleRefused, UnsafeFile, OSError) as error:
            print(f"atelier.scripts: {directory.name}: refused: {error}", file=sys.stderr)
            return 2
        for result in checks:
            state = "ok" if result["passed"] else "FAILED"
            print(f"{state} {directory.name}/{result['subject']}: {result['name']}: {result['detail']}")
            failed |= not result["passed"]
            if result["name"] == "volume":
                ran.add(result["subject"].endswith(SCAD_SUFFIX))
    if ran != {True, False}:
        print("atelier.scripts: no OpenSCAD or no CadQuery script was run", file=sys.stderr)
        return 1
    return int(failed)


if __name__ == "__main__":
    sys.exit(main())
