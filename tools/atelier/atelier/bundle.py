"""Load and check an export bundle (`export.json`, format metrologie-export v1) without executing anything.

The hashes detect corruption, not tampering: whoever can change a file can change `export.json` too.
"""

import hashlib
import json
import math
import os
import re
from dataclasses import dataclass
from pathlib import Path

from atelier.files import UnsafeFile, open_directory, read_regular
from atelier.geometry import PLATE_GRID, Part, part_for

# The STL and 3MF of a phone-sized case are each tens of megabytes (about 110 MB for the 3MF of a large one); the
# other files of a bundle are small.
MAX_FILE_BYTES = 160 * 1024**2
MAX_BUNDLE_BYTES = 256 * 1024**2
MAX_FILES = 32
MAX_HEADER_BYTES = 1024**2
MAX_SCRIPT_BYTES = 16 * 1024
# A 6 by 6 hole grid from a guided session is about 25 KiB; only that template may have the larger script.
MAX_GRID_SCRIPT_BYTES = 64 * 1024
SCRIPT_SUFFIX = "_build123d.py"
CASE_SCRIPT_SUFFIX = "_phone_case" + SCRIPT_SUFFIX
COUPON_SCRIPT_SUFFIX = "_fit_coupon" + SCRIPT_SUFFIX
MAX_COUPON_SCRIPT_BYTES = 32 * 1024
CASE_CONSTANTS = frozenset({"fit", "wall", "lip", "lip_t", "corner", "cut_margin"})


class BundleRefused(Exception):
    pass


@dataclass(frozen=True)
class Case:
    constants: dict[str, float]
    """Every number of the case script apart from L, W and H."""
    estimated: frozenset[str]
    """Those of them that were estimated from a photo; the rest are ASSUMED."""
    openings: str
    opening_count: int
    mesh_omitted: str | None
    """Why the export holds no on-device case mesh, when it says it left it out."""
    profile: dict | None = None
    """The fit profile that set fit, wall and lip: printer, material, fitMm, wallMm, lipMm."""


@dataclass(frozen=True)
class Coupon:
    fits: list[float]
    """Clearance of each piece in millimetres per side, in the order of the pieces."""
    straight: float
    gap: float
    hole: float
    mesh_omitted: str | None


@dataclass(frozen=True)
class Bundle:
    export_id: str
    created_wall: str
    template_id: str
    stem: str
    parameters: dict[str, float]
    grid: tuple[int, int] | None
    """Holes along x and y of a hole grid plate, None for every other template."""
    part: Part
    files: dict[str, bytes]
    placeholder: bool
    placeholder_parameters: list[str]
    assumed: list[str]
    instruments: list[str]
    reading_sources: list[str]
    case: Case | None
    coupon: Coupon | None
    synthetic: bool
    """The readings are simulated (I-14); every file made from the bundle says so."""


def read_json(data: bytes, what: str):
    """Strict JSON: no duplicate keys, no NaN or Infinity."""

    def unique(pairs):
        if len({k for k, _ in pairs}) != len(pairs):
            raise BundleRefused(f"{what}: duplicate key")
        return dict(pairs)

    def constant(name):
        raise BundleRefused(f"{what}: {name} is not a number")

    try:
        return json.loads(data.decode("utf-8"), object_pairs_hook=unique, parse_constant=constant)
    except (ValueError, RecursionError) as error:
        raise BundleRefused(f"{what}: not valid JSON") from error


def _field(container: object, name: str, kind: type, where: str = "export.json"):
    value = container.get(name) if isinstance(container, dict) else None
    if type(value) is not kind:
        raise BundleRefused(f"{where}: {name} is missing or not a {kind.__name__}")
    return value


def _strings(container: object, name: str) -> list[str]:
    values = _field(container, name, list)
    if not all(isinstance(v, str) for v in values):
        raise BundleRefused(f"export.json: {name} must hold strings")
    return values


def _millimetres(parameter: object, name: str) -> float:
    value = parameter.get(name) if isinstance(parameter, dict) else None
    if type(value) not in (int, float) or not math.isfinite(value) or value <= 0:
        raise BundleRefused(f"export.json: parameter {name} must be a positive number of millimetres")
    return float(value)


def _parameters(model: dict) -> tuple[dict[str, float], list[str]]:
    values: dict[str, float] = {}
    assumed = []
    for parameter in _field(model, "parameters", list):
        name = _field(parameter, "name", str)
        if name in values:
            raise BundleRefused(f"export.json: parameter {name} listed twice")
        values[name] = _millimetres(parameter, "valueMm")
        _millimetres(parameter, "sigmaMm")
        if parameter.get("valueClass") == "ASSUMED":
            assumed.append(f"{name} is an ASSUMED value")
    return values, assumed


