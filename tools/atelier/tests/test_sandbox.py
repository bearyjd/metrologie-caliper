import sys

import pytest

from atelier import sandbox


def test_times_out(tmp_path):
    with pytest.raises(sandbox.SandboxFailed, match="timed out"):
        sandbox.run(["-c", "import time; time.sleep(60)"], tmp_path, timeout=1)


def test_environment_is_not_inherited(tmp_path, monkeypatch):
    monkeypatch.setenv("METROLOGIE_SECRET", "x")
    probe = f"import os; assert 'METROLOGIE_SECRET' not in os.environ; assert os.environ['HOME'] == {str(tmp_path.resolve())!r}"
    sandbox.run(["-c", probe], tmp_path, timeout=30)


def test_child_failure_is_reported(tmp_path):
    with pytest.raises(sandbox.SandboxFailed, match="boom"):
        sandbox.run(["-c", "raise SystemExit('boom')"], tmp_path, timeout=30)


def test_memory_is_limited(tmp_path):
    with pytest.raises(sandbox.SandboxFailed, match="MemoryError"):
        sandbox.run(["-c", "bytearray(8 * 1024**3)"], tmp_path, timeout=30)


def test_file_size_is_limited(tmp_path):
    with pytest.raises(sandbox.SandboxFailed):
        sandbox.run(["-c", "f = open('big', 'wb')\nfor _ in range(600): f.write(bytes(1024**2))"], tmp_path, timeout=60)
    assert (tmp_path / "big").stat().st_size <= sandbox.FILE_LIMIT_BYTES


def test_cpu_time_is_limited(tmp_path):
    probe = "import resource; assert resource.getrlimit(resource.RLIMIT_CPU)[0] == 8"
    sandbox.run(["-c", probe], tmp_path, timeout=7)


def test_no_network_and_read_only_outside_the_work_directory(tmp_path_factory, tmp_path):
    outside = tmp_path_factory.mktemp("outside") / "secret"
    outside.write_text("x")
    probe = f"""
import os, socket
assert not os.path.exists({str(outside)!r}), "host files visible"
assert [name for _, name in socket.if_nameindex()] == ["lo"], "network visible"
for path in ("/probe", "/usr/probe", {sys.prefix + '/probe'!r}):
    try:
        open(path, "w")
    except OSError:
        continue
    raise SystemExit("writable: " + path)
open("inside", "w").write("ok")
"""
    assert sandbox.run(["-c", probe], tmp_path, timeout=30) == "bwrap"
    assert (tmp_path / "inside").read_text() == "ok"


def test_refuses_without_bwrap(tmp_path, monkeypatch):
    monkeypatch.setattr(sandbox, "bwrap_works", lambda: False)
    with pytest.raises(sandbox.SandboxFailed, match="allow-unsandboxed"):
        sandbox.run(["-c", "open('ran', 'w')"], tmp_path, timeout=30)
    assert not (tmp_path / "ran").exists()


def test_unsandboxed_only_on_request(tmp_path, monkeypatch):
    monkeypatch.setattr(sandbox, "bwrap_works", lambda: False)
    assert sandbox.run(["-c", "pass"], tmp_path, timeout=30, allow_unsandboxed=True) == "none"
