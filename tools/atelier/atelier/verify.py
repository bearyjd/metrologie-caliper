"""Worker process: check every geometry against the parameters. Started by `atelier.sandbox`.

All native parsing (lib3mf, OpenCascade) and all geometry work happens here. Reads `job.json`, `script.py`,
`device.stl`, `device.3mf`, `part.step` and `part.3mf` (and, for a phone case, `case.py`, `device_case.stl`,
`device_case.3mf` when the bundle holds them, `case.step` and `case.3mf`; for a fit coupon, `coupon.py`,
`device_coupon.stl` when the bundle holds it, `coupon.step` and `coupon.3mf`) from the current directory; writes
`checks.json`.
"""

import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import numpy as np  # noqa: E402
from build123d import import_step  # noqa: E402

from atelier.allowlist import ScriptRefused, validate, validate_case, validate_coupon  # noqa: E402
from atelier.case import CaseVerifier, named_probes  # noqa: E402
from atelier.checks import Checks, check_amount, check_probes  # noqa: E402
from atelier.coupon import coupon_probes  # noqa: E402
from atelier.geometry import CHORD_TOL_MM, Part, Point, as_scripted, part_for  # noqa: E402
from atelier.meshes import Mesh, MeshError, read_3mf, read_3mf_package, read_stl  # noqa: E402
from atelier.surfaces import (  # noqa: E402
    bore_corners_outside,
    bracket_corners_missing,
    step_corners_missing,
    step_corners_outside,
    triangles_across_steps,
    triangles_into_the_notch,
    triangles_off_the_bracket,
    triangles_off_the_part,
    triangles_off_the_slot,
    vertices_off_the_bore,
    vertices_off_the_bracket,
    vertices_off_the_steps,
)

SCRIPT_PARAMETER_TOL_MM = 1e-6
"""The script carries six decimals, export.json nine."""
EXPECTED_PARAMETER_TOL_MM = 0.0015
BREP_BBOX_TOL_MM = 0.001
BREP_RELATIVE_TOL = 1e-6
MESH_BBOX_TOL_MM = 0.01
MESH_RELATIVE_TOL = 0.002
MESH_WIDEST_RELATIVE_TOL = 0.5
"""A thin wall widens the mesh tolerance, but never so far that a mesh of nothing, or one inside out, would pass."""


def _check_parameters(checks: Checks, parameters: dict, expected: dict | None, in_script: dict) -> bool:
    """Returns whether the script matches export.json."""
    if "ey" not in parameters and in_script.get("ey") == in_script.get("ex"):
        in_script.pop("ey", None)
    wrong = sorted(
        name
        for name in in_script.keys() | parameters.keys()
        if name not in in_script or name not in parameters or abs(in_script[name] - parameters[name]) > SCRIPT_PARAMETER_TOL_MM
    )
    checks.add("parameters", "script matches export.json", not wrong, f"differs: {wrong}" if wrong else "")
    matches = not wrong
    if expected is None:
        return matches
    wrong = [
        f"{name}: expected {value}, export.json {parameters.get(name, 'has none')}"
        for name, value in expected["parameters"].items()
        if name not in parameters or abs(parameters[name] - value) > EXPECTED_PARAMETER_TOL_MM
    ]
    checks.add("parameters", "expected parameters", not wrong, "; ".join(wrong))
    return matches


