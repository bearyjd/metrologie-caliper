"""Run a bundle's OpenSCAD and CadQuery scripts and check each solid against the parameters of export.json.

Meant for bundles `:banc:fixtures` has just generated from the repository's fixtures, as CI does: unlike the build123d
script, these scripts are not compared with an accepted grammar before they run. Each still runs in the bwrap sandbox
of `sandbox`, and OpenSCAD runs as a separate process. A script makes geometry in one worker (`scripts_runner`) and a
second one that runs no script measures it (`scripts_verify`), so a script cannot report on itself. This checks
geometry consistency only, not the physical part.

`python -m atelier.scripts <bundle>... [--expected-dir DIR]`, with the CadQuery environment of
`requirements-cadquery.txt` and `openscad` installed. Exit code 0: every script agrees; 1: a check failed; 2: refused.
"""

import argparse
import json
import math
import sys
from pathlib import Path

from atelier.build import GEOMETRY_LIMIT_BYTES, _results, _worker, read_expected
from atelier.bundle import Bundle, BundleRefused, load
from atelier.checks import Checks, check_expected_parameters
from atelier.files import UnsafeFile
from atelier.geometry import CHORD_TOL_MM, Part
from atelier.sandbox import SandboxFailed

SCAD_SUFFIX = ".scad"
CADQUERY_SUFFIX = "_cadquery.py"
CASE_SCAD_SUFFIX = "_phone_case" + SCAD_SUFFIX
SCRIPTED_TEMPLATES = frozenset({"rect_plate_4_holes", "rect_block", "cylinder"})
"""The templates that have OpenSCAD and CadQuery writers (`Scripts`, export module)."""
CASE_SEGMENTS = 64
"""`$fn` of the OpenSCAD phone case."""
EXACT_VOLUME_TOL = 1e-6
"""Relative: CadQuery keeps exact surfaces."""
STL_VOLUME_TOL = 1e-5
"""Relative: the single-precision coordinates of a binary STL."""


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
        return x * y - (4 - CASE_SEGMENTS / 2 * math.sin(2 * math.pi / CASE_SEGMENTS)) * radius**2

    volume = (
        rounded(*outer, corner + fit + wall) * height
        - rounded(*cavity, corner + fit) * depth
        - rounded(cavity[0] - 2 * lip, cavity[1] - 2 * lip, max(0.01, corner + fit - lip)) * (lip_t + 0.01)
    )
    return (*outer, height), volume


def mesh_volume_tolerance(part: Part) -> float:
    """How far the volume of a mesh of `part` may be from the exact one: its circles are polygons, and one that stays
    within the chord tolerance c of a circle of radius r changes its area by at most 4 pi r c / 3."""
    radii = [part.radius] if part.shape == "cylinder" else [r for _, _, r in part.bores]
    deficit = sum(4 * math.pi * r * CHORD_TOL_MM / 3 for r in radii) * part.upper[2] / part.volume
    return deficit + STL_VOLUME_TOL


def mesh_outline(part: Part) -> dict:
    """Where seen from above a vertex of a mesh of `part` may be: on one of these circles, or on a corner of a box.
    The volume alone would let a circle that is too wide make up for a polygon that is too coarse."""
    circles = [(0, 0, part.radius)] if part.shape == "cylinder" else part.bores
    return {"circles": circles, "corners": part.shape == "box"}


def _wanted(bundle: Bundle, script: str, expected: dict | None) -> dict:
    """What the solid of one script has to be."""
    outline = None
    if script.endswith(CASE_SCAD_SUFFIX):
        case = bundle.case
        if case is None or case.opening_count:
            raise BundleRefused(f"{script}: only a phone case without openings can be checked")
        upper, volume = case_amounts({n: bundle.parameters[n] for n in ("L", "W", "H")} | case.constants)
        lower, probes, tolerance = (0, 0, 0), {}, STL_VOLUME_TOL
        expected = expected and expected["case"]
    else:
        part = bundle.part
        lower, upper, volume = part.lower, part.upper, part.volume
        probes = {"feature probes": [part.solid, part.empty]}
        mesh = script.endswith(SCAD_SUFFIX)
        tolerance = mesh_volume_tolerance(part) if mesh else EXACT_VOLUME_TOL
        outline = mesh_outline(part) if mesh else None
    if expected:
        probes["expected probes"] = [expected["solid"], expected["empty"]]
    return {"script": script, "lower": lower, "upper": upper, "volume": volume, "volumeTolerance": tolerance,
            "outline": outline, "probes": probes}


