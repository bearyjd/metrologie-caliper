import io
import json
import re
import zipfile

import pytest
from build123d import import_step
from lib3mf import get_wrapper

from atelier.__main__ import main
from conftest import DATA

NAMES = ["plate", "plate_ey_py", "block", "cylinder"]
SUBJECTS = {"parameters", "brep", "device_stl", "device_3mf", "atelier_3mf"}


@pytest.mark.parametrize("name", NAMES)
def test_golden_bundle_succeeds(bundle, build, name):
    run = build(bundle(name))
    assert run.code == 0, run.failed()
    report = run.report
    assert report["passed"] is True
    assert report["title"] == "geometry consistency, not verification of the part"
    assert {c["subject"] for c in report["checks"]} == SUBJECTS
    assert report["sandbox"] in {"bwrap", "none"}
    assert (run.out / "ir-0001.step").is_file() and (run.out / "ir-0001.3mf").is_file()


def test_expected_file_is_optional(bundle, build):
    run = build(bundle("block"), expected=False)
    assert run.code == 0, run.failed()
    assert not any(c["name"].startswith("expected") for c in run.report["checks"])


def _metadata(path):
    model = get_wrapper().CreateModel()
    model.QueryReader("3mf").ReadFromFile(str(path))
    group = model.GetMetaDataGroup()
    entries = [group.GetMetaData(i) for i in range(group.GetMetaDataCount())]
    return {e.GetName(): e.GetValue() for e in entries}


def _step_description(path):
    text = path.read_text()
    return re.search(r"FILE_DESCRIPTION\(\((.*?)\),'2;1'\);", text, re.S).group(1)


def test_provenance_travels_with_every_output(bundle, build):
    run = build(bundle("plate"))
    report, meta, step = run.report, _metadata(run.out / "ir-0001.3mf"), _step_description(run.out / "ir-0001.step")
    export_id = json.loads((DATA / "plate" / "export.json").read_text())["exportId"]

    assert report["exportId"] == export_id and meta["exportId"] == export_id and export_id in step

    assert report["placeholderUncertainty"] is True
    assert report["placeholderParameters"] == ["L", "W", "T", "d", "ex", "px"]
    assert meta["placeholderUncertainty"] == "yes: L, W, T, d, ex, px"
    assert "placeholder uncertainty: yes: L, W, T, d, ex, px" in step

    for text in ("EQUAL_DIAMETER on d (UNTESTED)", "ey = ex"):
        assert any(text in a for a in report["assumed"]), text
        assert text in meta["assumed"] and text in step

    assert report["dataOrigin"] == {
        "readingSources": ["INSTRUMENT"],
        "instruments": ["Simulated fixture caliper 0.01 mm (FIXTURE-0001)"],
    }
    for text in ("INSTRUMENT", "FIXTURE-0001"):
        assert text in meta["dataOrigin"] and text in step

    assert len(import_step(run.out / "ir-0001.step").solids()) == 1


def test_no_placeholder_and_nothing_assumed_is_said(bundle, build):
    run = build(bundle("cylinder"))
    assert run.report["placeholderParameters"] == []
    assert run.report["assumed"] == []
    meta = _metadata(run.out / "ir-0001.3mf")
    assert meta["assumed"] == "none listed"
    # The model cites no placeholder budget, but the export's readings do: export.json says so and it is carried on.
    assert run.report["placeholderUncertainty"] is True
    assert meta["placeholderUncertainty"] == "yes: readings only, no model parameter"


MUTATIONS = [
    ("plate", "L"), ("plate", "W"), ("plate", "T"), ("plate", "d"), ("plate", "ex"), ("plate", "px"),
    ("plate_ey_py", "ey"), ("plate_ey_py", "py"),
    ("block", "L"), ("block", "W"), ("block", "H"),
    ("cylinder", "D"), ("cylinder", "L"),
]


def mutate(script, name):
    mutated, count = re.subn(rf"^{name} = ([0-9.]+)", lambda m: f"{name} = {float(m[1]) + 0.1:.6f}", script, flags=re.M)
    assert count == 1
    return mutated


@pytest.mark.parametrize("name, parameter", MUTATIONS)
def test_each_wrong_parameter_is_caught_by_the_geometry(bundle, build, name, parameter):
    copy = bundle(name)
    copy.script = mutate(copy.script, parameter)
    run = build(copy)
    assert run.code == 1
    assert run.report["passed"] is False
    failed = run.failed()
    assert ("parameters", "script matches export.json") in failed
    assert any(subject == "brep" for subject, _ in failed), failed
    assert any(subject == "atelier_3mf" for subject, _ in failed), failed
    assert not any(subject.startswith("device") for subject, _ in failed), failed


def test_wrong_expression_is_caught(bundle, build):
    """An allow-listed script that puts a row in the wrong place keeps bounding box and volume: only probes see it."""
    copy = bundle("plate_ey_py")
    copy.script = copy.script.replace("ey + py", "ex + py")
    run = build(copy)
    assert run.code == 1
    assert ("brep", "feature probes") in run.failed()
    assert ("brep", "volume") not in run.failed()


@pytest.mark.parametrize("delta, code", [(0.0014, 0), (0.0016, 1)])
def test_expected_parameter_tolerance(bundle, build, tmp_path, delta, code):
    copy = bundle("block")
    expected = json.loads(copy.expected.read_text())
    expected["parameters"]["L"] += delta
    path = tmp_path / "expected.json"
    path.write_text(json.dumps(expected))
    assert build(copy, expected=path).code == code


