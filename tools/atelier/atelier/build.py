"""Build STEP and 3MF from a bundle and check that every geometry agrees with the parameters.

This checks geometry consistency only. It says nothing about the physical part or about any slicer.
"""

import json
import math
import shutil
import tempfile
from dataclasses import dataclass
from pathlib import Path

import numpy as np
from build123d import import_step

from atelier import sandbox
from atelier.allowlist import validate
from atelier.bundle import Bundle, BundleRefused, load, read_json
from atelier.geometry import CHORD_TOL_MM, Point
from atelier.meshes import Mesh, MeshError, read_3mf, read_3mf_package, read_stl

TITLE = "geometry consistency, not verification of the part"
GEOMETRY_TITLE = "Metrologie geometry: " + TITLE
REPORT = "consistency.json"

SCRIPT_PARAMETER_TOL_MM = 1e-6
"""The script carries six decimals, export.json nine."""
EXPECTED_PARAMETER_TOL_MM = 0.0015
BREP_BBOX_TOL_MM = 0.001
BREP_VOLUME_TOL = 1e-6
MESH_BBOX_TOL_MM = 0.01
MESH_VOLUME_TOL = 0.002


@dataclass(frozen=True)
class Expected:
    parameters: dict[str, float]
    solid: list[Point]
    empty: list[Point]


def read_expected(path: Path) -> Expected:
    data = read_json(Path(path).read_bytes(), "expected file")
    try:
        parameters = {name: _finite(value) for name, value in data["parameters"].items()}
        solid, empty = ([_point(p) for p in data[key]] for key in ("solid", "empty"))
        if not parameters:
            raise ValueError
    except (KeyError, TypeError, ValueError, AttributeError) as error:
        raise BundleRefused('expected file: need {"parameters": {name: mm}, "solid": [[x,y,z]], "empty": [...]}') from error
    return Expected(parameters, solid, empty)


def _finite(value) -> float:
    if type(value) not in (int, float) or not math.isfinite(value):
        raise ValueError
    return float(value)


def _point(value) -> Point:
    x, y, z = value
    return _finite(x), _finite(y), _finite(z)


class Checks:
    def __init__(self) -> None:
        self.results: list[dict] = []

    def add(self, subject: str, name: str, passed: bool, detail: str = "") -> bool:
        self.results.append({"subject": subject, "name": name, "passed": bool(passed), "detail": detail})
        return bool(passed)

    @property
    def passed(self) -> bool:
        return all(result["passed"] for result in self.results)


def _check_parameters(checks: Checks, bundle: Bundle, expected: Expected | None, in_script: dict[str, float]) -> None:
    in_script = dict(in_script)
    if "ey" not in bundle.parameters and in_script.get("ey") == in_script.get("ex"):
        in_script.pop("ey", None)
    wrong = sorted(
        name
        for name in in_script.keys() | bundle.parameters.keys()
        if name not in in_script
        or name not in bundle.parameters
        or abs(in_script[name] - bundle.parameters[name]) > SCRIPT_PARAMETER_TOL_MM
    )
    checks.add("parameters", "script matches export.json", not wrong, f"differs: {wrong}" if wrong else "")
    if expected is None:
        return
    wrong = [
        f"{name}: expected {value}, export.json {bundle.parameters.get(name, 'has none')}"
        for name, value in expected.parameters.items()
        if name not in bundle.parameters or abs(bundle.parameters[name] - value) > EXPECTED_PARAMETER_TOL_MM
    ]
    checks.add("parameters", "expected parameters", not wrong, "; ".join(wrong))


def _check_probes(checks: Checks, subject: str, name: str, contains, solid: list[Point], empty: list[Point]) -> None:
    wrong = [f"{p} should be solid" for p in solid if not contains(p)]
    wrong += [f"{p} should be empty" for p in empty if contains(p)]
    checks.add(subject, name, not wrong, "; ".join(wrong[:5]) if wrong else f"{len(solid)} solid, {len(empty)} empty")


