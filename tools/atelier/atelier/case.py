"""What the phone case is, derived from its parameters and constants, and how its geometries are compared.

The on-device mesh is naive surface nets over a distance field sampled every `STEP_MM`. A vertex of such a mesh is
a mean of points of the true surface inside one grid cell, and every part of the true surface lies in a cell that
has a vertex. So each surface is within one cell diagonal, STEP_MM * sqrt(3) = 0.52 mm, of the other. Flat faces
agree far better; the bound is what sharp edges may need.
"""

import math
from pathlib import Path

import numpy as np
from build123d import import_step
from scipy.spatial import cKDTree

from atelier.checks import Checks, check_amount, check_probes
from atelier.meshes import Mesh, MeshError, read_3mf, read_3mf_package, read_stl

STEP_MM = 0.3
"""`CaseMesh.build` (export module) samples at this step."""
SURFACE_LIMIT_MM = STEP_MM * math.sqrt(3)
SAMPLE_MM = 0.3
"""Longest edge of a sampling triangle; a surface point is then within 2/3 of it from a sample."""
OFFSET_MM = 0.4
"""Distance of a named probe from the face it tests: more than one sampling step."""
_MAX_SAMPLE_TRIANGLES = 16_000_000


def named_probes(values: dict, cuts: list) -> tuple[tuple, list[tuple[str, tuple, bool]]]:
    """The upper corner of the case and (location, point, is solid) for probes at its named places."""
    length, width, height = values["L"], values["W"], values["H"]
    fit, wall, lip, lip_t, corner = (values[n] for n in ("fit", "wall", "lip", "lip_t", "corner"))
    outer = (length + 2 * fit + 2 * wall, width + 2 * fit + 2 * wall, wall + height + 2 * fit + lip_t)
    cx, cy, top = outer[0] / 2, outer[1] / 2, outer[2]
    middle = wall + height / 2 + fit
    rim = top - lip_t / 2
    probes = [
        ("floor", (cx, cy, wall / 2), True),
        ("below the floor", (cx, cy, -OFFSET_MM), False),
        ("pocket above the floor", (cx, cy, wall + OFFSET_MM), False),
        ("pocket", (cx, cy, middle), False),
        ("screen opening", (cx, cy, rim), False),
        ("above the screen opening", (cx, cy, top + OFFSET_MM), False),
    ]
    # Across each of the four side walls, at its middle.
    for axis, side, inward in ((0, 0.0, 1), (0, outer[0], -1), (1, 0.0, 1), (1, outer[1], -1)):
        def at(depth: float, z: float):
            point = [cx, cy, z]
            point[axis] = side + inward * depth
            return tuple(point)

        probes += [("wall", at(wall / 2, middle), True), ("outside the wall", at(-OFFSET_MM, middle), False),
                   ("pocket beside the wall", at(wall + OFFSET_MM, middle), False)]
        if lip > 0:
            probes += [("lip", at(wall + lip / 2, rim), True), ("screen beside the lip", at(wall + lip + OFFSET_MM, rim), False),
                       ("pocket under the lip", at(wall + lip / 2, wall + height + 2 * fit - OFFSET_MM), False)]
    # The outer corner arc, along its diagonal.
    radius = max(0.01, min(corner + fit + wall, min(outer[0], outer[1]) / 2 - 0.01))
    for location, reach, solid in (("outside the corner", radius + OFFSET_MM, False), ("corner", radius - OFFSET_MM, True)):
        d = radius - reach / math.sqrt(2)
        probes.append((location, (d, d, wall / 2), solid))

    def cut_away(point) -> bool:
        return any(all(lo - STEP_MM <= p <= lo + size + STEP_MM for p, lo, size in zip(point, low, sizes))
                   for low, sizes in cuts)

    probes = [probe for probe in probes if not cut_away(probe[1])]
    # A side notch leaves no bridge of the lip behind: empty up to the inner edge of the lip, from where the notch starts.
    for low, sizes in cuts:
        for axis in (0, 1):
            if lip > 0 and low[2] >= 0 and (low[axis] == -1 or low[axis] + sizes[axis] > outer[axis]):
                point = [low[0] + sizes[0] / 2, low[1] + sizes[1] / 2, rim]
                point[axis] = wall + lip - 0.05 if low[axis] == -1 else outer[axis] - wall - lip + 0.05
                probes.append(("open rim over a side notch", tuple(point), False))
    return outer, probes


