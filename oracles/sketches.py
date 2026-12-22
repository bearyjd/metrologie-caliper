"""The shipped templates drawn as 2D sketches, for libslvs and ezpz (BACKLOG E4-13, ADR-0004 item 3).

Each part is drawn by hand below: points, circles, and a reading as the distance between the two places the jaws touch. No
expression of the template is used, so a wrong measurement model shows as well as a wrong rank. Lengths that are not in the drawing
plane (a thickness, a cylinder's length) are a point of their own on an axis.

Helper points (the walls of a hole, a midpoint) come with as many constraints as coordinates, so the degrees of freedom of the
sketch are the ones of the template.

libslvs reports the number of degrees of freedom, ezpz the set of variables that are not fixed. Both are test oracles only.
"""
import random
import subprocess

import slvs


class Circle:
    def __init__(self, sketch, centre, r):
        self.centre, self.r = centre, sketch.var(r)
        sketch.circles.append(self)
        x, y = sketch.at(centre)
        self.west, self.east = sketch.point(x - r, y), sketch.point(x + r, y)
        self.south, self.north = sketch.point(x, y - r), sketch.point(x, y + r)
        for p in (self.west, self.east):
            sketch.add("same_y", centre, p)
        for p in (self.south, self.north):
            sketch.add("same_x", centre, p)
        for p in (self.west, self.east, self.south, self.north):
            sketch.add("on", p, self)


class Sketch:
    """Points are pairs of variable numbers. [vars] holds the true value of each variable."""

    def __init__(self):
        self.vars, self.points, self.circles, self.constraints = [], [], [], []
        self.readings, self.params = {}, {}
        self.origin = self.point(0.0, 0.0)

    def var(self, value):
        self.vars.append(value)
        return len(self.vars) - 1

    def point(self, x, y):
        self.points.append((self.var(x), self.var(y)))
        return self.points[-1]

    def at(self, p):
        return self.vars[p[0]], self.vars[p[1]]

    def add(self, *constraint):
        self.constraints.append(constraint)

    def on_axis(self, value):
        """A point on the x axis, for a length that has no other relation to the drawing."""
        p = self.point(value, 0.0)
        self.add("same_y", self.origin, p)
        return p

    def reading(self, name, axis, a, b):
        """The caliper reading [name] is the distance from [a] to [b] along [axis] (dx or dy)."""
        self.readings[name] = (axis, a, b)

    def value(self, name):
        axis, a, b = self.readings[name]
        k = 0 if axis == "dx" else 1
        return self.at(b)[k] - self.at(a)[k]

    def length(self, a, b):
        """A variable that equals the distance from a to b (which lie on one axis-parallel line)."""
        (ax, ay), (bx, by) = self.at(a), self.at(b)
        v = self.var(abs(bx - ax) + abs(by - ay))
        self.add("length", a, b, v)
        return v

    def midpoint(self, a, b):
        (ax, ay), (bx, by) = self.at(a), self.at(b)
        m = self.point((ax + bx) / 2, (ay + by) / 2)
        self.add("mid", a, b, m)
        return m


# ---------------------------------------------------------------- the drawings. t: true sizes, active: ids of the active assumptions


def stock(s, t):
    """The outline of a plate seen from above, and its thickness. Returns the corner opposite the origin."""
    corner, top = s.point(t["L"], t["W"]), s.on_axis(t["T"])
    for name, axis, to in ("len_L", "dx", corner), ("len_W", "dy", corner), ("len_T", "dx", top):
        s.reading(name, axis, s.origin, to)
        s.reading(name + "_2", axis, s.origin, to)
    s.reading("T_depth", "dx", s.origin, top)  # slot plate only
    s.params.update(L=corner[0], W=corner[1], T=top[0])
    return corner


def block(s, t, active):
    stock(s, t)


