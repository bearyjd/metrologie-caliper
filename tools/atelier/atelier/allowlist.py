"""Allow-lists for the build123d scripts of a bundle.

`validate` takes the grammars `Scripts.build123d` (export module) emits and `validate_case` the one of
`Scripts.phoneCaseBuild123d`, nothing more. Every statement is matched against them; anything else is refused, so a
script cannot reach builtins, attributes or other imports.
"""

import ast
import re

from atelier.coupon import GAP_MM, HOLE_MM, MAX_PIECES, MIN_PIECES, STRAIGHT_MM, hole_inset

PARAMETER_NAMES = frozenset({"L", "W", "H", "T", "D", "d", "ex", "ey", "px", "py"})
# The 2x2 plate also lists the engine's per-hole values; no other name matches.
HOLE_PARAMETER_NAME = re.compile(r"[xyd]_[01]_[01]")
MAX_VALUE_MM = 10_000.0
MIN_SIZE_MM = 0.001
"""The exporter's design limit of a step size and of an L-bracket size."""
# The exporter emits about two dozen statements and four hole points.
MAX_STATEMENTS = 64
MAX_HOLE_POINTS = 16
# A hole grid places every hole by itself: 36 holes are about 120 values and 75 statements of geometry.
MAX_GRID_STATEMENTS = 256
GRID_HOLE_NAME = re.compile(r"[xyd]_([0-5])_([0-5])")
GRID_NAMES = frozenset({"L", "W", "T", "d", "ex", "ey", "sx", "sy"})
SLOT_NAMES = frozenset({"L", "W", "T", "sw", "sl", "ex", "ey"})
SHAFT_NAME = re.compile(r"[Dl]_[1-8]")
BRACKET_NAMES = frozenset({"A", "B", "Wd", "t1", "t2"})


class ScriptRefused(Exception):
    pass


def _same(node: ast.AST, source: str, mode: str = "exec") -> bool:
    """Whether node is exactly the statement (or, with mode "eval", the expression) written in source."""
    wanted = ast.parse(source, mode=mode)
    return ast.dump(node) == ast.dump(wanted.body if mode == "eval" else wanted.body[0])


def _refuse(node: ast.AST) -> ScriptRefused:
    return ScriptRefused(f"line {getattr(node, 'lineno', '?')}: statement or expression not on the allow-list")


def _number(node: ast.AST) -> float:
    if isinstance(node, ast.Constant) and type(node.value) in (int, float):
        if 0 < node.value <= MAX_VALUE_MM:
            return float(node.value)
    raise _refuse(node)


def _assigned_name(node: ast.stmt) -> str | None:
    if isinstance(node, ast.Assign) and len(node.targets) == 1 and isinstance(node.targets[0], ast.Name):
        return node.targets[0].id
    return None


