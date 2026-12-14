import os

import pytest

from atelier.bundle import BundleRefused, load


def refused(copy, match):
    with pytest.raises(BundleRefused, match=match):
        load(copy.path)


@pytest.mark.parametrize("name", ["plate", "plate_ey_py", "block", "cylinder"])
def test_loads(bundle, name):
    loaded = load(bundle(name).path)
    assert loaded.stem == "ir-0001"
    assert loaded.export_id.startswith("ex-")
    assert loaded.reading_sources == ["INSTRUMENT"]


@pytest.mark.parametrize("name", ["ir-0001_build123d.py", "ir-0001.stl", "ir-0001.3mf", "readings.json"])
def test_tampered_file_fails_the_hash(bundle, name):
    copy = bundle()
    data = bytearray(copy.read(name))
    data[-1] ^= 1
    (copy.path / name).write_bytes(bytes(data))
    refused(copy, "SHA-256")


@pytest.mark.parametrize("path", ["../outside.py", "/etc/hostname", "a/../../x", "./ir-0001.stl", "a\\b", ""])
def test_unsafe_paths(bundle, path):
    copy = bundle()
    header = copy.header
    header["files"][1]["path"] = path
    copy.write_header(header)
    refused(copy, "unsafe path")


def test_symlinked_file(bundle, tmp_path):
    copy = bundle()
    target = tmp_path / "elsewhere.stl"
    target.write_bytes(copy.read("ir-0001.stl"))
    (copy.path / "ir-0001.stl").unlink()
    os.symlink(target, copy.path / "ir-0001.stl")
    refused(copy, "symlink")


def test_symlinked_header(bundle, tmp_path):
    copy = bundle()
    (copy.path / "export.json").rename(tmp_path / "h.json")
    os.symlink(tmp_path / "h.json", copy.path / "export.json")
    refused(copy, "symlink")


@pytest.mark.parametrize(
    "change, match",
    [
        (lambda h: h.update(format="other"), "format"),
        (lambda h: h.update(formatVersion=2), "formatVersion"),
        (lambda h: h.update(formatVersion=True), "formatVersion"),
        (lambda h: h["model"].update(templateId="stepped_shaft"), "template"),
        (lambda h: h["model"]["parameters"].pop(0), "parameters"),
        (lambda h: h["model"]["parameters"].append(dict(h["model"]["parameters"][0])), "parameter"),
        (lambda h: h["model"]["parameters"][0].pop("sigmaMm"), "sigmaMm"),
        (lambda h: h["model"]["parameters"][0].update(valueMm="60.12"), "valueMm"),
        (lambda h: h["model"]["parameters"][0].update(valueMm=-1), "valueMm"),
        (lambda h: h["files"].append(dict(h["files"][0])), "twice"),
        (lambda h: h["files"].pop(0), "_build123d.py"),
        (lambda h: h.pop("exportId"), "exportId"),
    ],
)
def test_bad_header(bundle, change, match):
    copy = bundle()
    header = copy.header
    change(header)
    copy.write_header(header)
    refused(copy, match)


@pytest.mark.parametrize("text", ["{", "[]", '{"format": 1, "format": 2}', '{"x": NaN}'])
def test_bad_json(bundle, text):
    copy = bundle()
    (copy.path / "export.json").write_text(text)
    refused(copy, "export.json")


@pytest.mark.parametrize("limit, value, match", [
    ("MAX_BUNDLE_BYTES", 10_000, "too large"),
    ("MAX_FILES", 3, "too many files"),
    ("MAX_FILE_BYTES", 10_000, "too large"),
    ("MAX_HEADER_BYTES", 100, "too large"),
])
def test_limits(bundle, monkeypatch, limit, value, match):
    monkeypatch.setattr(f"atelier.bundle.{limit}", value)
    refused(bundle(), match)


def test_script_size_limit(bundle):
    copy = bundle()
    copy.script = copy.script + "#" * 20_000
    refused(copy, "too large")


def test_missing_file(bundle):
    copy = bundle()
    (copy.path / "ir-0001.3mf").unlink()
    refused(copy, "ir-0001.3mf")
