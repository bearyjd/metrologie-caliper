"""Build STEP and 3MF from a bundle and report whether every geometry agrees with the parameters.

This process parses only JSON. The script runs in one sandboxed worker (`runner`), and the geometry it and the
device produced is parsed and checked in a second one (`verify`). Geometry is published only when every check
passes. This checks geometry consistency only: it says nothing about the physical part or about any slicer.
"""

import json
import math
import os
import tempfile
from pathlib import Path

from atelier import sandbox
from atelier.bundle import CASE_SCRIPT_SUFFIX, COUPON_SCRIPT_SUFFIX, SCRIPT_SUFFIX, Bundle, BundleRefused, load, read_json
from atelier.files import UnsafeFile, open_directory, read_regular, remove, replace_file
from atelier.geometry import CHORD_TOL_MM

TITLE = "geometry consistency, not verification of the part"
GEOMETRY_TITLE = "Metrologie geometry: " + TITLE
REPORT = "consistency.json"
_GEOMETRY_LIMIT_BYTES = 64 * 1024**2
_REPORT_LIMIT_BYTES = 1024**2


def read_expected(path: Path) -> dict:
    with open(path, "rb") as stream:
        content = stream.read(_REPORT_LIMIT_BYTES + 1)
    if len(content) > _REPORT_LIMIT_BYTES:
        raise BundleRefused("expected file: too large")
    data = read_json(content, "expected file")
    try:
        parameters = {name: _finite(value) for name, value in data["parameters"].items()}
        solid, empty = _probes(data)
        case, coupon = (
            dict(zip(("solid", "empty"), _probes(data[key]))) if key in data else None for key in ("case", "coupon")
        )
        if not parameters:
            raise ValueError
    except (KeyError, TypeError, ValueError, AttributeError) as error:
        raise BundleRefused('expected file: need {"parameters": {name: mm}, "solid": [[x,y,z]], "empty": [...]}') from error
    return {"parameters": parameters, "solid": solid, "empty": empty, "case": case, "coupon": coupon}


def _probes(data) -> tuple[list, list]:
    return tuple([_point(p) for p in data[key]] for key in ("solid", "empty"))


def _finite(value) -> float:
    if type(value) not in (int, float) or not math.isfinite(value):
        raise ValueError
    return float(value)


def _point(value) -> list[float]:
    x, y, z = value
    return [_finite(x), _finite(y), _finite(z)]


def _provenance(bundle: Bundle) -> dict[str, tuple[str, str]]:
    """Metadata key -> (label, text), written into the STEP header and the 3MF."""
    placeholder = "no"
    if bundle.placeholder:
        placeholder = "yes: " + (", ".join(bundle.placeholder_parameters) or "readings only, no model parameter")
    sources = ", ".join(bundle.reading_sources) or "not recorded"
    instruments = ", ".join(bundle.instruments) or "none recorded"
    return {
        **({"synthetic": ("data label", "SYNTHETIC: made from simulated readings")} if bundle.synthetic else {}),
        "exportId": ("export id", bundle.export_id),
        "placeholderUncertainty": ("placeholder uncertainty", placeholder),
        "assumed": ("assumed", "; ".join(bundle.assumed) or "none listed"),
        "dataOrigin": ("data origin", f"reading sources {sources}; instruments {instruments}"),
    }


def _title(bundle: Bundle) -> str:
    return ("SYNTHETIC " if bundle.synthetic else "") + GEOMETRY_TITLE


def _with_constants(bundle: Bundle, constants: dict[str, float]) -> dict:
    """The bundle's provenance with the design constants of a case or coupon added to what is assumed."""
    described = [
        f"{name} = {value:g} mm ({'ESTIMATED from a photo' if name in bundle.case.estimated else 'ASSUMED'})"
        for name, value in constants.items()
    ]
    provenance = _provenance(bundle)
    label, assumed = provenance["assumed"]
    provenance["assumed"] = (label, "; ".join([*([assumed] if bundle.assumed else []), *described]))
    return provenance


def _coupon_job(bundle: Bundle) -> dict | None:
    coupon = bundle.coupon
    if coupon is None:
        return None
    constants = {name: value for name, value in bundle.case.constants.items() if name not in ("fit", "cut_margin")}
    constants |= {"straight": coupon.straight, "gap": coupon.gap, "hole": coupon.hole}
    provenance = _with_constants(bundle, constants)
    provenance["fitCoupon"] = ("fit coupon", "; ".join(
        f"{number} hole(s): {fit:g} mm per side" for number, fit in enumerate(coupon.fits, start=1)
    ) + " (choices, not recommendations)")
    return {
        "values": {name: bundle.parameters[name] for name in ("W", "H")} | constants,
        "fits": coupon.fits,
        "title": _title(bundle) + " (fit coupon)",
        "provenance": provenance,
    }