def _check_shape(checks, subject, bundle, expected, lower, upper, volume, contains, bbox_tol, volume_tol) -> None:
    part = bundle.part
    error = float(max(np.abs(np.subtract(lower, part.lower)).max(), np.abs(np.subtract(upper, part.upper)).max()))
    checks.add(subject, "bounding box", error <= bbox_tol, f"largest corner error {error:.6f} mm, limit {bbox_tol}")
    relative = (volume - part.volume) / part.volume
    checks.add(subject, "volume", abs(relative) <= volume_tol, f"relative error {relative:.2e}, limit {volume_tol:.2e}")
    _check_probes(checks, subject, "feature probes", contains, part.solid, part.empty)
    if expected is not None:
        _check_probes(checks, subject, "expected probes", contains, expected.solid, expected.empty)


def _check_brep(checks: Checks, bundle: Bundle, expected: Expected | None, step: Path) -> None:
    shape = import_step(step)
    solids = shape.solids()
    if not checks.add("brep", "one valid solid", len(solids) == 1 and solids[0].is_valid, f"{len(solids)} solid(s)"):
        return
    solid = solids[0]
    box = solid.bounding_box()
    _check_shape(checks, "brep", bundle, expected, tuple(box.min), tuple(box.max), solid.volume,
                 lambda point: solid.is_inside(point), BREP_BBOX_TOL_MM, BREP_VOLUME_TOL)


def _mesh_volume_tolerance(bundle: Bundle) -> float:
    """0.2 %, widened for a cylinder so thin that the chord tolerance alone takes more (area deficit 4c / 3r)."""
    if bundle.template_id != "cylinder":
        return MESH_VOLUME_TOL
    return max(MESH_VOLUME_TOL, 1.05 * 4 * CHORD_TOL_MM / (3 * bundle.part.radius))


def _check_mesh(checks: Checks, subject: str, bundle: Bundle, expected: Expected | None, mesh: Mesh, manifold: bool) -> None:
    checks.add(subject, "manifold and oriented", manifold)
    lower, upper = mesh.bounds()
    _check_shape(checks, subject, bundle, expected, lower, upper, mesh.volume(), mesh.contains,
                 MESH_BBOX_TOL_MM, _mesh_volume_tolerance(bundle))


def _check_stl(checks: Checks, subject: str, bundle: Bundle, expected: Expected | None, data: bytes) -> None:
    try:
        mesh = read_stl(data)
    except MeshError as error:
        checks.add(subject, "readable", False, str(error))
        return
    checks.add(subject, "readable", True)
    _check_mesh(checks, subject, bundle, expected, mesh, mesh.is_manifold_and_oriented())


def _check_3mf(checks: Checks, subject: str, bundle: Bundle, expected: Expected | None, data: bytes) -> None:
    try:
        unit = read_3mf_package(data)
    except MeshError as error:
        checks.add(subject, "package", False, str(error))
        return
    checks.add(subject, "package", True)
    checks.add(subject, "unit", unit == "millimeter", f"unit {unit!r}")
    try:
        mesh, manifold = read_3mf(data)
    except MeshError as error:
        checks.add(subject, "readable", False, str(error))
        return
    checks.add(subject, "readable", True)
    _check_mesh(checks, subject, bundle, expected, mesh, manifold)


def _provenance(bundle: Bundle) -> dict[str, tuple[str, str]]:
    """Metadata key -> (label, text), written into the STEP header and the 3MF."""
    placeholder = "no"
    if bundle.placeholder:
        placeholder = "yes: " + (", ".join(bundle.placeholder_parameters) or "readings only, no model parameter")
    sources = ", ".join(bundle.reading_sources) or "not recorded"
    instruments = ", ".join(bundle.instruments) or "none recorded"
    return {
        "exportId": ("export id", bundle.export_id),
        "placeholderUncertainty": ("placeholder uncertainty", placeholder),
        "assumed": ("assumed", "; ".join(bundle.assumed) or "none listed"),
        "dataOrigin": ("data origin", f"reading sources {sources}; instruments {instruments}"),
    }


