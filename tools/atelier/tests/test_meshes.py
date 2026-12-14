import numpy as np
import pytest

from atelier import meshes
from atelier.geometry import part_for
from atelier.surfaces import triangles_off_the_part
from conftest import DATA

PARAMETERS = {
    "plate": ("rect_plate_4_holes", {"L": 60.12, "W": 40.05, "T": 6, "d": 8.01, "ex": 10.985, "px": 20.03}),
    "plate_ey_py": ("rect_plate_4_holes", {"L": 60.12, "W": 40.05, "T": 6, "d": 8.01, "ex": 10.985, "px": 20.03, "ey": 9.5, "py": 19.25}),
    "block": ("rect_block", {"L": 80.12, "W": 50.02, "H": 25.4}),
    "cylinder": ("cylinder", {"D": 30.01, "L": 100.03}),
}


def device_mesh(name):
    return meshes.read_stl((DATA / name / "ir-0001.stl").read_bytes())


@pytest.mark.parametrize("name", sorted(PARAMETERS))
def test_device_meshes_lie_on_their_template(name):
    part, mesh = part_for(*PARAMETERS[name]), device_mesh(name)
    assert triangles_off_the_part(part, mesh.vertices, mesh.triangles, 0.01) == 0
    assert mesh.area() == pytest.approx(part.area, rel=0.002)


@pytest.mark.parametrize("name, change", [("plate", "d"), ("plate", "ex"), ("plate", "T"), ("cylinder", "D"), ("block", "H")])
def test_a_wrong_size_leaves_the_surface(name, change):
    template, parameters = PARAMETERS[name]
    part, mesh = part_for(template, parameters | {change: parameters[change] + 0.1}), device_mesh(name)
    assert triangles_off_the_part(part, mesh.vertices, mesh.triangles, 0.01) > 0


def test_a_lid_over_a_bore_is_off_the_surface():
    part = part_for(*PARAMETERS["plate"])
    x, y, r = part.bores[0][0], part.bores[0][1], part.radius
    lid = np.array([[x + r, y, 6], [x - r, y, 6], [x, y + r, 6]])
    assert triangles_off_the_part(part, lid, np.array([[0, 1, 2]]), 0.01) == 1


def test_triangle_limit(monkeypatch):
    monkeypatch.setattr(meshes, "MAX_TRIANGLES", 11)
    with pytest.raises(meshes.MeshError, match="triangles"):
        meshes.read_stl((DATA / "block" / "ir-0001.stl").read_bytes())
    with pytest.raises(meshes.MeshError, match="triangles"):
        meshes.read_3mf((DATA / "block" / "ir-0001.3mf").read_bytes())