@pytest.mark.parametrize(
    "change, failing",
    [
        (lambda e: e["parameters"].update(H=26.0), "expected parameters"),
        (lambda e: e["parameters"].update(Q=1.0), "expected parameters"),
        (lambda e: e["solid"].append([100, 1, 1]), "expected probes"),
        (lambda e: e["empty"].append([1, 1, 1]), "expected probes"),
    ],
)
def test_wrong_expectation(bundle, build, tmp_path, change, failing):
    copy = bundle("block")
    expected = json.loads(copy.expected.read_text())
    change(expected)
    path = tmp_path / "expected.json"
    path.write_text(json.dumps(expected))
    run = build(copy, expected=path)
    assert run.code == 1
    assert failing in {name for _, name in run.failed()}


@pytest.mark.parametrize("text", ["{}", '{"parameters": {}, "solid": [], "empty": []}', '{"parameters": {"L": 1}, "solid": [[1, 2]], "empty": []}'])
def test_malformed_expected_is_refused(bundle, build, tmp_path, text):
    path = tmp_path / "expected.json"
    path.write_text(text)
    run = build(bundle("block"), expected=path)
    assert run.code == 2
    assert not (run.out / "consistency.json").exists()


def rezip(data, name, change):
    """Rewrite one entry of a stored zip."""
    out = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(data)) as source, zipfile.ZipFile(out, "w") as target:
        for info in source.infolist():
            content = source.read(info)
            target.writestr(info, change(content) if info.filename == name else content)
    return out.getvalue()


def patched_3mf(copy, pattern, replacement, entry="3D/3dmodel.model"):
    def change(content):
        changed, count = re.subn(pattern, replacement, content, count=1)
        assert count == 1
        return changed

    copy.write("ir-0001.3mf", rezip(copy.read("ir-0001.3mf"), entry, change))


@pytest.mark.parametrize(
    "pattern, replacement, failing",
    [
        (rb"<triangle [^>]*/>", b"", "manifold and oriented"),
        (rb'<triangle v1="(\d+)" v2="(\d+)"', rb'<triangle v1="\2" v2="\1"', "manifold and oriented"),
        (rb'unit="millimeter"', b'unit="inch"', "unit"),
        (rb"</model>", b"", "package"),
    ],
)
def test_bad_device_3mf(bundle, build, pattern, replacement, failing):
    copy = bundle("block")
    patched_3mf(copy, pattern, replacement)
    run = build(copy)
    assert run.code == 1
    assert ("device_3mf", failing) in run.failed(), run.failed()
    assert not any(subject == "atelier_3mf" for subject, _ in run.failed())


def test_inside_out_device_3mf(bundle, build):
    copy = bundle("block")
    copy.write("ir-0001.3mf", rezip(copy.read("ir-0001.3mf"), "3D/3dmodel.model",
               lambda c: re.sub(rb'v1="(\d+)" v2="(\d+)"', rb'v1="\2" v2="\1"', c)))
    run = build(copy)
    assert run.code == 1
    assert ("device_3mf", "volume") in run.failed()


def test_device_stl_with_a_hole_in_the_surface(bundle, build):
    copy = bundle("block")
    data = copy.read("ir-0001.stl")
    count = int.from_bytes(data[80:84], "little")
    copy.write("ir-0001.stl", data[:80] + (count - 1).to_bytes(4, "little") + data[84:-50])
    run = build(copy)
    assert run.code == 1
    assert ("device_stl", "manifold and oriented") in run.failed()


def test_truncated_device_stl(bundle, build):
    copy = bundle("block")
    copy.write("ir-0001.stl", copy.read("ir-0001.stl")[:-1])
    run = build(copy)
    assert run.code == 1
    assert ("device_stl", "readable") in run.failed()


def test_hostile_script_is_not_executed(bundle, build, tmp_path, capsys):
    copy = bundle("block")
    marker = tmp_path / "owned"
    copy.script = copy.script + f"\nopen({str(marker)!r}, 'w').write('x')\n"
    run = build(copy)
    assert run.code == 2
    assert not marker.exists()
    assert not (run.out / "consistency.json").exists()
    assert "refused" in capsys.readouterr().err


def test_refusal_removes_outputs_of_an_earlier_run(bundle, build):
    copy = bundle("block")
    assert build(copy).code == 0
    (copy.path / "ir-0001.stl").write_bytes(b"tampered")
    run = build(copy)
    assert run.code == 2
    assert not list(run.out.iterdir())


def test_script_that_does_not_build_a_solid_fails(bundle, build):
    copy = bundle("block")
    copy.script = re.sub(r"    Box\(.*\n", "    Cylinder(L / 2, W, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n", copy.script)
    run = build(copy)
    assert run.code == 2
    assert not (run.out / "consistency.json").exists()


@pytest.mark.parametrize("inside", [".", "sub"])
def test_out_must_not_be_in_the_bundle(bundle, inside):
    copy = bundle("block")
    before = copy.read("ir-0001.3mf")
    assert main(["build", str(copy.path), "--out", str(copy.path / inside)]) == 2
    assert copy.read("ir-0001.3mf") == before