class _Grammar:
    def __init__(self) -> None:
        self.parameters: dict[str, float] = {}
        self.has_hole_points = False

    def parameter(self, node: ast.expr) -> None:
        if not (isinstance(node, ast.Name) and node.id in self.parameters):
            raise _refuse(node)

    def assignment(self, name: str, node: ast.stmt) -> None:
        if name in self.parameters:
            raise _refuse(node)
        if name == "ey" and _same(node, "ey = ex") and "ex" in self.parameters:
            self.parameters[name] = self.parameters["ex"]
        else:
            self.parameters[name] = _number(node.value)

    def coordinate(self, node: ast.expr) -> None:
        if _same(node, "-1", "eval"):
            return
        if isinstance(node, ast.BinOp) and isinstance(node.op, (ast.Add, ast.Sub)):
            self.parameter(node.left)
            self.parameter(node.right)
        else:
            self.parameter(node)

    def hole_points(self, node: ast.Assign) -> None:
        if not (isinstance(node.value, ast.List) and len(node.value.elts) <= MAX_HOLE_POINTS):
            raise _refuse(node)
        for point in node.value.elts:
            if not (isinstance(point, ast.Tuple) and len(point.elts) == 3):
                raise _refuse(point)
            for coordinate in point.elts:
                self.coordinate(coordinate)
        self.has_hole_points = True

    def size(self, node: ast.expr, operator: type[ast.operator]) -> None:
        """A parameter, or `parameter <operator> 2`."""
        if isinstance(node, ast.BinOp) and isinstance(node.op, operator) and _same(node.right, "2", "eval"):
            node = node.left
        self.parameter(node)

    def keywords(self, call: ast.Call, *allowed: list[str]) -> None:
        for keywords in allowed:
            wanted = ast.parse(f"f({', '.join(keywords)})", mode="eval").body.keywords
            if [ast.dump(k) for k in call.keywords] == [ast.dump(k) for k in wanted]:
                return
        raise _refuse(call)

    def solid(self, node: ast.stmt) -> None:
        if not (isinstance(node, ast.Expr) and isinstance(node.value, ast.Call)):
            raise _refuse(node)
        call = node.value
        if _same(call.func, "Box", "eval") and len(call.args) == 3:
            for argument in call.args:
                self.parameter(argument)
            self.keywords(call, ["align=(Align.MIN, Align.MIN, Align.MIN)"])
        elif _same(call.func, "Cylinder", "eval") and len(call.args) == 2:
            self.size(call.args[0], ast.Div)
            self.size(call.args[1], ast.Add)
            align = "align=(Align.CENTER, Align.CENTER, Align.MIN)"
            self.keywords(call, [align], [align, "mode=Mode.SUBTRACT"])
        else:
            raise _refuse(node)

    def holes(self, node: ast.With) -> None:
        head = "with Locations(*hole_points):\n    pass"
        items = ast.parse(head).body[0].items
        if not (self.has_hole_points and [ast.dump(i) for i in node.items] == [ast.dump(i) for i in items]):
            raise _refuse(node)
        for child in node.body:
            self.solid(child)

    def part(self, node: ast.stmt) -> None:
        items = ast.parse("with BuildPart() as part:\n    pass").body[0].items
        if not (isinstance(node, ast.With) and [ast.dump(i) for i in node.items] == [ast.dump(i) for i in items]):
            raise _refuse(node)
        for child in node.body:
            if isinstance(child, ast.With):
                self.holes(child)
            else:
                self.solid(child)

    def module(self, body: list[ast.stmt]) -> None:
        if len(body) < 3 or not _same(body[0], "from build123d import *"):
            raise ScriptRefused("the script does not have the exporter's structure")
        *middle, build, result = body[1:]
        for node in middle:
            name = _assigned_name(node)
            known = name is not None and (name in PARAMETER_NAMES or HOLE_PARAMETER_NAME.fullmatch(name))
            if known and not self.has_hole_points:
                self.assignment(name, node)
            elif name == "hole_points" and not self.has_hole_points:
                self.hole_points(node)
            else:
                raise _refuse(node)
        self.part(build)
        if not _same(result, "result = part.part"):
            raise _refuse(result)


def _is_hole_grid(body: list[ast.stmt]) -> bool:
    """Whether the part places a hole at a point written in place; the 2x2 plate unpacks its list of points."""
    return any(
        isinstance(hole, ast.With)
        and any(
            isinstance(item.context_expr, ast.Call) and any(isinstance(a, ast.Tuple) for a in item.context_expr.args)
            for item in hole.items
        )
        for node in body if isinstance(node, ast.With)
        for hole in node.body
    )


def _grid_part(names: set[str], nx: int, ny: int) -> ast.stmt:
    """The one BuildPart statement `Scripts.build123d` writes for these parameters."""

    def along(edge: str, pitch: str, k: int) -> str:
        return edge if k == 0 else f"{edge} + {pitch}" if k == 1 else f"{edge} + {k} * {pitch}"

    lines = ["with BuildPart() as part:", "    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))"]
    for j in range(ny):
        for i in range(nx):
            x = along("ex", "sx", i) if "ex" in names else f"x_{i}_{j}"
            y = along("ey", "sy", j) if "ey" in names else f"y_{i}_{j}"
            d = "d" if "d" in names else f"d_{i}_{j}"
            lines.append(f"    with Locations(({x}, {y}, -1)):")
            lines.append(f"        Cylinder({d} / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)")
    return ast.parse("\n".join(lines)).body[0]