def _grid(model: dict) -> tuple[int, int]:
    """nx and ny, each written as the choice and who made it, for example "3 (CONFIRMED_BY_USER)"."""
    discrete = _field(model, "discrete", dict)
    sizes = []
    for name in ("nx", "ny"):
        value = discrete.get(name)
        match = re.fullmatch(r"([1-6])( \([A-Z_]+\))?", value) if isinstance(value, str) else None
        if match is None:
            raise BundleRefused(f"export.json: hole grid size {name} is missing or out of range")
        sizes.append(int(match.group(1)))
    return tuple(sizes)


def _case(header: dict) -> Case:
    constants: dict[str, float] = {}
    for entry in _field(header, "assumed", list):
        name = _field(entry, "name", str)
        value = entry.get("value")
        if name not in CASE_CONSTANTS or name in constants or _field(entry, "unit", str) != "mm":
            raise BundleRefused(f"export.json: unexpected assumed constant {name!r}")
        # Only the clearance may be negative: an interference.
        if type(value) not in (int, float) or not math.isfinite(value) or (value < 0 and name != "fit"):
            raise BundleRefused(f"export.json: assumed constant {name} must be a number of millimetres")
        constants[name] = float(value)
    case = _field(header, "phoneCase", dict)
    estimated = frozenset()
    if "corner" not in constants:
        radius = case.get("cornerRadiusMm")
        if case.get("cornerRadiusClass") != "ESTIMATED" or type(radius) not in (int, float) or not math.isfinite(radius) or radius < 0:
            raise BundleRefused("export.json: phoneCase has no usable corner radius")
        constants["corner"] = float(radius)
        estimated = frozenset({"corner"})
    if not {"fit", "wall", "lip", "lip_t"} <= constants.keys():
        raise BundleRefused("export.json: assumed lacks a constant of the phone case")
    omitted = _field(case, "meshOmitted", str) if "meshOmitted" in case else None
    profile = _profile(header, constants) if "fitProfile" in header else None
    return Case(constants, estimated, _field(case, "openings", str), _field(case, "openingCount", int), omitted, profile)


def _number(container: object, name: str, where: str) -> float:
    value = container.get(name) if isinstance(container, dict) else None
    if type(value) not in (int, float) or not math.isfinite(value):
        raise BundleRefused(f"export.json: {where} {name} must be a number")
    return float(value)


def _profile(header: dict, constants: dict) -> dict:
    record = _field(header, "fitProfile", dict)
    profile: dict = {name: _field(record, name, str) for name in ("printer", "material")}
    for name, constant in (("fitMm", "fit"), ("wallMm", "wall"), ("lipMm", "lip")):
        profile[name] = _number(record, name, "fitProfile")
        if profile[name] != constants[constant]:
            raise BundleRefused(f"export.json: fitProfile {name} differs from the assumed constant {constant}")
    return profile


def _coupon(header: dict, files: dict, stem: str, case: Case | None) -> Coupon | None:
    """What export.json says about the fit coupon, which must agree with the files it lists."""
    script, mesh = stem + COUPON_SCRIPT_SUFFIX, stem + "_fit_coupon.stl"
    record = _field(header, "fitCoupon", dict) if "fitCoupon" in header else None
    if record is None or "omitted" in record:
        if {script, mesh} & files.keys():
            raise BundleRefused("export.json: fit coupon files are listed but no coupon is described")
        return None
    if case is None or script not in files:
        raise BundleRefused("export.json: a fit coupon needs its script and the phone case")
    fits = []
    for piece in _field(record, "pieces", list):
        if _number(piece, "holes", "fitCoupon piece") != len(fits) + 1:
            raise BundleRefused("export.json: the pieces of the fit coupon are not numbered in order")
        fits.append(_number(piece, "fitMm", "fitCoupon piece"))
    omitted = _field(record, "meshOmitted", str) if "meshOmitted" in record else None
    if (mesh in files) is (omitted is not None):
        raise BundleRefused(f"export.json: {mesh} must be listed, or stated as left out, and not both")
    sizes = (_number(record, name, "fitCoupon") for name in ("straightMm", "gapMm", "holeDiameterMm"))
    return Coupon(fits, *sizes, omitted)


