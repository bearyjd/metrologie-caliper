"""The plate with a through slot (`slot_plate`): geometry rules, the script allow-list, surfaces and builds."""

import math
import struct

import numpy as np
import pytest

from atelier.allowlist import ScriptRefused, validate
from atelier.geometry import as_scripted, part_for
from atelier.surfaces import triangles_off_the_part, triangles_off_the_slot
from atelier.verify import Verifier
from atelier.checks import Checks
from atelier.meshes import Mesh
from conftest import DATA

SLOTTED = "slot_plate"
SLOT = {"L": 72.4, "W": 38.6, "T": 4.2, "sw": 6.8, "sl": 31.4, "ex": 14.6, "ey": 11.3}
SCRIPT = (DATA / "slot" / "ir-0001_build123d.py").read_text()


def test_volume_area_and_assumed_shape():
    part = part_for(SLOTTED, SLOT)
    mouth = (31.4 - 6.8) * 6.8 + math.pi * 3.4**2
    assert part.volume == pytest.approx((72.4 * 38.6 - mouth) * 4.2)
    box = 2 * (72.4 * 38.6 + 72.4 * 4.2 + 38.6 * 4.2)
    assert part.area == pytest.approx(box - 2 * mouth + (2 * (31.4 - 6.8) + math.pi * 6.8) * 4.2)
    assert part.lower == (0, 0, 0) and part.upper == (72.4, 38.6, 4.2) and part.radius == 3.4
    assert part.assumed == ["slot with semicircular ends, straight along x and through the plate (not measured)"]


@pytest.mark.parametrize("parameters", [
    {k: v for k, v in SLOT.items() if k != "ey"}, SLOT | {"d": 4.0},
])
def test_a_parameter_set_of_another_shape_is_refused(parameters):
    with pytest.raises(ValueError, match="cannot have"):
        part_for(SLOTTED, parameters)


@pytest.mark.parametrize("change, message", [
    ({"sl": 6.8}, "longer"), ({"sl": 5.0}, "longer"), ({"ex": 41.0}, "inside"), ({"ey": 31.8}, "inside"),
    ({"ex": 0.0009}, "inside"), ({"ey": 0.0009}, "inside"), ({"sw": 0.0009}, "narrower"),
    ({"T": 0.0000004}, "thickness is below the design limit"), ({"T": 0.0009}, "thickness is below the design limit"),
])
def test_impossible_sizes_are_refused(change, message):
    with pytest.raises(ValueError, match=message):
        part_for(SLOTTED, SLOT | change)


@pytest.mark.parametrize("change", [
    {"L": 9000.0, "ey": 0.001}, {"W": 8193.0, "sw": 0.0016, "ey": 8192.00053},
])
def test_a_part_too_large_for_its_thinnest_feature_in_an_stl_is_refused(change):
    with pytest.raises(ValueError, match="single-precision"):
        part_for(SLOTTED, SLOT | change)


@pytest.mark.parametrize("change", [{"L": 2000.0, "ey": 0.001}, {"L": 9000.0}])
def test_a_large_part_whose_features_an_stl_can_hold_is_accepted(change):
    assert part_for(SLOTTED, SLOT | change).upper[0] == change["L"]


def test_a_thickness_on_the_design_limit_is_accepted():
    assert part_for(SLOTTED, SLOT | {"T": 0.001}).upper[2] == 0.001


def _solid(values, x, y, z):
    r = values["sw"] / 2
    first, last = values["ex"] + r, values["ex"] + values["sl"] - r
    in_slot = math.hypot(x - min(max(x, first), last), y - values["ey"] - r) < r
    return 0 < x < values["L"] and 0 < y < values["W"] and 0 < z < values["T"] and not in_slot


@pytest.mark.parametrize("change", [
    {}, {"ex": 0.001}, {"ey": 0.001}, {"ex": 40.999}, {"ey": 31.799}, {"sl": 6.801}, {"sw": 0.002}, {"T": 0.01},
])
def test_probes_stay_on_their_side_of_every_surface(change):
    values = SLOT | change
    part = part_for(SLOTTED, values)
    assert all(_solid(values, *p) for p in part.solid), [p for p in part.solid if not _solid(values, *p)]
    assert not any(_solid(values, *p) for p in part.empty), [p for p in part.empty if _solid(values, *p)]


def test_the_probes_tell_a_rounded_end_from_a_square_one():
    part = part_for(SLOTTED, SLOT)
    inside_the_rectangle = [p for p in part.solid if 14.6 < p[0] < 46.0 and 11.3 < p[1] < 18.1]
    assert len(inside_the_rectangle) == 4


def _off(part, points):
    return triangles_off_the_part(part, np.array(points, dtype=float), np.array([[0, 1, 2]]), 0.01)