def ray_parity(mesh: Mesh):
    """A point-in-solid test for a closed mesh: does a ray from the point towards +z cross the surface an odd number
    of times? Only triangles whose shadow can hold the point are examined, so it is fast enough for a case mesh."""
    corners = mesh.vertices[mesh.triangles]
    low, high = corners[:, :, :2].min(axis=1), corners[:, :, :2].max(axis=1)

    def contains(point) -> bool:
        # A tiny fixed offset keeps the ray off the edges and vertices that lie on round coordinates.
        x, y, z = point[0] + 1.234567e-6, point[1] + 2.345678e-6, point[2]
        near = (low[:, 0] <= x) & (x <= high[:, 0]) & (low[:, 1] <= y) & (y <= high[:, 1])
        a, b, c = (corners[near, i] for i in range(3))
        ux, uy, uz = (b - a).T
        vx, vy, vz = (c - a).T
        area = ux * vy - uy * vx
        keep = np.abs(area) > 1e-12
        px, py = x - a[:, 0], y - a[:, 1]
        divisor = np.where(keep, area, 1)
        s, t = (px * vy - py * vx) / divisor, (ux * py - uy * px) / divisor
        hit = keep & (s >= 0) & (t >= 0) & (s + t <= 1)
        return bool(np.count_nonzero(a[hit, 2] + s[hit] * uz[hit] + t[hit] * vz[hit] > z) % 2)

    return contains


def samples(mesh: Mesh) -> np.ndarray:
    """Points on the surface such that every surface point is within 2/3 SAMPLE_MM of one of them."""
    triangles = mesh.vertices[mesh.triangles]
    done = []
    total = 0
    while len(triangles):
        # Edge i runs from corner i to corner i + 1.
        lengths = np.linalg.norm(np.roll(triangles, -1, axis=1) - triangles, axis=2)
        longest = lengths.argmax(axis=1)
        large = lengths.max(axis=1) > SAMPLE_MM
        done.append(triangles[~large].mean(axis=1))
        total += len(done[-1])
        rows = np.flatnonzero(large)
        if total + 2 * len(rows) > _MAX_SAMPLE_TRIANGLES:
            raise MeshError("the surface is too large to sample")
        split, edge = triangles[rows], longest[rows]
        pick = np.arange(len(split))
        a, b, c = (split[pick, (edge + k) % 3] for k in range(3))
        mid = (a + b) / 2
        triangles = np.concatenate([np.stack([a, mid, c], axis=1), np.stack([mid, b, c], axis=1)])
    return np.concatenate(done)


def _within(checks: Checks, subject: str, name: str, points: np.ndarray, tree: cKDTree, slack: float) -> None:
    limit = SURFACE_LIMIT_MM + slack
    distance = float(tree.query(points)[0].max())
    checks.add(subject, name, distance <= limit, f"largest distance {distance:.3f} mm, limit {limit:.3f}")


