import pytest

from atelier.allowlist import ScriptRefused, validate
from atelier.geometry import part_for

GRID = {"L": 60.0, "W": 40.0, "T": 4.0, "d": 5.0, "ex": 10.0, "ey": 9.0, "px": 40.0, "py": 20.0}
HOLES = {f"{n}_{i}_{j}": v for i in (0, 1) for j in (0, 1)
         for n, v in (("x", 10.0 + 40.0 * i), ("y", 9.0 + 20.0 * j), ("d", 5.0))}


def test_per_hole_parameters_that_agree_with_the_grid_are_accepted():
    assert part_for("rect_plate_4_holes", GRID | HOLES).volume == part_for("rect_plate_4_holes", GRID).volume


@pytest.mark.parametrize("name", sorted(HOLES))
def test_a_per_hole_parameter_that_disagrees_is_refused(name):
    with pytest.raises(ValueError, match=name):
        part_for("rect_plate_4_holes", GRID | HOLES | {name: HOLES[name] + 0.01})


def test_an_unknown_parameter_is_still_refused():
    with pytest.raises(ValueError):
        part_for("rect_plate_4_holes", GRID | {"x_2_0": 1.0})


SCRIPT = """from build123d import *
L = 60
{name} = 9.5
with BuildPart() as part:
    Box(L, L, L, align=(Align.MIN, Align.MIN, Align.MIN))
result = part.part
"""


def test_the_script_may_list_a_per_hole_value():
    assert validate(SCRIPT.format(name="x_1_0"))[1]["x_1_0"] == 9.5


@pytest.mark.parametrize("name", ["x_2_0", "z_0_0", "x_0_0_0", "__import__"])
def test_no_other_extra_name_is_accepted(name):
    with pytest.raises(ScriptRefused):
        validate(SCRIPT.format(name=name))