def _grid_module(body: list[ast.stmt]) -> dict[str, float]:
    """The hole grid script: numbers, then exactly the part those names determine."""
    structure = ScriptRefused("the script does not have the exporter's structure")
    if len(body) < 3 or not _same(body[0], "from build123d import *"):
        raise structure
    *assignments, build, result = body[1:]
    values: dict[str, float] = {}
    for node in assignments:
        name = _assigned_name(node)
        if name is None or name in values or not (name in GRID_NAMES or GRID_HOLE_NAME.fullmatch(name)):
            raise _refuse(node)
        values[name] = _number(node.value)
    cells = [tuple(map(int, match.groups())) for name in values if (match := GRID_HOLE_NAME.fullmatch(name))]
    if not cells:
        raise structure
    nx, ny = (max(axis) + 1 for axis in zip(*cells))
    needed = {"L", "W", "T"} | {f"{n}_{i}_{j}" for i in range(nx) for j in range(ny) for n in "xyd"}
    needed |= {pitch for edge, pitch, count in (("ex", "sx", nx), ("ey", "sy", ny)) if edge in values and count > 1}
    if not needed <= values.keys() <= needed | {"d", "ex", "ey"}:
        raise structure
    if ast.dump(build) != ast.dump(_grid_part(set(values), nx, ny)):
        raise _refuse(build)
    if not _same(result, "result = part.part"):
        raise _refuse(result)
    return values


def _is_bored(body: list[ast.stmt]) -> bool:
    """Whether the script names a bore diameter; only the bored cylinder has one."""
    return any(_assigned_name(node) == "Di" for node in body)


def _bored_part(blind: bool) -> ast.stmt:
    """The one BuildPart statement `Scripts.build123d` writes for a through or a blind bore."""
    at, height = ("L - Hb", "Hb + 1") if blind else ("-1", "L + 2")
    align = "align=(Align.CENTER, Align.CENTER, Align.MIN)"
    return ast.parse(
        "with BuildPart() as part:\n"
        f"    Cylinder(D / 2, L, {align})\n"
        f"    with Locations((0, 0, {at})):\n"
        f"        Cylinder(Di / 2, {height}, {align}, mode=Mode.SUBTRACT)\n"
    ).body[0]


def _bored_module(body: list[ast.stmt]) -> dict[str, float]:
    """The bored cylinder script: D, L, Di and for a blind bore Hb, then exactly the part those names determine."""
    structure = ScriptRefused("the script does not have the exporter's structure")
    if len(body) < 3 or not _same(body[0], "from build123d import *"):
        raise structure
    *assignments, build, result = body[1:]
    values: dict[str, float] = {}
    for node in assignments:
        name = _assigned_name(node)
        if name is None or name in values or name not in {"D", "L", "Di", "Hb"}:
            raise _refuse(node)
        values[name] = _number(node.value)
    if not {"D", "L", "Di"} <= values.keys():
        raise structure
    if ast.dump(build) != ast.dump(_bored_part("Hb" in values)):
        raise _refuse(build)
    if not _same(result, "result = part.part"):
        raise _refuse(result)
    return values


def _is_slotted(body: list[ast.stmt]) -> bool:
    """Whether the script names a slot width; only the slotted plate has one."""
    return any(_assigned_name(node) == "sw" for node in body)


# The one BuildPart statement `Scripts.build123d` writes for a slotted plate.
_SLOT_PART = """
with BuildPart() as part:
    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))
    with BuildSketch(Plane.XY.offset(-1)):
        with Locations((ex + sl / 2, ey + sw / 2)):
            SlotOverall(sl, sw)
    extrude(amount=T + 2, mode=Mode.SUBTRACT)
"""