def test_only_the_faces_of_the_obround_count():
    part = part_for(SLOTTED, SLOT)
    # A straight wall and a sliver of the near end.
    assert _off(part, [[20, 11.3, 0], [40, 11.3, 0], [40, 11.3, 4.2]]) == 0
    arc = [[18.0 - 3.4 * math.cos(a), 14.7 + 3.4 * math.sin(a), z] for a, z in ((0, 0), (0.05, 0), (0, 4.2))]
    assert _off(part, arc) == 0
    # A square end, a wall across the mouth, and the far half of an end circle inside the slot.
    assert _off(part, [[14.6, 11.3, 0], [14.6, 18.1, 0], [14.6, 18.1, 4.2]]) == 1
    assert _off(part, [[20, 14.7, 0], [40, 14.7, 0], [40, 14.7, 4.2]]) == 1
    inner = [[18.0 + 3.4 * math.cos(a), 14.7 + 3.4 * math.sin(a), z] for a, z in ((0, 0), (0.05, 0), (0, 4.2))]
    assert _off(part, inner) == 1
    # A lid over the mouth.
    assert _off(part, [[20, 12, 4.2], [30, 12, 4.2], [30, 17, 4.2]]) == 1


def _thin(part, points):
    return triangles_off_the_slot(part, np.array(points, dtype=float), np.array([[0, 1, 2]]), 0.01)


def test_a_floor_thinner_than_the_face_tolerance_is_not_the_bottom_face():
    part = part_for(SLOTTED, SLOT | {"sw": 0.002})
    floor = [[20, 11.3, 0.005], [40, 11.3, 0.005], [40, 11.302, 0.005]]
    assert _off(part, floor) == 0  # within the face tolerance of z = 0
    assert _thin(part, floor) == 1


def test_a_cut_through_a_web_thinner_than_the_face_tolerance_is_found():
    part = part_for(SLOTTED, SLOT | {"ey": 0.001})
    side_of_the_cut = [[25, 0, 0], [25, 0.001, 0], [25, 0, 4.2]]
    assert _off(part, side_of_the_cut) == 0
    assert _thin(part, side_of_the_cut) == 1
    near = part_for(SLOTTED, SLOT | {"ex": 0.001})
    assert _thin(near, [[0, 14.7, 0], [0.001, 14.7, 0], [0.001, 14.7, 4.2]]) == 1


def test_a_chord_of_a_round_end_stays_on_a_thin_slotted_plate():
    part = part_for(SLOTTED, SLOT | {"ex": 0.001})
    cx, cy, r, step = 3.401, 14.7, 3.4, 0.1
    a, b = ([cx - r * math.cos(t), cy + r * math.sin(t)] for t in (0.3, 0.3 + step))
    assert r * (1 - math.cos(step / 2)) > 0.001  # it sags further than the web is wide
    assert _thin(part, [[*a, 0], [*b, 0], [*b, 4.2]]) == 0  # the wall of the end
    assert _thin(part, [[*a, 4.2], [*b, 4.2], [0, 16.0, 4.2]]) == 0  # the face around its mouth


def test_the_verifier_refuses_a_mesh_off_by_less_than_the_face_tolerance():
    values = SLOT | {"sw": 0.002}
    checks = Checks()
    floor = np.array([[20, 11.3, 0.005], [40, 11.3, 0.005], [40, 11.302, 0.005]], dtype=float)
    Verifier(checks, part_for(SLOTTED, values), None).mesh("device_stl", Mesh(floor, np.array([[0, 1, 2]])), False)
    assert [r["passed"] for r in checks.results if r["name"] == "surface within the thinnest feature"] == [False]


def test_the_expected_amounts_follow_the_scripts_own_values():
    exact = SLOT | {"T": 0.4000004}
    scripted = as_scripted(part_for(SLOTTED, exact), exact | {"T": 0.4})
    assert scripted.volume == pytest.approx(part_for(SLOTTED, SLOT | {"T": 0.4}).volume, rel=1e-12)
    assert scripted.area == pytest.approx(part_for(SLOTTED, SLOT | {"T": 0.4}).area, rel=1e-12)


def test_the_script_of_the_exporter_is_allowed():
    assert validate(SCRIPT)[1] == SLOT