class CaseVerifier:
    """Compares the geometries of the phone case, or of the fit coupon with its several separate pieces."""

    def __init__(self, checks: Checks, kind: str, upper: tuple, probes: list, expected: dict | None,
                 bbox_tol: float, solids: int = 1) -> None:
        self.checks, self.kind, self.expected, self.bbox_tol = checks, kind, expected, bbox_tol
        self.upper, self.count = upper, solids
        self.solid = [p for _, p, solid in probes if solid]
        self.empty = [p for _, p, solid in probes if not solid]
        self.names = {p: name for name, p, _ in probes}
        self.reference: tuple[cKDTree, np.ndarray, float, float] | None = None

    def _shape(self, subject: str, lower, upper, contains) -> None:
        error = float(max(np.abs(lower).max(), np.abs(np.subtract(upper, self.upper)).max()))
        self.checks.add(subject, "bounding box", error <= self.bbox_tol,
                        f"largest corner error {error:.6f} mm, limit {self.bbox_tol}")
        wrong = [f"{self.names[p]} at {p} should be {'solid' if p in self.solid else 'empty'}"
                 for p in self.solid + self.empty if contains(p) != (p in self.solid)]
        self.checks.add(subject, "named probes", not wrong,
                        "; ".join(wrong[:5]) if wrong else f"{len(self.solid)} solid, {len(self.empty)} empty")
        if self.expected is not None:
            check_probes(self.checks, subject, "expected probes", contains, self.expected["solid"], self.expected["empty"])

    def brep(self, step: Path, reference: bytes) -> None:
        """The script's solid, and its tessellation as the reference surface for the device meshes."""
        subject = f"{self.kind}_brep"
        solids = import_step(step).solids()
        name = "one valid solid" if self.count == 1 else f"{self.count} valid solids"
        if not self.checks.add(subject, name, len(solids) == self.count and all(s.is_valid for s in solids),
                               f"{len(solids)} solid(s)"):
            return
        boxes = [solid.bounding_box() for solid in solids]
        self._shape(subject, np.min([tuple(box.min) for box in boxes], axis=0),
                    np.max([tuple(box.max) for box in boxes], axis=0),
                    lambda point: any(solid.is_inside(point) for solid in solids))
        try:
            mesh, _ = read_3mf(reference, self.count)
            points = samples(mesh)
        except MeshError as error:
            self.checks.add(subject, "tessellation", False, str(error))
            return
        # Naive surface nets may cut each sharp edge by up to half a cell's cross-section.
        allowance = sum(edge.length for solid in solids for edge in solid.edges()) * STEP_MM**2 / 2
        self.reference = cKDTree(points), points, sum(solid.volume for solid in solids), allowance

    def _mesh(self, subject: str, mesh: Mesh, manifold: bool, device: bool) -> None:
        self.checks.add(subject, "manifold and oriented", manifold)
        if self.count > 1:
            shells = mesh.shells()
            self.checks.add(subject, "one surface per piece", shells == self.count, f"{shells} surface(s)")
        lower, upper = mesh.bounds()
        self._shape(subject, lower, upper, ray_parity(mesh))
        if self.reference is None:
            self.checks.add(subject, "compared with the script's solid", False, "the script gave no usable solid")
            return
        tree, points, volume, allowance = self.reference
        if not device:
            check_amount(self.checks, subject, "volume", mesh.volume(), volume, 0.002)
            return
        error = mesh.volume() - volume
        self.checks.add(subject, "volume", abs(error) <= allowance,
                        f"difference {error:.1f} mm3 ({error / volume:.2%}), limit {allowance:.1f}")
        _within(self.checks, subject, "device surface near the script's solid", mesh.vertices, tree, 2 / 3 * SAMPLE_MM)
        try:
            own = cKDTree(samples(mesh))
        except MeshError as error:
            self.checks.add(subject, "script's solid covered by the device surface", False, str(error))
            return
        _within(self.checks, subject, "script's solid covered by the device surface", points, own, 2 / 3 * SAMPLE_MM)

    def stl(self, subject: str, data: bytes) -> None:
        try:
            mesh = read_stl(data)
        except MeshError as error:
            self.checks.add(subject, "readable", False, str(error))
            return
        self.checks.add(subject, "readable", True)
        self._mesh(subject, mesh, mesh.is_manifold_and_oriented(), device=True)

    def three_mf(self, subject: str, data: bytes, device: bool) -> None:
        try:
            unit = read_3mf_package(data)
            self.checks.add(subject, "unit", unit == "millimeter", f"unit {unit!r}")
            # The script's own 3MF has one mesh object per solid.
            mesh, manifold = read_3mf(data, 1 if device else self.count)
        except MeshError as error:
            self.checks.add(subject, "readable", False, str(error))
            return
        self.checks.add(subject, "readable", True)
        self._mesh(subject, mesh, manifold, device)
