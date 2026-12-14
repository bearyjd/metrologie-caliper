"""Compare a triangle mesh with the exact faces of the template part.

A closed mesh whose every triangle lies on a face of the part, and whose area equals the part's, has the part's
surface; bounding box, volume and probes alone miss a small cut in a place no probe touches.
"""

import numpy as np

from atelier.geometry import CHORD_TOL_MM, Part


def _overflow(values: np.ndarray, low: float, high: float) -> np.ndarray:
    return np.maximum(np.maximum(low - values, values - high), 0)


def _bracket_outline(part: Part) -> list[tuple[float, float]]:
    """The six corners of the outline of an L-bracket, anticlockwise from the outer corner."""
    (a, b, _), (t1, t2) = part.upper, part.legs
    return [(0, 0), (a, 0), (a, t1), (t2, t1), (t2, b), (0, b)]


def _face_distances(part: Part, points: np.ndarray, sag: np.ndarray | float = 0.0):
    """For each face of the part, the distance of every point from that face.

    At the round ends of a slot a point may lie up to `sag` inside the circle at no distance, as a chord does.
    """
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

    if part.steps:
        rho = np.hypot(x, y)
        for radius, bottom, top in part.steps:
            yield np.hypot(rho - radius, _overflow(z, bottom, top))
        for level, radius in ((0, part.steps[0][0]), (part.upper[2], part.steps[-1][0])):
            yield np.hypot(z - level, _overflow(rho, 0, radius))
        for (below, _, level), (above, _, _) in zip(part.steps, part.steps[1:]):
            yield np.hypot(z - level, _overflow(rho, min(below, above), max(below, above)))
        return

    if part.legs:
        a, b, width = part.upper
        t1, t2 = part.legs
        outline = _bracket_outline(part)
        beyond = _overflow(z, 0, width)
        for (px, py), (qx, qy) in zip(outline, outline[1:] + outline[:1]):
            # Every side of the outline runs along x or along y.
            off_the_side = np.hypot(_overflow(x, min(px, qx), max(px, qx)), _overflow(y, min(py, qy), max(py, qy)))
            yield np.hypot(off_the_side, beyond)
        outside = np.minimum(*(np.hypot(_overflow(x, 0, u), _overflow(y, 0, v)) for u, v in ((a, t1), (t2, b))))
        for level in (0, width):
            yield np.hypot(z - level, outside)
        return

    in_a_mouth = np.zeros_like(x)
    for cx, cy, radius in part.bores:
        rho = np.hypot(x - cx, y - cy)
        in_a_mouth = np.maximum(in_a_mouth, radius - rho)
        yield np.hypot(rho - radius, _overflow(z, 0, part.upper[2]))
    if part.slot:
        x0, y0, length, width = part.slot
        r = width / 2
        first, last, cy = x0 + r, x0 + length - r, y0 + r
        through = _overflow(z, 0, part.upper[2])
        depth = r - np.hypot(x - np.clip(x, first, last), y - cy)
        in_a_mouth = np.maximum(in_a_mouth, depth - np.where((x < first) | (x > last), sag, 0))
        for wall in (y0, y0 + width):
            yield np.hypot(np.hypot(y - wall, _overflow(x, first, last)), through)
        for centre, outward in ((first, -1), (last, 1)):
            # Half a cylinder: on the other side of its centre the nearest points are where it meets the straight walls.
            radial = np.hypot(x - centre, y - cy) - r
            arc = np.where(radial < 0, np.maximum(-radial - sag, 0), radial)
            half = np.where(outward * (x - centre) >= 0, arc, np.hypot(x - centre, np.abs(y - cy) - r))
            yield np.hypot(half, through)
    for axis in range(3):
        u, v = (i for i in range(3) if i != axis)
        outside = np.hypot(_overflow(points[..., u], 0, part.upper[u]), _overflow(points[..., v], 0, part.upper[v]))
        if axis == 2:
            outside = np.hypot(outside, in_a_mouth)
        for level in (0, part.upper[axis]):
            yield np.hypot(points[..., axis] - level, outside)


