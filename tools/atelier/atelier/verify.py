"""Worker process: check every geometry against the parameters. Started by `atelier.sandbox`.

All native parsing (lib3mf, OpenCascade) and all geometry work happens here. Reads `job.json`, `script.py`,
`device.stl`, `device.3mf`, `part.step` and `part.3mf` from the current directory; writes `checks.json`.
"""

import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import numpy as np  # noqa: E402
from build123d import import_step  # noqa: E402

from atelier.allowlist import ScriptRefused, validate  # noqa: E402
from atelier.geometry import CHORD_TOL_MM, Part, Point, part_for  # noqa: E402
from atelier.meshes import Mesh, MeshError, read_3mf, read_3mf_package, read_stl  # noqa: E402
from atelier.surfaces import triangles_off_the_part  # noqa: E402

SCRIPT_PARAMETER_TOL_MM = 1e-6
"""The script carries six decimals, export.json nine."""
EXPECTED_PARAMETER_TOL_MM = 0.0015
BREP_BBOX_TOL_MM = 0.001
BREP_RELATIVE_TOL = 1e-6
MESH_BBOX_TOL_MM = 0.01
MESH_RELATIVE_TOL = 0.002


class Checks:
    def __init__(self) -> None:
        self.results: list[dict] = []

    def add(self, subject: str, name: str, passed: bool, detail: str = "") -> bool:
        self.results.append({"subject": subject, "name": name, "passed": bool(passed), "detail": detail})
        return bool(passed)


def _check_parameters(checks: Checks, parameters: dict, expected: dict | None, in_script: dict) -> None:
    if "ey" not in parameters and in_script.get("ey") == in_script.get("ex"):
        in_script.pop("ey", None)
    wrong = sorted(
        name
        for name in in_script.keys() | parameters.keys()
        if name not in in_script or name not in parameters or abs(in_script[name] - parameters[name]) > SCRIPT_PARAMETER_TOL_MM
    )
    checks.add("parameters", "script matches export.json", not wrong, f"differs: {wrong}" if wrong else "")
    if expected is None:
        return
    wrong = [
        f"{name}: expected {value}, export.json {parameters.get(name, 'has none')}"
        for name, value in expected["parameters"].items()
        if name not in parameters or abs(parameters[name] - value) > EXPECTED_PARAMETER_TOL_MM
    ]
    checks.add("parameters", "expected parameters", not wrong, "; ".join(wrong))


def _check_probes(checks: Checks, subject: str, name: str, contains, solid: list[Point], empty: list[Point]) -> None:
    wrong = [f"{p} should be solid" for p in solid if not contains(p)]
    wrong += [f"{p} should be empty" for p in empty if contains(p)]
    checks.add(subject, name, not wrong, "; ".join(wrong[:5]) if wrong else f"{len(solid)} solid, {len(empty)} empty")


def _check_amount(checks: Checks, subject: str, name: str, value: float, wanted: float, tolerance: float) -> None:
    relative = (value - wanted) / wanted
    checks.add(subject, name, abs(relative) <= tolerance, f"relative error {relative:.2e}, limit {tolerance:.2e}")


class Verifier:
    def __init__(self, checks: Checks, part: Part, expected: dict | None) -> None:
        self.checks, self.part, self.expected = checks, part, expected

    def shape(self, subject, lower, upper, volume, area, contains, bbox_tol, relative_tol) -> None:
        part = self.part
        error = float(max(np.abs(np.subtract(lower, part.lower)).max(), np.abs(np.subtract(upper, part.upper)).max()))
        self.checks.add(subject, "bounding box", error <= bbox_tol, f"largest corner error {error:.6f} mm, limit {bbox_tol}")
        _check_amount(self.checks, subject, "volume", volume, part.volume, relative_tol)
        _check_amount(self.checks, subject, "surface area", area, part.area, relative_tol)
        _check_probes(self.checks, subject, "feature probes", contains, part.solid, part.empty)
        if self.expected is not None:
            _check_probes(self.checks, subject, "expected probes", contains, self.expected["solid"], self.expected["empty"])

    def brep(self, step: Path) -> None:
        solids = import_step(step).solids()
        if not self.checks.add("brep", "one valid solid", len(solids) == 1 and solids[0].is_valid, f"{len(solids)} solid(s)"):
            return
        solid = solids[0]
        box = solid.bounding_box()
        self.shape("brep", tuple(box.min), tuple(box.max), solid.volume, solid.area,
                   lambda point: solid.is_inside(point), BREP_BBOX_TOL_MM, BREP_RELATIVE_TOL)

    def mesh_tolerance(self) -> float:
        """0.2 %, widened for a cylinder so thin that the chord tolerance alone takes more (area deficit 4c / 3r)."""
        if self.part.shape != "cylinder":
            return MESH_RELATIVE_TOL
        return max(MESH_RELATIVE_TOL, 1.05 * 4 * CHORD_TOL_MM / (3 * self.part.radius))

    def mesh(self, subject: str, mesh: Mesh, manifold: bool) -> None:
        self.checks.add(subject, "manifold and oriented", manifold)
        off = triangles_off_the_part(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
        self.checks.add(subject, "surface on the template", off == 0, f"{off} of {len(mesh.triangles)} triangles on no face")
        lower, upper = mesh.bounds()
        self.shape(subject, lower, upper, mesh.volume(), mesh.area(), mesh.contains, MESH_BBOX_TOL_MM, self.mesh_tolerance())

    def stl(self, subject: str, data: bytes) -> None:
        try:
            mesh = read_stl(data)
        except MeshError as error:
            self.checks.add(subject, "readable", False, str(error))
            return
        self.checks.add(subject, "readable", True)
        self.mesh(subject, mesh, mesh.is_manifold_and_oriented())

    def three_mf(self, subject: str, data: bytes) -> None:
        try:
            unit = read_3mf_package(data)
        except MeshError as error:
            self.checks.add(subject, "package", False, str(error))
            return
        self.checks.add(subject, "package", True)
        self.checks.add(subject, "unit", unit == "millimeter", f"unit {unit!r}")
        try:
            mesh, manifold = read_3mf(data)
        except MeshError as error:
            self.checks.add(subject, "readable", False, str(error))
            return
        self.checks.add(subject, "readable", True)
        self.mesh(subject, mesh, manifold)


def main() -> None:
    job = json.loads(Path("job.json").read_text())
    try:
        _, in_script = validate(Path("script.py").read_text(encoding="utf-8"))
    except ScriptRefused as error:
        raise SystemExit(f"script refused: {error}") from error
    checks = Checks()
    _check_parameters(checks, job["parameters"], job["expected"], in_script)
    verifier = Verifier(checks, part_for(job["templateId"], job["parameters"]), job["expected"])
    verifier.brep(Path("part.step"))
    verifier.stl("device_stl", Path("device.stl").read_bytes())
    verifier.three_mf("device_3mf", Path("device.3mf").read_bytes())
    verifier.three_mf("atelier_3mf", Path("part.3mf").read_bytes())
    Path("checks.json").write_text(json.dumps(checks.results))


if __name__ == "__main__":
    main()
