"""Compare a triangle mesh with the exact faces of the template part.

A closed mesh whose every triangle lies on a face of the part, and whose area equals the part's, has the part's
surface; bounding box, volume and probes alone miss a small cut in a place no probe touches.
"""

import numpy as np

from atelier.geometry import Part


def _overflow(values: np.ndarray, low: float, high: float) -> np.ndarray:
    return np.maximum(np.maximum(low - values, values - high), 0)


def _face_distances(part: Part, points: np.ndarray):
    """For each face of the part, the distance of every point from that face."""
    x, y, z = (points[..., i] for i in range(3))
    if part.shape == "cylinder":
        radius, height = part.radius, part.upper[2]
        rho = np.hypot(x, y)
        yield np.hypot(rho - radius, _overflow(z, 0, height))
        inner, floor = part.bore or (0, 0)
        if part.bore:
            yield np.hypot(rho - inner, _overflow(z, floor, height))
        if floor:
            yield np.hypot(z - floor, np.maximum(rho - inner, 0))
        for level in (0, height):
            # The bore opens the top face, and the bottom face too when it goes through.
            mouth = inner if level == height or not floor else 0
            yield np.hypot(z - level, _overflow(rho, mouth, radius))
        return

    in_a_mouth = np.zeros_like(x)
    for cx, cy, radius in part.bores:
        rho = np.hypot(x - cx, y - cy)
        in_a_mouth = np.maximum(in_a_mouth, radius - rho)
        yield np.hypot(rho - radius, _overflow(z, 0, part.upper[2]))
    for axis in range(3):
        u, v = (i for i in range(3) if i != axis)
        outside = np.hypot(_overflow(points[..., u], 0, part.upper[u]), _overflow(points[..., v], 0, part.upper[v]))
        if axis == 2:
            outside = np.hypot(outside, in_a_mouth)
        for level in (0, part.upper[axis]):
            yield np.hypot(points[..., axis] - level, outside)


def triangles_off_the_part(part: Part, vertices: np.ndarray, triangles: np.ndarray, tolerance: float) -> int:
    """How many triangles do not lie, corners, edge midpoints and centre, on one single face of the part."""
    corners = vertices[triangles]
    midpoints = (corners + np.roll(corners, 1, axis=1)) / 2
    samples = np.concatenate([corners, midpoints, corners.mean(axis=1, keepdims=True)], axis=1)
    on_a_face = np.zeros(len(triangles), dtype=bool)
    for distance in _face_distances(part, samples):
        on_a_face |= distance.max(axis=1) <= tolerance
    return int((~on_a_face).sum())


def vertices_off_the_bore(part: Part, vertices: np.ndarray, triangles: np.ndarray, tolerance: float) -> int:
    """For a bored cylinder: how many mesh vertices are not on a wall or the axis, at the height of an end or the floor.

    Volume, probes and faces cannot tell one thin wall or floor from another, so the tolerance is a tenth of the thinner
    of the two, and at most `tolerance`. A mesh with vertices anywhere else is refused.
    """
    inner, floor = part.bore
    tolerance = min(tolerance, (part.radius - inner) / 10, floor / 10 if floor else tolerance)
    used = vertices[np.unique(triangles)]
    rho, z = np.hypot(used[:, 0], used[:, 1]), used[:, 2]
    radial = np.min([np.abs(rho - radius) for radius in (0, inner, part.radius)], axis=0)
    height = np.min([np.abs(z - level) for level in (0, floor, part.upper[2])], axis=0)
    return int(((radial > tolerance) | (height > tolerance)).sum())