def _files(root: int, header: dict, max_script_bytes: int) -> dict[str, bytes]:
    files: dict[str, bytes] = {}
    entries = _field(header, "files", list)
    if len(entries) > MAX_FILES:
        raise BundleRefused(f"export.json: too many files (limit {MAX_FILES})")
    remaining = MAX_BUNDLE_BYTES
    for entry in entries:
        path = entry.get("path") if isinstance(entry, dict) else None
        script = isinstance(path, str) and path.endswith(SCRIPT_SUFFIX)
        coupon = script and path.endswith(COUPON_SCRIPT_SUFFIX)
        limit = MAX_COUPON_SCRIPT_BYTES if coupon else max_script_bytes if script else MAX_FILE_BYTES
        data = read_regular(root, path, min(remaining, limit))
        remaining -= len(data)
        if path in files:
            raise BundleRefused(f"export.json: {path} listed twice")
        if len(data) != _field(entry, "size", int) or hashlib.sha256(data).hexdigest() != _field(entry, "sha256", str):
            raise BundleRefused(f"{path}: size or SHA-256 differs from export.json (corrupted bundle)")
        files[path] = data
    return files


def _reading_sources(files: dict[str, bytes]) -> list[str]:
    if "readings.json" not in files:
        return []
    readings = _field(read_json(files["readings.json"], "readings.json"), "measurements", list, "readings.json")
    return sorted({_field(reading, "source", str, "readings.json") for reading in readings})


def load(directory: Path) -> Bundle:
    """Read the bundle below one held directory, following no link and within the size limits."""
    try:
        root = open_directory(Path(directory).resolve())
        try:
            return _load(root)
        finally:
            os.close(root)
    except (UnsafeFile, OSError, OverflowError) as error:  # OverflowError: a number too large for the arithmetic
        raise BundleRefused(str(error)) from error


def _load(root: int) -> Bundle:
    header = read_json(read_regular(root, "export.json", MAX_HEADER_BYTES), "export.json")
    if not isinstance(header, dict) or header.get("format") != "metrologie-export":
        raise BundleRefused("export.json: format is not metrologie-export")
    if _field(header, "formatVersion", int) != 1:
        raise BundleRefused(f"export.json: unknown formatVersion {header['formatVersion']}")
    export_id = _field(header, "exportId", str)
    if not re.fullmatch(r"[A-Za-z0-9_-]+", export_id):
        raise BundleRefused("export.json: exportId has unexpected characters")

    model = _field(header, "model", dict)
    template_id = _field(model, "templateId", str)
    parameters, assumed_values = _parameters(model)
    grid = _grid(model) if template_id == PLATE_GRID else None
    try:
        part = part_for(template_id, parameters, grid)
    except ValueError as error:
        raise BundleRefused(f"export.json: {error}") from error

    files = _files(root, header, MAX_GRID_SCRIPT_BYTES if grid else MAX_SCRIPT_BYTES)
    scripts = [path for path in files
               if path.endswith(SCRIPT_SUFFIX) and "/" not in path
               and not path.endswith((CASE_SCRIPT_SUFFIX, COUPON_SCRIPT_SUFFIX))]
    if len(scripts) != 1:
        raise BundleRefused(f"the bundle must list exactly one *{SCRIPT_SUFFIX}")
    stem = scripts[0].removesuffix(SCRIPT_SUFFIX)
    case = _case(header) if stem + CASE_SCRIPT_SUFFIX in files else None
    needed_files = [stem + ".stl", stem + ".3mf"]
    if case is not None:
        if not {"L", "W", "H"} <= parameters.keys():
            raise BundleRefused("export.json: a phone case needs L, W and H")
        # The case 3MF is an export option and may be absent; the case STL may only be absent when the export says so.
        meshes = {stem + "_phone_case.stl", stem + "_phone_case.3mf"}
        if case.mesh_omitted is None:
            needed_files.append(stem + "_phone_case.stl")
        elif meshes & files.keys():
            raise BundleRefused("export.json: the case mesh is stated as left out but listed")
    for needed in needed_files:
        if needed not in files:
            raise BundleRefused(f"the bundle does not list {needed}")

    coupon = _coupon(header, files, stem, case)

    return Bundle(
        export_id=export_id,
        created_wall=_field(header, "createdWall", str),
        template_id=template_id,
        stem=stem,
        parameters=parameters,
        grid=grid,
        part=part,
        files=files,
        placeholder=_field(header, "placeholderUncertainty", bool),
        placeholder_parameters=_strings(header, "placeholderParameters"),
        assumed=_strings(model, "assumptions") + part.assumed + assumed_values,
        instruments=_strings(header, "instruments"),
        reading_sources=(sources := _reading_sources(files)),
        case=case,
        coupon=coupon,
        synthetic=("synthetic" in header and _field(header, "synthetic", bool)) or "SIMULATED" in sources,
    )