def _case_job(bundle: Bundle) -> dict | None:
    case = bundle.case
    if case is None:
        return None
    provenance = _with_constants(bundle, case.constants)
    provenance["openings"] = ("openings", case.openings)
    if case.profile is not None:
        provenance["fitProfile"] = ("fit profile", "printer {printer}, material {material}".format(**case.profile))
    return {
        "parameters": {name: bundle.parameters[name] for name in ("L", "W", "H")},
        "constants": case.constants,
        "openingCount": case.opening_count,
        "title": _title(bundle) + " (phone case)",
        "provenance": provenance,
    }


def _case_not_checked(bundle: Bundle) -> list[str]:
    """The on-device case meshes that the bundle does not hold, so that a pass is not read as covering them."""
    if bundle.case is None:
        return []
    if bundle.case.mesh_omitted is not None:
        return [f"on-device case mesh: {bundle.case.mesh_omitted}"]
    return [] if f"{bundle.stem}_phone_case.3mf" in bundle.files else ["on-device case 3MF: not in the bundle"]


def _coupon_not_checked(bundle: Bundle) -> list[str]:
    omitted = bundle.coupon and bundle.coupon.mesh_omitted
    return [f"on-device fit coupon mesh: {omitted}"] if omitted else []


def _job(bundle: Bundle, expected: dict | None) -> dict:
    radius = bundle.part.radius
    deflection = CHORD_TOL_MM
    if bundle.part.bore:
        # The probes of a bored cylinder sit up to half a wall, or half the bore's radius, from a curved face, so the mesh
        # may not sag further than a quarter of either.
        deflection = min(deflection, (radius - bundle.part.bore[0]) / 4, bundle.part.bore[0] / 4)
    if bundle.part.steps:
        # The probes of a shaft sit up to half a shoulder, or a quarter of a diameter, from a curved face.
        radii = [step_radius for step_radius, _, _ in bundle.part.steps]
        shoulder = min(abs(a - b) for a, b in zip(radii, radii[1:]))
        deflection = min(deflection, shoulder / 4, min(radii) / 4)
    if bundle.part.slot:
        # The probes inside a narrow slot sit half a radius from its ends.
        deflection = min(deflection, radius / 4)
    return {
        "templateId": bundle.template_id,
        "parameters": bundle.parameters,
        "grid": bundle.grid,
        "expected": expected,
        "case": _case_job(bundle),
        "coupon": _coupon_job(bundle),
        "title": _title(bundle),
        "timestamp": bundle.created_wall,
        "provenance": _provenance(bundle),
        "linearDeflection": deflection,
        # The angle at which a chord of the largest circle sags by the chord tolerance.
        "angularDeflection": min(0.1, 2 * math.acos(1 - min(deflection / radius, 1))) if radius else 0.1,
    }


def _worker(module: str, inputs: dict[str, bytes], outputs: dict[str, int], timeout: float, allow_unsandboxed: bool):
    """Run a worker in a fresh directory holding `inputs`; return the sandbox used and the files named in `outputs`."""
    with tempfile.TemporaryDirectory(prefix="atelier-") as directory:
        work = Path(directory)
        for name, data in inputs.items():
            (work / name).write_bytes(data)
        script = str(sandbox.PACKAGE_ROOT / "atelier" / f"{module}.py")
        used = sandbox.run([script], work, timeout, allow_unsandboxed=allow_unsandboxed)
        held = open_directory(work)
        try:
            return used, {name: read_regular(held, name, limit) for name, limit in outputs.items()}
        except UnsafeFile as error:
            raise sandbox.SandboxFailed(f"the {module} worker left no usable output: {error}") from error
        finally:
            os.close(held)


def _results(data: bytes) -> list[dict]:
    results = read_json(data, "checks.json")
    fields = {"subject": str, "name": str, "passed": bool, "detail": str}
    if not (isinstance(results, list) and results and all(
        isinstance(r, dict) and {k: type(v) for k, v in r.items()} == fields for r in results
    )):
        raise sandbox.SandboxFailed("the verification worker returned a malformed report")
    return results


def _remove_earlier_outputs(out: int) -> None:
    """Delete what a previous run listed in its report, so that a refused run leaves nothing that looks current."""
    try:
        names = json.loads(read_regular(out, REPORT, _REPORT_LIMIT_BYTES))["outputs"]
        for name in names:
            if Path(name).name == name and name.endswith((".step", ".3mf")):
                remove(out, name)
    except (UnsafeFile, ValueError, KeyError, TypeError):
        pass  # no report of ours to go by
    remove(out, REPORT)