def plate(s, t, active):
    corner = stock(s, t)
    hole = {(i, j): Circle(s, s.point(t[f"x_{i}_{j}"], t[f"y_{i}_{j}"]), t[f"d_{i}_{j}"] / 2) for i in (0, 1) for j in (0, 1)}
    for (i, j), h in hole.items():
        s.reading(f"dia_{i}_{j}", "dx", h.west, h.east)
        s.params.update({f"x_{i}_{j}": h.centre[0], f"y_{i}_{j}": h.centre[1], f"d_{i}_{j}": h.r})
    for k in 0, 1:
        s.reading(f"edge_near_x_{k}", "dx", s.origin, hole[0, k].west)
        s.reading(f"edge_far_x_{k}", "dx", hole[1, k].east, corner)
        s.reading(f"pitch_lig_x_0_{k}", "dx", hole[0, k].east, hole[1, k].west)
        s.reading(f"pitch_span_x_0_{k}", "dx", hole[0, k].west, hole[1, k].east)
        s.reading(f"edge_near_y_{k}", "dy", s.origin, hole[k, 0].south)
        s.reading(f"edge_far_y_{k}", "dy", hole[k, 1].north, corner)
        s.reading(f"pitch_lig_y_{k}_0", "dy", hole[k, 0].north, hole[k, 1].south)
        s.reading(f"pitch_span_y_{k}_0", "dy", hole[k, 0].south, hole[k, 1].north)
    if "equal_diameter" in active:
        for k in (1, 0), (0, 1), (1, 1):
            s.add("equal_radius", hole[0, 0], hole[k])
        s.params["d"] = hole[0, 0].r
    if "regular_grid" in active:
        for k in 0, 1:
            s.add("same_x", hole[k, 0].centre, hole[k, 1].centre)
            s.add("same_y", hole[0, k].centre, hole[1, k].centre)
        s.params.update(ex=hole[0, 0].centre[0], ey=hole[0, 0].centre[1])
        s.params.update(sx=s.length(hole[0, 0].centre, hole[1, 0].centre), sy=s.length(hole[0, 0].centre, hole[0, 1].centre))
        if "centred_pattern" in active:  # without a grid there is no pattern to centre
            a, b = s.midpoint(s.origin, corner), s.midpoint(hole[0, 0].centre, hole[1, 1].centre)
            s.add("same_x", a, b)
            s.add("same_y", a, b)


def cylinder(s, t, active):
    outside, end = Circle(s, s.origin, t["D"] / 2), s.on_axis(t["H"])
    for name in "dia_a", "dia_c":
        s.reading(name, "dx", outside.west, outside.east)
    s.reading("dia_b", "dy", outside.south, outside.north)
    for name in "len_H", "len_H_2":
        s.reading(name, "dx", s.origin, end)
    s.params.update(D=outside.r, H=end[0])
    if "Di" in t:
        bore = Circle(s, s.origin, t["Di"] / 2)
        s.reading("dia_i_a", "dx", bore.west, bore.east)
        s.reading("dia_i_b", "dy", bore.south, bore.north)
        s.reading("wall", "dx", bore.east, outside.east)
        s.params["Di"] = bore.r
    if "Hb" in t:
        bottom = s.on_axis(t["Hb"])
        s.reading("depth_Hb", "dx", s.origin, bottom)
        s.params["Hb"] = bottom[0]


def shaft(s, t, active):
    """A cut along the axis (the x axis): the end of each step on the axis, and the two edges of the shoulder there."""
    start, x = s.origin, 0.0
    for k in 1, 2, 3:
        x += t[f"l_{k}"]
        end, r = s.on_axis(x), t[f"D_{k}"] / 2
        low, high = s.point(x, -r), s.point(x, r)
        s.add("mid", low, high, end)
        s.add("same_x", low, high)
        s.reading(f"dia_{k}", "dy", low, high)
        s.reading(f"seg_{k}", "dx", start, end)
        s.reading(f"pos_{k}", "dx", s.origin, end)
        s.params.update({f"l_{k}": s.length(start, end), f"D_{k}": s.length(low, high)})
        start = end


def bracket(s, t, active):
    """Seen from the side: the outside corner is the origin, leg 1 lies along x and leg 2 along y."""
    end1, inner, end2 = s.point(t["A"], t["t1"]), s.point(t["t2"], t["t1"]), s.point(t["t2"], t["B"])
    s.add("same_y", inner, end1)
    s.add("same_x", inner, end2)
    side = s.on_axis(t["Wd"])
    s.reading("outer_A", "dx", s.origin, end1)
    s.reading("outer_B", "dy", s.origin, end2)
    s.reading("width", "dx", s.origin, side)
    s.reading("thick_1", "dy", s.origin, end1)
    s.reading("thick_2", "dx", s.origin, end2)
    for name in "inner_A", "step_A":
        s.reading(name, "dx", inner, end1)
    for name in "inner_B", "depth_B":
        s.reading(name, "dy", inner, end2)
    s.params.update(A=end1[0], B=end2[1], Wd=side[0], t1=inner[1], t2=inner[0])


def slot(s, t, active):
    corner = stock(s, t)
    near = s.point(t["ex"], t["ey"])
    far = s.point(t["ex"] + t["sl"], t["ey"] + t["sw"])
    bend = s.point(t["ex"] + t["sl"], t["ey"])
    s.add("same_y", near, bend)
    s.add("same_x", bend, far)
    s.reading("slot_w", "dy", bend, far)
    s.reading("slot_l", "dx", near, bend)
    s.reading("lig_end_near", "dx", s.origin, near)
    s.reading("lig_end_far", "dx", far, corner)
    s.reading("lig_side_near", "dy", s.origin, near)
    s.reading("lig_side_far", "dy", far, corner)
    s.params.update(ex=near[0], ey=near[1], sl=s.length(near, bend), sw=s.length(bend, far))
    if "centred_slot" in active:
        s.add("same_y", s.midpoint(s.origin, corner), s.midpoint(near, far))