SKETCH = "    with BuildSketch(Plane.XY.offset(-1)):\n"
AT = "        with Locations((ex + sl / 2, ey + sw / 2)):\n"
SLOT_LINE = "            SlotOverall(sl, sw)\n"
CUT = "    extrude(amount=T + 2, mode=Mode.SUBTRACT)\n"
HOSTILE = {
    "import": SCRIPT + "\nimport os\n",
    "open": SCRIPT.replace("result = part.part", "open('/etc/passwd')\nresult = part.part"),
    "call in a position": SCRIPT.replace("ex + sl / 2", "exit()"),
    "builtin in a position": SCRIPT.replace("ey + sw / 2", "open"),
    "other position": SCRIPT.replace("ex + sl / 2", "ex + sl"),
    "power": SCRIPT.replace("sl / 2", "sl ** 2"),
    "other plane": SCRIPT.replace("offset(-1)", "offset(-2)"),
    "call as the plane": SCRIPT.replace("Plane.XY.offset(-1)", "open('x')"),
    "attribute as the plane": SCRIPT.replace("Plane.XY", "Plane.__class__"),
    "sides swapped": SCRIPT.replace("SlotOverall(sl, sw)", "SlotOverall(sw, sl)"),
    "rotated": SCRIPT.replace("SlotOverall(sl, sw)", "SlotOverall(sl, sw, 90)"),
    "other shape": SCRIPT.replace("SlotOverall", "Rectangle"),
    "repetition": SCRIPT.replace("SlotOverall(sl, sw)", "SlotOverall([0] * 1000000000, sw)"),
    "not subtracted": SCRIPT.replace(", mode=Mode.SUBTRACT", ""),
    "other depth": SCRIPT.replace("T + 2", "T + 1000000000"),
    "slot dropped": SCRIPT.replace(SKETCH + AT + SLOT_LINE + CUT, ""),
    "slot twice": SCRIPT.replace(SKETCH + AT + SLOT_LINE + CUT, (SKETCH + AT + SLOT_LINE + CUT) * 2),
    "two contexts": SCRIPT.replace("offset(-1)):", "offset(-1)), open('x'):"),
    "extra statement in the sketch": SCRIPT.replace(SLOT_LINE, SLOT_LINE + "            exit()\n"),
    "attribute": SCRIPT.replace("result = part.part", "result = part.part.__class__"),
    "unknown name": SCRIPT.replace("L = 72.4", "L = 72.4\nz = 1"),
    "name of another shape": SCRIPT.replace("L = 72.4", "L = 72.4\nd = 1"),
    "name twice": SCRIPT.replace("L = 72.4", "L = 72.4\nL = 72.4"),
    "value is a call": SCRIPT.replace("sl = 31.4", "sl = __import__('os')"),
    "value is huge": SCRIPT.replace("sl = 31.4", "sl = 10 ** 100"),
    "value missing": SCRIPT.replace("ey = 11.3  #", "#"),
    "too many statements": SCRIPT.replace("result = part.part", "result = part.part\n" * 80),
}


@pytest.mark.parametrize("script", HOSTILE.values(), ids=HOSTILE.keys())
def test_anything_else_is_refused(script):
    assert script != SCRIPT
    with pytest.raises(ScriptRefused):
        validate(script)


def test_the_bundle_of_the_exporter_passes(bundle, build):
    run = build(bundle("slot"))
    assert run.code == 0, run.failed()
    assert run.report["passed"] and run.report["outputs"] == ["ir-0001.step", "ir-0001.3mf"]


def test_a_script_that_disagrees_with_export_json_fails(bundle, build):
    copy = bundle("slot")
    copy.script = copy.script.replace("ex = 14.6", "ex = 14.7")
    run = build(copy, expected=False)
    assert run.code == 1
    assert ("parameters", "script matches export.json") in run.failed()


def test_a_device_mesh_with_the_slot_elsewhere_fails(bundle, build):
    copy = bundle("slot")
    stl = bytearray(copy.read("ir-0001.stl"))
    moved = 0
    for triangle in range(int.from_bytes(stl[80:84], "little")):
        for corner in range(3):
            at = 84 + 50 * triangle + 12 + 12 * corner
            x, y = struct.unpack_from("<2f", stl, at)
            if 0 < x < 72.0 and 0 < y < 38.0:
                struct.pack_into("<f", stl, at, x + 0.05)
                moved += 1
    assert moved
    copy.write("ir-0001.stl", bytes(stl))
    run = build(copy, expected=False)
    assert run.code == 1
    assert ("device_stl", "surface on the template") in run.failed()


def test_every_web_at_the_design_limit_passes(bundle, build):
    run = build(bundle("slot_webs"))
    assert run.code == 0, run.failed()


def test_the_empty_probes_at_the_ends_clear_the_sag_of_a_mesh_however_thin_the_web():
    part = part_for(SLOTTED, SLOT | {"ex": 0.001})
    near, far = 0.001, 0.001 + 31.4
    depths = [min(x - near, far - x) for x, y, z in part.empty if y == pytest.approx(14.7) and near < x < far]
    assert min(depths) > 0.005