def build(bundle_directory: Path, out: Path, expected_path: Path | None, timeout: float, allow_unsandboxed: bool) -> dict:
    """Write consistency.json and, if it passed, STEP and 3MF into `out`. Raises when the input is refused."""
    bundle_directory, out = Path(bundle_directory).resolve(), Path(out).resolve()
    if out.is_relative_to(bundle_directory):
        raise BundleRefused("--out must not be inside the bundle")
    out.mkdir(parents=True, exist_ok=True)
    held = open_directory(out)
    try:
        _remove_earlier_outputs(held)
        return _build(load(bundle_directory), held, expected_path, timeout, allow_unsandboxed)
    finally:
        os.close(held)


def _build(bundle: Bundle, out: int, expected_path: Path | None, timeout: float, allow_unsandboxed: bool) -> dict:
    expected = read_expected(expected_path) if expected_path else None
    job = _job(bundle, expected)
    inputs = {"job.json": json.dumps(job).encode(), "script.py": bundle.files[bundle.stem + SCRIPT_SUFFIX]}
    geometry = {"part.step": _GEOMETRY_LIMIT_BYTES, "part.3mf": _GEOMETRY_LIMIT_BYTES}
    device = {"device.stl": bundle.files[f"{bundle.stem}.stl"], "device.3mf": bundle.files[f"{bundle.stem}.3mf"]}
    names = {"part.step": f"{bundle.stem}.step", "part.3mf": f"{bundle.stem}.3mf"}
    if bundle.case is not None:
        inputs["case.py"] = bundle.files[bundle.stem + CASE_SCRIPT_SUFFIX]
        geometry |= {"case.step": _GEOMETRY_LIMIT_BYTES, "case.3mf": _GEOMETRY_LIMIT_BYTES}
        for internal, suffix in (("device_case.stl", "_phone_case.stl"), ("device_case.3mf", "_phone_case.3mf")):
            if bundle.stem + suffix in bundle.files:
                device[internal] = bundle.files[bundle.stem + suffix]
        names |= {"case.step": f"{bundle.stem}_phone_case.step", "case.3mf": f"{bundle.stem}_phone_case.3mf"}
    if bundle.coupon is not None:
        inputs["coupon.py"] = bundle.files[bundle.stem + COUPON_SCRIPT_SUFFIX]
        geometry |= {"coupon.step": _GEOMETRY_LIMIT_BYTES, "coupon.3mf": _GEOMETRY_LIMIT_BYTES}
        if bundle.coupon.mesh_omitted is None:
            device["device_coupon.stl"] = bundle.files[f"{bundle.stem}_fit_coupon.stl"]
        names |= {"coupon.step": f"{bundle.stem}_fit_coupon.step", "coupon.3mf": f"{bundle.stem}_fit_coupon.3mf"}
    used, produced = _worker("runner", inputs, geometry, timeout, allow_unsandboxed)
    inputs |= produced | device
    _, verified = _worker("verify", inputs, {"checks.json": _REPORT_LIMIT_BYTES}, timeout, allow_unsandboxed)
    checks = _results(verified["checks.json"])

    passed = all(check["passed"] for check in checks)
    published = {name: produced[internal] for internal, name in names.items()} if passed else {}
    report = {
        "title": TITLE,
        "passed": passed,
        "exportId": bundle.export_id,
        "templateId": bundle.template_id,
        "synthetic": bundle.synthetic,
        "placeholderUncertainty": bundle.placeholder,
        "placeholderParameters": bundle.placeholder_parameters,
        "assumed": bundle.assumed,
        **({"phoneCase": {"assumedConstants": {n: v for n, v in bundle.case.constants.items() if n not in bundle.case.estimated},
                          "openings": bundle.case.openings}} if bundle.case else {}),
        **({"fitProfile": bundle.case.profile} if bundle.case and bundle.case.profile else {}),
        **({"fitCoupon": {"pieces": [{"holes": n, "fitMm": fit} for n, fit in enumerate(bundle.coupon.fits, start=1)]}}
           if bundle.coupon else {}),
        "dataOrigin": {"readingSources": bundle.reading_sources, "instruments": bundle.instruments},
        "sandbox": used,
        "outputs": list(published),
        "notChecked": ["the physical part", "behaviour in any slicer", *_case_not_checked(bundle), *_coupon_not_checked(bundle)],
        "checks": checks,
    }
    for name, data in published.items():
        replace_file(out, name, data)
    replace_file(out, REPORT, (json.dumps(report, indent=2) + "\n").encode())
    return report
