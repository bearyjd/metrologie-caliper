"""Allow-list for the build123d script of a bundle.

The grammar is the one `Scripts.build123d` (export module) emits, nothing more. Every statement is matched
against it; anything else is refused, so the script cannot reach builtins, attributes or other imports.
"""

import ast
import math
import re

PARAMETER_NAMES = frozenset({"L", "W", "H", "T", "D", "d", "ex", "ey", "px", "py"})
# The 2x2 plate also lists the engine's per-hole values; no other name matches.
HOLE_PARAMETER_NAME = re.compile(r"[xyd]_[01]_[01]")
MAX_VALUE_MM = 10_000.0
# The exporter emits about two dozen statements and four hole points.
MAX_STATEMENTS = 64
MAX_HOLE_POINTS = 16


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
        if math.isfinite(node.value) and 0 < node.value <= MAX_VALUE_MM:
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


def validate(source: str) -> tuple[ast.Module, dict[str, float]]:
    """Return the checked tree (compile that, not the text again) and the script's parameter values."""
    grammar = _Grammar()
    try:
        tree = ast.parse(source)
        if sum(isinstance(node, ast.stmt) for node in ast.walk(tree)) > MAX_STATEMENTS:
            raise ScriptRefused("the script has too many statements")
        grammar.module(tree.body)
    except (SyntaxError, ValueError, RecursionError, MemoryError) as error:
        raise ScriptRefused(f"the script cannot be parsed: {type(error).__name__}") from error
    return tree, grammar.parameters