def _slot_module(body: list[ast.stmt]) -> dict[str, float]:
    """The slotted plate script: its seven numbers, then exactly the part."""
    structure = ScriptRefused("the script does not have the exporter's structure")
    if len(body) < 3 or not _same(body[0], "from build123d import *"):
        raise structure
    *assignments, build, result = body[1:]
    values: dict[str, float] = {}
    for node in assignments:
        name = _assigned_name(node)
        if name is None or name in values or name not in SLOT_NAMES:
            raise _refuse(node)
        values[name] = _number(node.value)
    if values.keys() != SLOT_NAMES:
        raise structure
    if not _same(build, _SLOT_PART):
        raise _refuse(build)
    if not _same(result, "result = part.part"):
        raise _refuse(result)
    return values


def _is_stepped(body: list[ast.stmt]) -> bool:
    """Whether the script names a step diameter; only the stepped shaft has one."""
    return any(SHAFT_NAME.fullmatch(_assigned_name(node) or "") for node in body)


def _shaft_part(steps: int) -> ast.stmt:
    """The one BuildPart statement `Scripts.build123d` writes for a shaft of this many steps."""
    lines = ["with BuildPart() as part:"]
    for k in range(1, steps + 1):
        cylinder = f"Cylinder(D_{k} / 2, l_{k}, align=(Align.CENTER, Align.CENTER, Align.MIN))"
        if k == 1:
            lines.append(f"    {cylinder}")
        else:
            below = " + ".join(f"l_{q}" for q in range(1, k))
            lines.append(f"    with Locations((0, 0, {below})):")
            lines.append(f"        {cylinder}")
    return ast.parse("\n".join(lines)).body[0]


def _shaft_module(body: list[ast.stmt]) -> dict[str, float]:
    """The stepped shaft script: D_k and l_k of two to eight steps, then exactly the part that many steps make."""
    structure = ScriptRefused("the script does not have the exporter's structure")
    if len(body) < 3 or not _same(body[0], "from build123d import *"):
        raise structure
    *assignments, build, result = body[1:]
    values: dict[str, float] = {}
    for node in assignments:
        name = _assigned_name(node)
        if name is None or name in values or not SHAFT_NAME.fullmatch(name):
            raise _refuse(node)
        values[name] = _number(node.value)
        # Halved in the script: a tiny number would reach the kernel as a cylinder of no size.
        if values[name] < MIN_SIZE_MM:
            raise _refuse(node)
    steps = len(values) // 2
    if steps < 2 or values.keys() != {f"{n}_{k}" for k in range(1, steps + 1) for n in "Dl"}:
        raise structure
    if ast.dump(build) != ast.dump(_shaft_part(steps)):
        raise _refuse(build)
    if not _same(result, "result = part.part"):
        raise _refuse(result)
    return values


def _is_bracket(body: list[ast.stmt]) -> bool:
    """Whether the script names a width along the bend; only the L-bracket has one."""
    return any(_assigned_name(node) == "Wd" for node in body)


# The one BuildPart statement `Scripts.build123d` writes for an L-bracket.
_BRACKET_PART = """
with BuildPart() as part:
    with BuildSketch():
        Polygon((0, 0), (A, 0), (A, t1), (t2, t1), (t2, B), (0, B), align=(Align.NONE, Align.NONE))
    extrude(amount=Wd)
"""