def check(directory: Path, expected_path: Path | None = None, timeout: float = 300,
          allow_unsandboxed: bool = False) -> list[dict]:
    """The checks of every OpenSCAD and CadQuery script of one bundle, and of those that should be there."""
    bundle = load(directory)
    expected = read_expected(expected_path) if expected_path else None
    present = sorted(name for name in bundle.files if name.endswith((SCAD_SUFFIX, CADQUERY_SUFFIX)))
    needed = set()
    if bundle.template_id in SCRIPTED_TEMPLATES:
        needed = {bundle.stem + SCAD_SUFFIX, bundle.stem + CADQUERY_SUFFIX}
        # The expected file asks for a case even when the bundle no longer holds one.
        if bundle.case is not None or (expected and expected["case"]):
            needed.add(bundle.stem + CASE_SCAD_SUFFIX)
    checks = Checks()
    for name in sorted(needed - set(present)):
        checks.add(name, "listed in the bundle", False, "the template or the expected file asks for this script")
    if expected:
        check_expected_parameters(checks, bundle.parameters, expected["parameters"])
    for script in present:
        job = {"job.json": json.dumps(_wanted(bundle, script, expected)).encode()}
        try:
            _, made = _worker("scripts_runner", job | {script: bundle.files[script]}, {"geometry": GEOMETRY_LIMIT_BYTES},
                              timeout, allow_unsandboxed)
            _, verified = _worker("scripts_verify", job | made, {"checks.json": 1024**2}, timeout, allow_unsandboxed)
            checks.results += _results(verified["checks.json"])
        except SandboxFailed as error:
            checks.add(script, "runs", False, str(error))
    return checks.results


def _one_line(text: str) -> str:
    """Script output reaches the CI log: it must not start a line or hold a GitHub workflow command."""
    return " ".join(text.split()).replace("##[", "## [")


def missing_bundles(bundles: list[Path], expected_dir: Path) -> list[str]:
    """The fixtures of `expected_dir` that no bundle directory stands for."""
    fixtures = {path.name.removesuffix(suffix)
                for suffix in (".job.json", ".expected.json") for path in expected_dir.glob("*" + suffix)}
    return sorted(fixtures - {directory.name for directory in bundles})


def main(arguments: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="atelier.scripts", description=__doc__)
    parser.add_argument("bundles", type=Path, nargs="+")
    parser.add_argument("--expected-dir", type=Path, help="holds <bundle directory name>.expected.json")
    parser.add_argument("--allow-unsandboxed", action="store_true", help="run without bwrap when it is not usable")
    options = parser.parse_args(arguments)

    missing = options.expected_dir and missing_bundles(options.bundles, options.expected_dir)
    if missing:
        print(f"atelier.scripts: no bundle for the fixtures: {', '.join(missing)}", file=sys.stderr)
        return 1
    ran, failed = set(), False
    for directory in options.bundles:
        expected = options.expected_dir and options.expected_dir / f"{directory.name}.expected.json"
        try:
            checks = check(directory, expected, allow_unsandboxed=options.allow_unsandboxed)
        except (BundleRefused, UnsafeFile, OSError) as error:
            print(_one_line(f"atelier.scripts: {directory.name}: refused: {error}"), file=sys.stderr)
            return 2
        for result in checks:
            state = "ok" if result["passed"] else "FAILED"
            print(_one_line(f"{state} {directory.name}/{result['subject']}: {result['name']}: {result['detail']}"))
            failed |= not result["passed"]
            if result["name"] == "volume":
                ran.add(result["subject"].endswith(SCAD_SUFFIX))
    if ran != {True, False}:
        print("atelier.scripts: no OpenSCAD or no CadQuery script was run", file=sys.stderr)
        return 1
    return int(failed)


if __name__ == "__main__":
    sys.exit(main())
