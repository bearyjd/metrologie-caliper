"""Worker process: check the solid that one OpenSCAD or CadQuery script made. Started by `atelier.sandbox`.

Reads `job.json` and the `geometry` that `scripts_runner` wrote from the current directory; writes `checks.json`.
"""

import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from atelier.checks import Checks, check_amount, check_probes  # noqa: E402

BBOX_TOL_MM = {"openscad": 0.01, "cadquery": 0.001}
VERTEX_TOL_MM = 1e-4
"""Above the rounding of a binary STL, far below the chord tolerance."""


def check_vertices(script: str, checks: Checks, vertices, job: dict) -> None:
    import numpy as np

    x, y = vertices[:, 0], vertices[:, 1]
    on = np.zeros(len(vertices), dtype=bool)
    for cx, cy, radius in job["outline"]["circles"]:
        on |= np.abs(np.hypot(x - cx, y - cy) - radius) <= VERTEX_TOL_MM
    if job["outline"]["corners"]:
        ends = [np.minimum(np.abs(v - job["lower"][k]), np.abs(v - job["upper"][k])) for k, v in enumerate((x, y))]
        on |= (ends[0] <= VERTEX_TOL_MM) & (ends[1] <= VERTEX_TOL_MM)
    checks.add(script, "vertices on the surfaces", on.all(), f"{np.count_nonzero(~on)} of {len(on)} off")


def openscad(script: str, checks: Checks, job: dict):
    """The solid as (lower, upper, volume, contains), from the STL that OpenSCAD exported."""
    from atelier.meshes import read_stl

    mesh = read_stl(Path("geometry").read_bytes())
    solid = mesh.is_manifold_and_oriented() and mesh.is_one_shell()
    checks.add(script, "one solid", solid, f"{len(mesh.triangles)} triangles")
    if job["outline"]:
        check_vertices(script, checks, mesh.vertices, job)
    return *mesh.bounds(), mesh.volume(), mesh.contains


def cadquery(script: str, checks: Checks, job: dict):
    """The same from the BREP of the solids that the script built."""
    from cadquery import Shape, Vector

    solids = Shape.importBrep("geometry").Solids()
    checks.add(script, "one solid", len(solids) == 1 and solids[0].isValid(), f"{len(solids)} solid(s)")
    box = solids[0].BoundingBox()
    return ((box.xmin, box.ymin, box.zmin), (box.xmax, box.ymax, box.zmax), solids[0].Volume(),
            lambda point: solids[0].isInside(Vector(*point)))


def main() -> None:
    job = json.loads(Path("job.json").read_text())
    script, checks = job["script"], Checks()
    tool = "openscad" if script.endswith(".scad") else "cadquery"
    lower, upper, volume, contains = {"openscad": openscad, "cadquery": cadquery}[tool](script, checks, job)
    error = max(abs(float(a) - b) for a, b in zip([*lower, *upper], [*job["lower"], *job["upper"]]))
    limit = BBOX_TOL_MM[tool]
    checks.add(script, "bounding box", error <= limit, f"largest corner error {error:.6f} mm, limit {limit}")
    check_amount(checks, script, "volume", float(volume), job["volume"], job["volumeTolerance"])
    for name, (solid, empty) in job["probes"].items():
        check_probes(checks, script, name, contains, solid, empty)
    Path("checks.json").write_text(json.dumps(checks.results))


if __name__ == "__main__":
    main()