def _bracket_module(body: list[ast.stmt]) -> dict[str, float]:
    """The L-bracket script: its five numbers, then exactly the part."""
    structure = ScriptRefused("the script does not have the exporter's structure")
    if len(body) < 3 or not _same(body[0], "from build123d import *"):
        raise structure
    *assignments, build, result = body[1:]
    values: dict[str, float] = {}
    for node in assignments:
        name = _assigned_name(node)
        if name is None or name in values or name not in BRACKET_NAMES:
            raise _refuse(node)
        values[name] = _number(node.value)
        if values[name] < MIN_SIZE_MM:
            raise _refuse(node)
    if values.keys() != BRACKET_NAMES:
        raise structure
    # A leg that does not reach past the other makes the outline degenerate or cross itself. The exporter writes the
    # script at six decimals, which can take up to a millionth off a difference that is on the limit.
    least = MIN_SIZE_MM - 1.1e-6
    if values["A"] - values["t2"] < least or values["B"] - values["t1"] < least:
        raise ScriptRefused("a leg of the bracket does not reach past the other one")
    if not _same(build, _BRACKET_PART):
        raise _refuse(build)
    if not _same(result, "result = part.part"):
        raise _refuse(result)
    return values


def validate(source: str) -> tuple[ast.Module, dict[str, float]]:
    """Return the checked tree (compile that, not the text again) and the script's parameter values."""
    grammar = _Grammar()
    try:
        tree = ast.parse(source)
        bored = _is_bored(tree.body)
        slotted = not bored and _is_slotted(tree.body)
        stepped = not bored and not slotted and _is_stepped(tree.body)
        bracket = not bored and not slotted and not stepped and _is_bracket(tree.body)
        grid = not bored and not slotted and not stepped and not bracket and _is_hole_grid(tree.body)
        if sum(isinstance(node, ast.stmt) for node in ast.walk(tree)) > (MAX_GRID_STATEMENTS if grid else MAX_STATEMENTS):
            raise ScriptRefused("the script has too many statements")
        if bored:
            return tree, _bored_module(tree.body)
        if slotted:
            return tree, _slot_module(tree.body)
        if stepped:
            return tree, _shaft_module(tree.body)
        if bracket:
            return tree, _bracket_module(tree.body)
        if grid:
            return tree, _grid_module(tree.body)
        grammar.module(tree.body)
    except (SyntaxError, ValueError, RecursionError, MemoryError) as error:
        raise ScriptRefused(f"the script cannot be parsed: {type(error).__name__}") from error
    return tree, grammar.parameters


# ------------------------------------------------------------------ phone case

MAX_CASE_STATEMENTS = 96
MAX_CUTS = 12
"""`CaseSketch.MAX_CUTOUTS` (export module)."""
_CASE_NAMES = ["L", "W", "H", "fit", "wall", "lip", "lip_t", "corner"]
_MAY_BE_ZERO = frozenset({"lip", "corner"})
MIN_FIT_MM, MAX_FIT_MM = -0.5, 2.0
"""The clearances `CaseDesign` accepts; a negative one is written with a minus sign."""

# The fixed part of the case script, statement for statement. Only the numbers above it and the cut-outs vary.
_CASE_BODY = """
cav_l = L + 2 * fit
cav_w = W + 2 * fit
out_l = cav_l + 2 * wall
out_w = cav_w + 2 * wall
total_h = wall + H + 2 * fit + lip_t
cx = out_l / 2
cy = out_w / 2
open_l = cav_l - 2 * lip
open_w = cav_w - 2 * lip
outer_r = max(0.01, min(corner + fit + wall, min(out_l, out_w) / 2 - 0.01))
pocket_r = max(0.01, min(corner + fit, min(cav_l, cav_w) / 2 - 0.01))
open_r = max(0.01, min(max(0.01, corner + fit - lip), min(open_l, open_w) / 2 - 0.01))

with BuildPart() as part:
    with BuildSketch():
        with Locations((cx, cy)):
            RectangleRounded(out_l, out_w, outer_r)
    extrude(amount=total_h)
    with BuildSketch(Plane.XY.offset(wall)):
        with Locations((cx, cy)):
            RectangleRounded(cav_l, cav_w, pocket_r)
    extrude(amount=H + 2 * fit, mode=Mode.SUBTRACT)
    with BuildSketch(Plane.XY.offset(wall - 0.01)):
        with Locations((cx, cy)):
            RectangleRounded(open_l, open_w, open_r)
    extrude(amount=total_h + 1, mode=Mode.SUBTRACT)
"""