DRAWINGS = {
    "plate_rect_holes_2x2": plate, "block": block, "cylinder": cylinder, "cylinder_hollow": cylinder,
    "cylinder_hollow_blind": cylinder, "stepped_shaft_3": shaft, "l_bracket": bracket, "slot_plate": slot,
}


def draw(template, truth, active):
    s = Sketch()
    DRAWINGS[template](s, truth, active)
    return s


def start(s):
    """Start values a little off, so that the solvers have something to solve. The origin stays."""
    rng = random.Random(len(s.vars))
    return [v if i in s.origin else v + rng.uniform(-0.05, 0.05) for i, v in enumerate(s.vars)]


# ---------------------------------------------------------------- libslvs


def libslvs_dof(s, techniques):
    """Degrees of freedom of the sketch [s] with the readings [techniques]."""
    slvs.clear_sketch()
    fixed, group, at, kind = 1, 2, start(s), slvs.ConstraintType
    plane = slvs.add_base_2d(fixed)
    normal = slvs.add_normal_3d(fixed, 1, 0, 0, 0)
    # the direction of a line is from its second point to its first
    zero, right, up = (slvs.add_point_2d(fixed, x, y, plane) for x, y in ((0, 0), (1, 0), (0, 1)))
    axis = {"dx": slvs.add_line_2d(fixed, right, zero, plane), "dy": slvs.add_line_2d(fixed, up, zero, plane)}
    # every point, also one that no constraint uses: it has two degrees of freedom
    points = {p: slvs.add_point_2d(fixed if p == s.origin else group, at[p[0]], at[p[1]], plane) for p in s.points}
    circles = {c: slvs.add_circle(group, normal, points[c.centre], slvs.add_distance(group, at[c.r], plane), plane) for c in s.circles}
    for what, a, b, *more in s.constraints:
        if what in ("same_x", "same_y"):
            slvs.add_constraint(group, kind.VERTICAL if what == "same_x" else kind.HORIZONTAL, plane, 0, points[a], points[b])
        elif what == "on":
            slvs.coincident(group, points[a], circles[b], plane)
        elif what == "equal_radius":
            slvs.equal(group, circles[a], circles[b], plane)
        elif what == "mid":
            slvs.midpoint(group, points[more[0]], slvs.add_line_2d(group, points[a], points[b], plane), plane)
        # "length" only gives ezpz a variable to report on
    for name in techniques:
        direction, a, b = s.readings[name]
        slvs.add_constraint(group, kind.PROJ_PT_DISTANCE, slvs.E_FREE_IN_3D, s.value(name), points[a], points[b], axis[direction])
    result = slvs.solve_sketch(group, False)
    if result["result"] not in (slvs.ResultFlag.OKAY, slvs.ResultFlag.REDUNDANT_OKAY):
        raise RuntimeError(f"libslvs did not solve the sketch: {slvs.ResultFlag(result['result']).name}")
    return result["dof"]


# ---------------------------------------------------------------- ezpz


def ezpz_text(s, techniques):
    lines = ["sketch"] + [f"var {v!r}" for v in start(s)] + [f"fix {v} 0" for v in s.origin]
    for what, a, b, *more in s.constraints:
        if what in ("same_x", "same_y"):
            k = 0 if what == "same_x" else 1
            lines.append(f"equal {a[k]} {b[k]}")
        elif what == "on":
            lines.append(f"length {b.centre[0]} {b.centre[1]} {a[0]} {a[1]} {b.r}")
        elif what == "equal_radius":
            lines.append(f"equal {a.r} {b.r}")
        elif what == "mid":
            lines.append(f"mid {a[0]} {a[1]} {b[0]} {b[1]} {more[0][0]} {more[0][1]}")
        elif what == "length":
            lines.append(f"length {a[0]} {a[1]} {b[0]} {b[1]} {more[0]}")
    for name in techniques:
        direction, a, b = s.readings[name]
        lines.append(f"{direction} {a[0]} {a[1]} {b[0]} {b[1]} {s.value(name)!r}")
    return "\n".join(lines + ["end"])


def ezpz_free(binary, jobs):
    """For each (sketch, techniques): the set of variables ezpz calls under-constrained."""
    text = "\n".join(ezpz_text(s, t) for s, t in jobs) + "\n"
    lines = subprocess.run([binary], input=text, capture_output=True, text=True, check=True).stdout.splitlines()
    if len(lines) != len(jobs):
        raise RuntimeError(f"ezpz answered {len(lines)} of {len(jobs)} sketches")
    for line in lines:
        if not line.startswith("free"):
            raise RuntimeError(f"ezpz did not solve a sketch: {line}")
    return [{int(v) for v in line.split()[1:]} for line in lines]