def triangles_off_the_part(
    part: Part, vertices: np.ndarray, triangles: np.ndarray, tolerance: float, sag: float = 0.0
) -> int:
    """How many triangles do not lie, corners, edge midpoints and centre, on one single face of the part.

    The midpoints and the centre, not the corners, may sag from the round end of a slot by `sag`.
    """
    corners = vertices[triangles]
    midpoints = (corners + np.roll(corners, 1, axis=1)) / 2
    samples = np.concatenate([corners, midpoints, corners.mean(axis=1, keepdims=True)], axis=1)
    on_a_face = np.zeros(len(triangles), dtype=bool)
    for distance in _face_distances(part, samples, np.array([0.0] * 3 + [sag] * 4)):
        on_a_face |= distance.max(axis=1) <= tolerance
    return int((~on_a_face).sum())


def _thin_tolerance(thinnest: float, size: float, limit: float) -> float:
    """A tenth of the thinnest feature, at most `limit`, and never less than single precision moves a coordinate of a
    part of this size."""
    return max(min(limit, thinnest / 10), 2 * float(np.spacing(np.float32(size))))


def triangles_off_the_slot(part: Part, vertices: np.ndarray, triangles: np.ndarray, limit: float) -> int:
    """For a slotted plate: how many triangles are off its faces by more than its thinnest web, wall or width allows.

    A floor left under the slot, or a cut through a web, can be thinner than the tolerance of the other faces.
    """
    x0, y0, length, width = part.slot
    thinnest = min(width, part.upper[2], x0, part.upper[0] - x0 - length, y0, part.upper[1] - y0 - width)
    return triangles_off_the_part(
        part, vertices, triangles, _thin_tolerance(thinnest, max(part.upper), limit), min(CHORD_TOL_MM, width / 2)
    )


def _bore_tolerance(part: Part, limit: float) -> float:
    """How far a vertex of a bored cylinder may be from a wall or a level: what its thinnest wall, floor or depth
    allows."""
    inner, floor = part.bore
    height = part.upper[2]
    thinnest = min(part.radius - inner, height - floor, floor or height)
    return _thin_tolerance(thinnest, max(part.radius, height), limit)


def vertices_off_the_bore(part: Part, vertices: np.ndarray, triangles: np.ndarray, limit: float) -> int:
    """For a bored cylinder: how many mesh vertices are not on a wall or the axis, at the height of an end or the floor.

    Volume, probes and faces cannot tell one thin wall or floor from another. A mesh with vertices anywhere else is
    refused.
    """
    inner, floor = part.bore
    tolerance = _bore_tolerance(part, limit)
    used = vertices[np.unique(triangles)]
    rho, z = np.hypot(used[:, 0], used[:, 1]), used[:, 2]
    radial = np.min([np.abs(rho - radius) for radius in (0, inner, part.radius)], axis=0)
    height = np.min([np.abs(z - level) for level in (0, floor, part.upper[2])], axis=0)
    return int(((radial > tolerance) | (height > tolerance)).sum())


def bore_corners_outside(part: Part, vertices: np.ndarray, triangles: np.ndarray, limit: float) -> int:
    """For a bored cylinder: how often a corner of the bore is on or beyond a chord of the outer wall.

    A wall thinner than the sag of a chord only stays a wall while the two polygons are aligned; vertices on the right
    circles do not show that they are.
    """
    return _corners_outside(vertices, triangles, part.bore[0], part.radius, _bore_tolerance(part, limit))