def _export(bundle: Bundle, out: Path, timeout: float) -> tuple[str, Path, Path]:
    """Run the script in the sandbox and put the STEP and 3MF files into `out`."""
    radius = bundle.part.radius
    job = {
        "title": GEOMETRY_TITLE,
        "timestamp": bundle.created_wall,
        "provenance": _provenance(bundle),
        "linearDeflection": CHORD_TOL_MM,
        # The angle at which a chord of the largest circle sags by the chord tolerance.
        "angularDeflection": min(0.1, 2 * math.acos(1 - min(CHORD_TOL_MM / radius, 1))) if radius else 0.1,
    }
    with tempfile.TemporaryDirectory(prefix="atelier-") as directory:
        work = Path(directory)
        (work / "job.json").write_text(json.dumps(job))
        (work / "script.py").write_text(bundle.script, encoding="utf-8")
        used = sandbox.run([str(sandbox.PACKAGE_ROOT / "atelier" / "runner.py")], work, timeout)
        step, mesh = out / f"{bundle.stem}.step", out / f"{bundle.stem}.3mf"
        for source, target in ((work / "part.step", step), (work / "part.3mf", mesh)):
            if source.is_symlink() or not source.is_file():
                raise sandbox.SandboxFailed(f"the script produced no {source.name}")
            shutil.copyfile(source, target)
    return used, step, mesh


def _remove_earlier_outputs(out: Path) -> None:
    """Delete what a previous run listed in its report, so that a refused run leaves nothing that looks current."""
    report = out / REPORT
    if not report.is_file():
        return
    try:
        names = json.loads(report.read_text())["outputs"]
        for name in names:
            if Path(name).name == name and name.endswith((".step", ".3mf")):
                (out / name).unlink(missing_ok=True)
    except (ValueError, KeyError, TypeError):
        pass
    report.unlink()


def build(bundle_directory: Path, out: Path, expected_path: Path | None, timeout: float) -> dict:
    """Write STEP, 3MF and consistency.json into `out` and return the report. Raises when the input is refused."""
    bundle_directory, out = Path(bundle_directory).resolve(), Path(out).resolve()
    if out.is_relative_to(bundle_directory):
        raise BundleRefused("--out must not be inside the bundle")
    out.mkdir(parents=True, exist_ok=True)
    _remove_earlier_outputs(out)

    bundle = load(bundle_directory)
    expected = read_expected(expected_path) if expected_path else None
    _, in_script = validate(bundle.script)  # refuse before anything runs; the child checks again
    used, step, mesh = _export(bundle, out, timeout)

    checks = Checks()
    _check_parameters(checks, bundle, expected, in_script)
    _check_brep(checks, bundle, expected, step)
    _check_stl(checks, "device_stl", bundle, expected, bundle.files[f"{bundle.stem}.stl"])
    _check_3mf(checks, "device_3mf", bundle, expected, bundle.files[f"{bundle.stem}.3mf"])
    _check_3mf(checks, "atelier_3mf", bundle, expected, mesh.read_bytes())

    report = {
        "title": TITLE,
        "passed": checks.passed,
        "exportId": bundle.export_id,
        "templateId": bundle.template_id,
        "placeholderUncertainty": bundle.placeholder,
        "placeholderParameters": bundle.placeholder_parameters,
        "assumed": bundle.assumed,
        "dataOrigin": {"readingSources": bundle.reading_sources, "instruments": bundle.instruments},
        "sandbox": used,
        "outputs": [step.name, mesh.name],
        "notChecked": ["the physical part", "behaviour in any slicer"],
        "checks": checks.results,
    }
    (out / REPORT).write_text(json.dumps(report, indent=2) + "\n")
    return report