_XA, _XB = "cx - X1 - cut_margin", "cx - X0 + cut_margin"
_YA, _YB = "cy - Y1 - cut_margin", "cy - Y0 + cut_margin"
_SX, _SY = f"({_XB}) - ({_XA})", f"({_YB}) - ({_YA})"
_DEPTH = "wall + max(fit + 1, lip + 0.5)"
_THROUGH = f"({_DEPTH}) + 1"


def _cut(position: str, size: str) -> ast.stmt:
    align = "align=(Align.MIN, Align.MIN, Align.MIN), mode=Mode.SUBTRACT"
    return ast.parse(f"with Locations(({position})):\n    Box({size}, {align})").body[0]


# The five cut-outs the exporter can write; X0, X1, Y0 and Y1 stand for numbers from the sketch.
_CUTS = [
    _cut(f"{_XA}, {_YA}, -1", f"{_SX}, {_SY}, wall + 2"),
    _cut(f"cav_l + 2 * wall - ({_DEPTH}), {_YA}, wall", f"{_THROUGH}, {_SY}, total_h"),
    _cut(f"-1, {_YA}, wall", f"{_THROUGH}, {_SY}, total_h"),
    _cut(f"{_XA}, cav_w + 2 * wall - ({_DEPTH}), wall", f"{_SX}, {_THROUGH}, total_h"),
    _cut(f"{_XA}, -1, wall", f"{_SX}, {_THROUGH}, total_h"),
]
_HOLES = frozenset({"X0", "X1", "Y0", "Y1"})


def _signed(node: ast.AST) -> float | None:
    """A literal number, possibly with one minus sign, within the size limit; None for anything else."""
    sign = 1.0
    if isinstance(node, ast.UnaryOp) and isinstance(node.op, ast.USub):
        sign, node = -1.0, node.operand
    if isinstance(node, ast.Constant) and type(node.value) in (int, float):
        if 0 <= node.value <= MAX_VALUE_MM:
            return sign * float(node.value)
    return None


def _matches(pattern: object, node: object, found: dict[str, float]) -> bool:
    """Whether node is the pattern, where each hole of the pattern stands for one number, the same every time."""
    if isinstance(pattern, ast.Name) and pattern.id in _HOLES:
        value = _signed(node)
        return value is not None and found.setdefault(pattern.id, value) == value
    if type(pattern) is not type(node):
        return False
    if isinstance(pattern, ast.AST):
        return all(_matches(value, getattr(node, field, None), found) for field, value in ast.iter_fields(pattern))
    if isinstance(pattern, list):
        return len(pattern) == len(node) and all(_matches(p, n, found) for p, n in zip(pattern, node))
    return pattern == node


Box = tuple[tuple[float, float, float], tuple[float, float, float]]


def _clearance(node: ast.stmt) -> float:
    value = _signed(node.value)
    if value is None or not MIN_FIT_MM <= value <= MAX_FIT_MM:
        raise _refuse(node)
    return value


def _size(node: ast.stmt, name: str) -> float:
    """A number without a sign, above zero unless the name may be zero."""
    value = _signed(node.value)
    if value is None or isinstance(node.value, ast.UnaryOp) or (value == 0 and name not in _MAY_BE_ZERO):
        raise _refuse(node)
    return value


def _cut_box(node: ast.stmt, values: dict[str, float]) -> Box:
    """The low corner and size of the box that the cut-out statement removes."""
    for pattern in _CUTS:
        found: dict[str, float] = {}
        if _matches(pattern, node, found):
            break
    else:
        raise _refuse(node)
    if any(f"{a}0" in found and not found[f"{a}0"] < found[f"{a}1"] for a in "XY"):
        raise _refuse(node)
    wall, fit, margin = values["wall"], values["fit"], values["cut_margin"]
    total = wall + values["H"] + 2 * fit + values["lip_t"]
    out = [values["L"] + 2 * fit + 2 * wall, values["W"] + 2 * fit + 2 * wall]
    depth = wall + max(fit + 1, values["lip"] + 0.5)
    position = pattern.items[0].context_expr.args[0].elts
    low, size = [], []
    for axis, name in enumerate("XY"):
        if f"{name}0" in found:
            low.append(out[axis] / 2 - found[f"{name}1"] - margin)
            size.append(found[f"{name}1"] - found[f"{name}0"] + 2 * margin)
        else:
            # A notch through a side wall: from outside the case, at the low or at the high end of this axis.
            low.append(-1.0 if _signed(position[axis]) == -1 else out[axis] - depth)
            size.append(depth + 1)
    through_the_back = _signed(position[2]) == -1
    low.append(-1.0 if through_the_back else wall)
    size.append(wall + 2 if through_the_back else total)
    return tuple(low), tuple(size)


