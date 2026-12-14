"""Worker process: run one OpenSCAD or CadQuery script and check its solid. Started by `atelier.sandbox`.

Reads `job.json` and the script it names from the current directory; writes `checks.json`.
"""

import json
import runpy
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from atelier.checks import Checks, check_amount, check_probes  # noqa: E402

BBOX_TOL_MM = {"openscad": 0.01, "cadquery": 0.001}
VOLUME_TOL = {"openscad": 0.002, "cadquery": 1e-6}
"""OpenSCAD makes a mesh whose circles are polygons; CadQuery keeps exact surfaces."""


def openscad(script: str, checks: Checks):
    """The solid as (lower, upper, volume, contains), from the STL that OpenSCAD exports."""
    from atelier.meshes import read_stl

    command = ["openscad", "--hardwarnings", "--export-format", "binstl", "-o", "out.stl", script]
    done = subprocess.run(command, capture_output=True)
    if done.returncode != 0:
        sys.exit(done.stderr.decode("utf-8", "replace")[-1500:])
    mesh = read_stl(Path("out.stl").read_bytes())
    solid = mesh.is_manifold_and_oriented() and mesh.is_one_shell()
    checks.add(script, "one solid", solid, f"{len(mesh.triangles)} triangles")
    return *mesh.bounds(), mesh.volume(), mesh.contains


def cadquery(script: str, checks: Checks):
    """The same from the `result` workplane that the script builds."""
    from cadquery import Vector

    solids = runpy.run_path(script)["result"].solids().vals()
    checks.add(script, "one solid", len(solids) == 1 and solids[0].isValid(), f"{len(solids)} solid(s)")
    box = solids[0].BoundingBox()
    return ((box.xmin, box.ymin, box.zmin), (box.xmax, box.ymax, box.zmax), solids[0].Volume(),
            lambda point: solids[0].isInside(Vector(*point)))


def main() -> None:
    job = json.loads(Path("job.json").read_text())
    script, checks = job["script"], Checks()
    tool = "openscad" if script.endswith(".scad") else "cadquery"
    lower, upper, volume, contains = {"openscad": openscad, "cadquery": cadquery}[tool](script, checks)
    error = max(abs(float(a) - b) for a, b in zip([*lower, *upper], [*job["lower"], *job["upper"]]))
    limit = BBOX_TOL_MM[tool]
    checks.add(script, "bounding box", error <= limit, f"largest corner error {error:.6f} mm, limit {limit}")
    check_amount(checks, script, "volume", float(volume), job["volume"], VOLUME_TOL[tool])
    for name, (solid, empty) in job["probes"].items():
        check_probes(checks, script, name, contains, solid, empty)
    Path("checks.json").write_text(json.dumps(checks.results))


if __name__ == "__main__":
    main()