def _corners_outside(
    vertices: np.ndarray, triangles: np.ndarray, inner: float, outer: float, tolerance: float
) -> int:
    """How often a vertex on the inner radius is on or beyond a chord of a wall of the outer radius."""
    used = vertices[np.unique(triangles)]
    corners = used[np.abs(np.hypot(used[:, 0], used[:, 1]) - inner) <= tolerance][:, :2]
    angles = np.arctan2(corners[:, 1], corners[:, 0])
    order = np.argsort(angles)
    # Twice round, so that a chord across the half turn finds its corners in one slice.
    angles = np.concatenate([angles[order], angles[order] + 2 * np.pi])
    corners = np.concatenate([corners[order], corners[order]])

    on_outer = np.abs(np.hypot(vertices[:, 0], vertices[:, 1]) - outer) <= tolerance
    wall = triangles[on_outer[triangles].all(axis=1)]
    wall = wall[np.ptp(vertices[wall, 2], axis=1) > tolerance]
    a, b = (vertices[wall[:, i].ravel(), :2] for i in ([0, 1, 2], [1, 2, 0]))
    start = np.arctan2(a[:, 1], a[:, 0])
    turn = (np.arctan2(b[:, 1], b[:, 0]) - start + np.pi) % (2 * np.pi) - np.pi
    backwards = turn < 0
    a, b = np.where(backwards[:, None], b, a), np.where(backwards[:, None], a, b)
    start = np.arctan2(a[:, 1], a[:, 0])
    first = np.searchsorted(angles, start)
    last = np.searchsorted(angles, start + np.abs(turn), side="right")

    outside = 0
    for p, q, i, j in zip(a, b, first, last):
        if np.any(p != q):
            along, from_p = q - p, corners[i:j] - p
            outside += int((along[0] * from_p[:, 1] - along[1] * from_p[:, 0] <= 0).sum())
    return outside


def _step_corners(part: Part) -> np.ndarray:
    """Radius and height of every corner of the outline of a stepped shaft, the two points on the axis included."""
    corners = [(0.0, 0.0)]
    for radius, bottom, top in part.steps:
        corners += [(radius, bottom), (radius, top)]
    return np.array([*corners, (0.0, part.upper[2])])


def _step_tolerance(part: Part, limit: float) -> float:
    """What the shortest step, narrowest step or lowest shoulder of a shaft allows."""
    radii = [radius for radius, _, _ in part.steps]
    thinnest = min(
        *(top - bottom for _, bottom, top in part.steps), *radii, *(abs(a - b) for a, b in zip(radii, radii[1:]))
    )
    return _thin_tolerance(thinnest, max(part.radius, part.upper[2]), limit)


def _corner_distances(part: Part, vertices: np.ndarray, triangles: np.ndarray) -> np.ndarray:
    """For every used vertex, how far it is from each corner circle, in radius or height, whichever is more."""
    used = vertices[np.unique(triangles)]
    outline = np.stack([np.hypot(used[:, 0], used[:, 1]), used[:, 2]], axis=1)
    return np.abs(outline[:, None, :] - _step_corners(part)[None, :, :]).max(axis=2)


def vertices_off_the_steps(part: Part, vertices: np.ndarray, triangles: np.ndarray, limit: float) -> int:
    """For a stepped shaft: how many mesh vertices are on no corner circle of its outline.

    Volume, probes and faces cannot tell one thin step from none. A mesh with vertices anywhere else is refused.
    """
    near = _corner_distances(part, vertices, triangles).min(axis=1)
    return int((near > _step_tolerance(part, limit)).sum())


def step_corners_missing(part: Part, vertices: np.ndarray, triangles: np.ndarray, limit: float) -> int:
    """For a stepped shaft: how many corner circles of its outline have no vertex, so a step or shoulder is not there.

    The two points on the axis are not circles: a disk needs no vertex at its centre.
    """
    near = _corner_distances(part, vertices, triangles).min(axis=0)[1:-1]
    return int((near > _step_tolerance(part, limit)).sum())