def _case_module(body: list[ast.stmt]) -> tuple[dict[str, float], list[Box]]:
    structure = ScriptRefused("the script does not have the exporter's structure")
    fixed = ast.parse(_CASE_BODY).body
    *assignments_expected, part_expected = fixed
    if not body or not _same(body[0], "from build123d import *"):
        raise structure
    names = [_assigned_name(node) for node in body[1:]]
    count = len(_CASE_NAMES) + (names[len(_CASE_NAMES) : len(_CASE_NAMES) + 1] == ["cut_margin"])
    expected_names = [*_CASE_NAMES, "cut_margin"][:count]
    if names[:count] != expected_names or len(body) != 1 + count + len(fixed) + 1:
        raise structure
    values = {}
    for name, node in zip(expected_names, body[1 : 1 + count]):
        value = _clearance(node) if name == "fit" else _size(node, name)
        values[name] = value
    *assignments, part, result = body[1 + count :]
    for node, wanted in zip(assignments, assignments_expected):
        if ast.dump(node) != ast.dump(wanted):
            raise _refuse(node)
    if not (isinstance(part, ast.With) and [ast.dump(i) for i in part.items] == [ast.dump(i) for i in part_expected.items]):
        raise _refuse(part)
    shell, cuts = part.body[: len(part_expected.body)], part.body[len(part_expected.body) :]
    if [ast.dump(n) for n in shell] != [ast.dump(n) for n in part_expected.body]:
        raise _refuse(part)
    if len(cuts) > (MAX_CUTS if "cut_margin" in values else 0):
        raise ScriptRefused("the script has cut-outs it cannot have")
    if not _same(result, "result = part.part"):
        raise _refuse(result)
    return values, [_cut_box(node, values) for node in cuts]


def validate_case(source: str) -> tuple[ast.Module, dict[str, float], list[Box]]:
    """Return the checked tree, the script's numbers and the boxes its cut-outs remove."""
    try:
        tree = ast.parse(source)
        if sum(isinstance(node, ast.stmt) for node in ast.walk(tree)) > MAX_CASE_STATEMENTS:
            raise ScriptRefused("the script has too many statements")
        values, cuts = _case_module(tree.body)
    except (SyntaxError, ValueError, RecursionError, MemoryError) as error:
        raise ScriptRefused(f"the script cannot be parsed: {type(error).__name__}") from error
    return tree, values, cuts


# ------------------------------------------------------------------ fit coupon

_COUPON_NAMES = ["W", "H", "wall", "lip", "lip_t", "corner", "straight", "gap", "hole"]
_COUPON_FIXED = {"straight": STRAIGHT_MM, "gap": GAP_MM, "hole": HOLE_MM}
MAX_COUPON_STATEMENTS = 256


