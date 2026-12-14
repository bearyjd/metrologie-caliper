"""Helpers for building throwaway copies of the test bundles (see tests/data)."""

import hashlib
import json
import shutil
from pathlib import Path

import pytest

DATA = Path(__file__).parent / "data"


class BundleCopy:
    """A writable copy of one test bundle; edits keep export.json's hashes and sizes correct."""

    def __init__(self, root: Path, name: str):
        self.path = root / name
        shutil.copytree(DATA / name, self.path)
        self.expected = DATA / f"{name}.expected.json"

    @property
    def header(self) -> dict:
        return json.loads((self.path / "export.json").read_text())

    def write_header(self, header: dict) -> None:
        (self.path / "export.json").write_text(json.dumps(header, indent=2))

    def read(self, name: str) -> bytes:
        return (self.path / name).read_bytes()

    def write(self, name: str, data: bytes) -> None:
        (self.path / name).write_bytes(data)
        header = self.header
        entry = next(f for f in header["files"] if f["path"] == name)
        entry["size"] = len(data)
        entry["sha256"] = hashlib.sha256(data).hexdigest()
        self.write_header(header)

    def add(self, name: str, data: bytes) -> None:
        header = self.header
        header["files"].append({"path": name, "size": 0, "sha256": ""})
        self.write_header(header)
        self.write(name, data)

    @property
    def script(self) -> str:
        return self.read("ir-0001_build123d.py").decode()

    @script.setter
    def script(self, text: str) -> None:
        self.write("ir-0001_build123d.py", text.encode())


class Run:
    def __init__(self, code: int, out: Path):
        self.code = code
        self.out = out

    @property
    def report(self) -> dict:
        return json.loads((self.out / "consistency.json").read_text())

    def failed(self) -> set[tuple[str, str]]:
        return {(c["subject"], c["name"]) for c in self.report["checks"] if not c["passed"]}


@pytest.fixture
def bundle(tmp_path):
    return lambda name="plate": BundleCopy(tmp_path / "bundles", name)


@pytest.fixture
def build(tmp_path):
    from atelier.__main__ import main

    def run(copy, expected: bool | Path = True, extra: tuple[str, ...] = ()) -> Run:
        out = tmp_path / "out" / copy.path.name
        args = ["build", str(copy.path), "--out", str(out), *extra]
        if expected:
            args += ["--expected", str(copy.expected if expected is True else expected)]
        return Run(main(args), out)

    return run
