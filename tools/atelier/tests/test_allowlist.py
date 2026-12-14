import pytest

from atelier.allowlist import ScriptRefused, validate
from conftest import DATA

SCRIPTS = {p.parent.name: p.read_text() for p in DATA.glob("*/*_build123d.py")}


@pytest.mark.parametrize("name", sorted(SCRIPTS))
def test_accepts_what_the_exporter_emits(name):
    _, parameters = validate(SCRIPTS[name])
    assert parameters and all(value > 0 for value in parameters.values())


def test_plate_parameters_and_assumed_ey():
    _, parameters = validate(SCRIPTS["plate"])
    assert parameters == {"L": 60.12, "W": 40.05, "T": 6, "d": 8.01, "ex": 10.985, "px": 20.03, "ey": 10.985}
    assert "ey + py" in SCRIPTS["plate_ey_py"]


PLATE = SCRIPTS["plate"]
HOLES = "hole_points = [(ex, ey, -1)"

HOSTILE = {
    "import os": PLATE + "\nimport os\n",
    "import build123d module": PLATE.replace("from build123d import *", "import build123d"),
    "other star import": PLATE.replace("from build123d import *", "from os import *"),
    "relative import": PLATE.replace("from build123d import *", "from .build123d import *"),
    "second import": PLATE + "\nfrom os import system\n",
    "open a file": PLATE + "\nopen('/etc/passwd')\n",
    "builtins name": PLATE.replace("L = 60.12", "L = __builtins__"),
    "dunder import": PLATE.replace("L = 60.12", "L = __import__('os')"),
    "attribute escape": PLATE.replace("result = part.part", "result = part.part.__class__"),
    "attribute chain": PLATE.replace("result = part.part", "result = part._obj"),
    "call in value": PLATE.replace("T = 6 ", "T = max(6, 1) "),
    "power": PLATE.replace("T = 6 ", "T = 9**9**9 "),
    "string value": PLATE.replace("T = 6 ", "T = 'x' "),
    "bool value": PLATE.replace("T = 6 ", "T = True "),
    "infinite value": PLATE.replace("T = 6 ", "T = 1e999 "),
    "huge value": PLATE.replace("T = 6 ", "T = 1e9 "),
    "negative value": PLATE.replace("T = 6 ", "T = -6 "),
    "rebinding Box": PLATE.replace("T = 6 ", "Box = 6 "),
    "rebinding part": PLATE.replace("T = 6 ", "part = 6 "),
    "unknown parameter": PLATE.replace("T = 6 ", "system = 6 "),
    "parameter assigned twice": PLATE.replace("T = 6 ", "L = 6 "),
    "alias other than ey = ex": PLATE.replace("px = 20.03", "px = ex"),
    "list repetition": PLATE.replace(HOLES, "hole_points = [0] * 1000000000\nx = [(ex, ey, -1)"),
    "comprehension": PLATE.replace(HOLES, "hole_points = [(ex, ey, -1) for _ in range(10**9)] + [(ex, ey, -1)"),
    "call in hole point": PLATE.replace("(ex, ey, -1)", "(exit(), ey, -1)"),
    "undefined name in hole point": PLATE.replace("(ex, ey, -1)", "(open, ey, -1)"),
    "loop": PLATE + "\nwhile True:\n    pass\n",
    "function": PLATE + "\ndef f():\n    pass\n",
    "decorator": PLATE + "\n@print\nclass C:\n    pass\n",
    "other callee": PLATE.replace("Box(L, W, T,", "eval(L, W, T,"),
    "method callee": PLATE.replace("Box(L, W, T,", "Box.make(L, W, T,"),
    "extra keyword": PLATE.replace("mode=Mode.SUBTRACT", "mode=Mode.SUBTRACT, label=ex"),
    "double star": PLATE.replace("mode=Mode.SUBTRACT", "**part"),
    "other mode": PLATE.replace("Mode.SUBTRACT", "Mode.__dict__"),
    "other context manager": PLATE.replace("with BuildPart() as part:", "with open('x') as part:"),
    "trailing statement": PLATE + "\npart\n",
    "no result": PLATE.replace("result = part.part", ""),
    "syntax error": PLATE + "\n(",
    "null byte": PLATE + "\0",
    "too many statements": PLATE.replace("    with Locations", "    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))\n" * 60 + "    with Locations"),
    "too many hole points": PLATE.replace("hole_points = [", "hole_points = [" + "(ex, ey, -1), " * 20),
    "deep nesting": PLATE + "\nx = " + "-" * 100000 + "1\n",
}


@pytest.mark.parametrize("name", sorted(HOSTILE))
def test_refuses(name):
    assert HOSTILE[name] != PLATE, "the mutation did not apply"
    with pytest.raises(ScriptRefused):
        validate(HOSTILE[name])