def _coupon_piece(k: int) -> str:
    """The statements `Scripts.fitCouponBuild123d` writes inside BuildPart for piece k."""

    def sketch(shape: str, length: str, plane: str = "") -> str:
        return (f"    with BuildSketch({plane}):\n"
                f"        with Locations((x_{k} + s_{k}, w_{k} / 2)):\n"
                f"            RectangleRounded({shape})\n"
                f"        with Locations((x_{k}, 0)):\n"
                f"            Rectangle({length}, w_{k}, align=(Align.MIN, Align.MIN), mode=Mode.INTERSECT)\n")

    height = f"wall + H + 2 * fit_{k} + lip_t"
    length = f"2 * s_{k} - 2 * wall"
    cavity = f"w_{k} - 2 * wall"
    text = sketch(f"2 * s_{k}, w_{k}, corner + fit_{k} + wall", f"s_{k}")
    text += f"    extrude(amount={height})\n"
    text += sketch(f"{length}, {cavity}, max(0.01, corner + fit_{k})", f"s_{k} + 1", "Plane.XY.offset(wall)")
    text += f"    extrude(amount=H + 2 * fit_{k}, mode=Mode.SUBTRACT)\n"
    text += sketch(f"{length} - 2 * lip, {cavity} - 2 * lip, max(0.01, corner + fit_{k} - lip)", f"s_{k} + 1",
                   "Plane.XY.offset(wall - 0.01)")
    text += f"    extrude(amount={height} + 1, mode=Mode.SUBTRACT)\n"
    for index in range(k):
        dx, dy = hole_inset(index)
        text += (f"    with Locations((x_{k} + s_{k} - {dx:g}, w_{k} / 2 + {dy:g}, -1)):\n"
                 "        Cylinder(hole / 2, wall + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n")
    return text


def _coupon_body(pieces: int) -> str:
    """Everything after the numbers, for this many pieces."""
    numbers = range(1, pieces + 1)
    text = ""
    for k in numbers:
        text += f"s_{k} = corner + fit_{k} + wall + straight\n"
        text += f"w_{k} = W + 2 * fit_{k} + 2 * wall\n"
        text += "x_1 = 0\n" if k == 1 else f"x_{k} = x_{k - 1} + s_{k - 1} + gap\n"
    text += "with BuildPart() as part:\n" + "".join(map(_coupon_piece, numbers))
    return text + "result = part.part\n"


def _coupon_module(body: list[ast.stmt]) -> tuple[dict[str, float], list[float]]:
    structure = ScriptRefused("the script does not have the exporter's structure")
    if not body or not _same(body[0], "from build123d import *"):
        raise structure
    names = [_assigned_name(node) for node in body[1:]]
    pieces = 0
    while names[len(_COUPON_NAMES) + pieces : len(_COUPON_NAMES) + pieces + 1] == [f"fit_{pieces + 1}"]:
        pieces += 1
    if names[: len(_COUPON_NAMES)] != _COUPON_NAMES or not MIN_PIECES <= pieces <= MAX_PIECES:
        raise structure
    count = len(_COUPON_NAMES) + pieces
    values = {}
    for name, node in zip(_COUPON_NAMES, body[1:]):
        values[name] = _size(node, name)
        # A profile cannot ask for a coupon without a lip.
        if (name == "lip" and values[name] == 0) or name in _COUPON_FIXED and values[name] != _COUPON_FIXED[name]:
            raise _refuse(node)
    fits = [_clearance(node) for node in body[1 + len(_COUPON_NAMES) : 1 + count]]
    if any(not a < b for a, b in zip(fits, fits[1:])):
        raise ScriptRefused("the clearances of the coupon do not increase")
    rest = body[1 + count :]
    if [ast.dump(n) for n in rest] != [ast.dump(n) for n in ast.parse(_coupon_body(pieces)).body]:
        raise structure
    return values, fits


def validate_coupon(source: str) -> tuple[ast.Module, dict[str, float], list[float]]:
    """Return the checked tree, the script's numbers and its clearances."""
    try:
        tree = ast.parse(source)
        if sum(isinstance(node, ast.stmt) for node in ast.walk(tree)) > MAX_COUPON_STATEMENTS:
            raise ScriptRefused("the script has too many statements")
        values, fits = _coupon_module(tree.body)
    except (SyntaxError, ValueError, RecursionError, MemoryError) as error:
        raise ScriptRefused(f"the script cannot be parsed: {type(error).__name__}") from error
    return tree, values, fits
