import sys

import pytest

from atelier import sandbox

needs_bwrap = pytest.mark.skipif(not sandbox.bwrap_works(), reason="bwrap is not usable here")


def test_times_out(tmp_path):
    with pytest.raises(sandbox.SandboxFailed, match="timed out"):
        sandbox.run(["-c", "while True: pass"], tmp_path, timeout=1)


def test_environment_is_not_inherited(tmp_path, monkeypatch):
    monkeypatch.setenv("METROLOGIE_SECRET", "x")
    # LC_CTYPE is set by Python itself when it starts in the C locale.
    probe = f"import os; assert set(os.environ) - {{'LC_CTYPE', 'PWD'}} == {{'HOME'}}; assert os.environ['HOME'] == {str(tmp_path.resolve())!r}"
    sandbox.run(["-c", probe], tmp_path, timeout=30)


def test_child_failure_is_reported(tmp_path):
    with pytest.raises(sandbox.SandboxFailed, match="boom"):
        sandbox.run(["-c", "raise SystemExit('boom')"], tmp_path, timeout=30)


@needs_bwrap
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


def test_without_bwrap_it_says_so(tmp_path, monkeypatch):
    monkeypatch.setattr(sandbox, "bwrap_works", lambda: False)
    assert sandbox.run(["-c", "pass"], tmp_path, timeout=30) == "none"