class Verifier:
    def __init__(self, checks: Checks, part: Part, expected: dict | None) -> None:
        self.checks, self.part, self.expected = checks, part, expected

    def shape(self, subject, lower, upper, volume, area, contains, bbox_tol, volume_tol, area_tol) -> None:
        part = self.part
        error = float(max(np.abs(np.subtract(lower, part.lower)).max(), np.abs(np.subtract(upper, part.upper)).max()))
        self.checks.add(subject, "bounding box", error <= bbox_tol, f"largest corner error {error:.6f} mm, limit {bbox_tol}")
        check_amount(self.checks, subject, "volume", volume, part.volume, volume_tol)
        check_amount(self.checks, subject, "surface area", area, part.area, area_tol)
        check_probes(self.checks, subject, "feature probes", contains, part.solid, part.empty)
        if self.expected is not None:
            check_probes(self.checks, subject, "expected probes", contains, self.expected["solid"], self.expected["empty"])

    def brep(self, step: Path) -> None:
        solids = import_step(step).solids()
        if not self.checks.add("brep", "one valid solid", len(solids) == 1 and solids[0].is_valid, f"{len(solids)} solid(s)"):
            return
        solid = solids[0]
        box = solid.bounding_box()
        self.shape("brep", tuple(box.min), tuple(box.max), solid.volume, solid.area,
                   lambda point: solid.is_inside(point), BREP_BBOX_TOL_MM, BREP_RELATIVE_TOL, BREP_RELATIVE_TOL)

    def mesh_tolerances(self) -> tuple[float, float]:
        """For volume and surface area: 0.2 %, widened for a cylinder so thin that the chord tolerance alone takes more
        (area deficit 4c / 3r), for a bored cylinder whose wall is so thin that its polygons alone take more, and for a
        hole grid whose holes are so small or leave so little plate that theirs do."""
        if self.part.shape != "cylinder" or self.part.bore:
            deficits = (self.part.chord_deficit, self.part.area_deficit)
        else:
            deficits = (4 * CHORD_TOL_MM / (3 * self.part.radius),) * 2
        volume, area = (min(MESH_WIDEST_RELATIVE_TOL, max(MESH_RELATIVE_TOL, 1.05 * deficit)) for deficit in deficits)
        return volume, area

    def mesh(self, subject: str, mesh: Mesh, manifold: bool) -> None:
        self.checks.add(subject, "manifold and oriented", manifold)
        # Every template is one solid without a cavity: a second shell can hide from the surface and volume checks.
        self.checks.add(subject, "one connected surface", mesh.is_one_shell())
        # A globally reversed winding is still manifold, and the winding number of a probe does not see its sign.
        self.checks.add(subject, "wound outwards", mesh.volume() > 0)
        off = triangles_off_the_part(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
        self.checks.add(subject, "surface on the template", off == 0, f"{off} of {len(mesh.triangles)} triangles on no face")
        if self.part.slot:
            off = triangles_off_the_slot(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
            self.checks.add(subject, "surface within the thinnest feature", off == 0, f"{off} triangles off it")
        if self.part.bore:
            off = vertices_off_the_bore(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
            self.checks.add(subject, "vertices on the walls and levels", off == 0, f"{off} vertices off them")
            crossed = bore_corners_outside(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
            self.checks.add(subject, "walls apart", crossed == 0, f"{crossed} corners of the bore outside the outer wall")
        if self.part.steps:
            off = vertices_off_the_steps(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
            self.checks.add(subject, "vertices on the corner circles", off == 0, f"{off} vertices off them")
            across = triangles_across_steps(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
            self.checks.add(subject, "every triangle on one face", across == 0, f"{across} triangles across two faces")
            missing = step_corners_missing(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
            self.checks.add(subject, "every step and shoulder", missing == 0, f"{missing} corner circles without a vertex")
            crossed = step_corners_outside(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
            self.checks.add(subject, "walls apart", crossed == 0, f"{crossed} corners of a step outside the wider wall")
        if self.part.legs:
            off = triangles_off_the_bracket(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
            self.checks.add(subject, "surface within the thinnest feature", off == 0, f"{off} triangles off it")
            off = vertices_off_the_bracket(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
            self.checks.add(subject, "vertices on the corners", off == 0, f"{off} vertices off them")
            missing = bracket_corners_missing(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
            self.checks.add(subject, "every corner", missing == 0, f"{missing} corners without a vertex")
            into = triangles_into_the_notch(self.part, mesh.vertices, mesh.triangles, MESH_BBOX_TOL_MM)
            self.checks.add(subject, "inner corner clear", into == 0, f"{into} triangles reach between the legs")
        lower, upper = mesh.bounds()
        self.shape(subject, lower, upper, mesh.volume(), mesh.area(), mesh.contains, MESH_BBOX_TOL_MM, *self.mesh_tolerances())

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


def _check_case(checks: Checks, case: dict, expected: dict | None) -> None:
    """The phone case: the script against export.json, then every geometry against the script's solid."""
    try:
        _, values, cuts = validate_case(Path("case.py").read_text(encoding="utf-8"))
    except ScriptRefused as error:
        raise SystemExit(f"case script refused: {error}") from error
    wanted = case["parameters"] | case["constants"]
    wrong = sorted(
        name
        for name in values.keys() | wanted.keys()
        if name not in values or name not in wanted or abs(values[name] - wanted[name]) > SCRIPT_PARAMETER_TOL_MM
    )
    if len(cuts) != case["openingCount"]:
        wrong.append(f"openings ({len(cuts)} cut, {case['openingCount']} stated)")
    checks.add("case_parameters", "script matches export.json", not wrong, f"differs: {wrong}" if wrong else "")
    if wrong:
        return
    verifier = CaseVerifier(checks, "case", *named_probes(values, cuts), expected, MESH_BBOX_TOL_MM)
    reference = Path("case.3mf").read_bytes()
    verifier.brep(Path("case.step"), reference)
    # Present only when the bundle holds them; `bundle.load` decides which may be absent.
    if Path("device_case.stl").exists():
        verifier.stl("case_device_stl", Path("device_case.stl").read_bytes())
    if Path("device_case.3mf").exists():
        verifier.three_mf("case_device_3mf", Path("device_case.3mf").read_bytes(), device=True)
    verifier.three_mf("case_atelier_3mf", reference, device=False)


def _check_coupon(checks: Checks, coupon: dict, expected: dict | None) -> None:
    """The fit coupon, checked like the case: its script against export.json, then the geometries against its solids."""
    try:
        _, values, fits = validate_coupon(Path("coupon.py").read_text(encoding="utf-8"))
    except ScriptRefused as error:
        raise SystemExit(f"coupon script refused: {error}") from error
    wanted, stated = coupon["values"], coupon["fits"]
    wrong = sorted(
        name
        for name in values.keys() | wanted.keys()
        if name not in values or name not in wanted or abs(values[name] - wanted[name]) > SCRIPT_PARAMETER_TOL_MM
    )
    if len(fits) != len(stated) or any(abs(a - b) > SCRIPT_PARAMETER_TOL_MM for a, b in zip(fits, stated)):
        wrong.append(f"clearances {fits}, stated {stated}")
    checks.add("coupon_parameters", "script matches export.json", not wrong, f"differs: {wrong}" if wrong else "")
    if wrong:
        return
    verifier = CaseVerifier(checks, "coupon", *coupon_probes(values, fits), expected, MESH_BBOX_TOL_MM, len(fits))
    reference = Path("coupon.3mf").read_bytes()
    verifier.brep(Path("coupon.step"), reference)
    if Path("device_coupon.stl").exists():
        verifier.stl("coupon_device_stl", Path("device_coupon.stl").read_bytes())
    verifier.three_mf("coupon_atelier_3mf", reference, device=False)


def main() -> None:
    job = json.loads(Path("job.json").read_text())
    try:
        _, in_script = validate(Path("script.py").read_text(encoding="utf-8"))
    except ScriptRefused as error:
        raise SystemExit(f"script refused: {error}") from error
    checks = Checks()
    matches = _check_parameters(checks, job["parameters"], job["expected"], in_script)
    part = part_for(job["templateId"], job["parameters"], job["grid"])
    Verifier(checks, as_scripted(part, in_script) if matches else part, job["expected"]).brep(Path("part.step"))
    verifier = Verifier(checks, part, job["expected"])
    verifier.stl("device_stl", Path("device.stl").read_bytes())
    verifier.three_mf("device_3mf", Path("device.3mf").read_bytes())
    verifier.three_mf("atelier_3mf", Path("part.3mf").read_bytes())
    expected_case = job["expected"] and job["expected"].get("case")
    if job["case"] is not None:
        _check_case(checks, job["case"], expected_case)
    elif expected_case is not None:
        checks.add("case_parameters", "the bundle holds a phone case", False, "a case was expected")
    expected_coupon = job["expected"] and job["expected"].get("coupon")
    if job["coupon"] is not None:
        _check_coupon(checks, job["coupon"], expected_coupon)
    elif expected_coupon is not None:
        checks.add("coupon_parameters", "the bundle holds a fit coupon", False, "a coupon was expected")
    Path("checks.json").write_text(json.dumps(checks.results))


if __name__ == "__main__":
    main()