def triangles_across_steps(part: Part, vertices: np.ndarray, triangles: np.ndarray, limit: float) -> int:
    """For a stepped shaft: how many triangles do not have their corners on one face, within what its thinnest feature
    allows.

    With every vertex on a corner circle, such a triangle joins two circles of different radius and height: a bevel. On
    a thin step or shoulder it is off the part by less than the tolerance of the faces.
    """
    on_a_face = np.zeros(len(triangles), dtype=bool)
    for distance in _face_distances(part, vertices[triangles]):
        on_a_face |= distance.max(axis=1) <= _step_tolerance(part, limit)
    return int((~on_a_face).sum())


def step_corners_outside(part: Part, vertices: np.ndarray, triangles: np.ndarray, limit: float) -> int:
    """For a stepped shaft: how often the polygons at a shoulder cross (see `bore_corners_outside`)."""
    tolerance = _step_tolerance(part, limit)
    radii = [radius for radius, _, _ in part.steps]
    return sum(
        _corners_outside(vertices, triangles, min(a, b), max(a, b), tolerance) for a, b in zip(radii, radii[1:])
    )


def _bracket_tolerance(part: Part, limit: float) -> float:
    """What the thinnest leg, the width or the shortest reach of one leg past the other allows."""
    (a, b, width), (t1, t2) = part.upper, part.legs
    return _thin_tolerance(min(width, t1, t2, a - t2, b - t1), max(part.upper), limit)


def triangles_off_the_bracket(part: Part, vertices: np.ndarray, triangles: np.ndarray, limit: float) -> int:
    """For an L-bracket: how many triangles are off its faces by more than its thinnest feature allows."""
    return triangles_off_the_part(part, vertices, triangles, _bracket_tolerance(part, limit))


def _bracket_corner_distances(part: Part, vertices: np.ndarray, triangles: np.ndarray) -> np.ndarray:
    """For every used vertex, how far it is from each of the twelve corners, along the axis where it is farthest."""
    corners = np.array([(x, y, z) for z in (0, part.upper[2]) for x, y in _bracket_outline(part)], dtype=float)
    return np.abs(vertices[np.unique(triangles)][:, None, :] - corners[None, :, :]).max(axis=2)


def vertices_off_the_bracket(part: Part, vertices: np.ndarray, triangles: np.ndarray, limit: float) -> int:
    """For an L-bracket: how many mesh vertices are on none of its corners. It has no curve that would need another."""
    near = _bracket_corner_distances(part, vertices, triangles).min(axis=1)
    return int((near > _bracket_tolerance(part, limit)).sum())


def bracket_corners_missing(part: Part, vertices: np.ndarray, triangles: np.ndarray, limit: float) -> int:
    """For an L-bracket: how many of its corners have no vertex, so a leg or its end is not where it belongs."""
    near = _bracket_corner_distances(part, vertices, triangles).min(axis=0)
    return int((near > _bracket_tolerance(part, limit)).sum())


def triangles_into_the_notch(part: Part, vertices: np.ndarray, triangles: np.ndarray, limit: float) -> int:
    """For an L-bracket: how many triangles reach between the inner faces of the legs.

    With thick legs a cap triangle can cut across the inner corner while its corners, midpoints and centre stay on the
    cap, so this looks at the whole triangle.
    """
    t1, t2 = part.legs
    # Positive where a point is past both inner faces. On a triangle the smaller of the two distances is largest at a
    # corner, or on an edge where the two are equal.
    depth = vertices[triangles][..., :2] - (t2, t1) - _bracket_tolerance(part, limit)
    u, v = depth[..., 0], depth[..., 1]
    step_u, step_v = np.roll(u, -1, axis=1) - u, np.roll(v, -1, axis=1) - v
    closing = step_u - step_v
    along = np.clip((v - u) / np.where(closing == 0, 1, closing), 0, 1)
    deepest = np.maximum(np.minimum(u, v), np.minimum(u + along * step_u, v + along * step_v))
    return int((deepest.max(axis=1) > 0).sum())
