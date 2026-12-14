"""Run a Python child with an empty environment (HOME only) and a timeout, inside bwrap when it works here.

In bwrap the child has no network, sees only the system libraries, the Python installation and this package
(all read-only), and can write only to its work directory and a private /tmp.
"""

import functools
import os
import shutil
import subprocess
import sys
from pathlib import Path

PACKAGE_ROOT = Path(__file__).resolve().parent.parent
_SYSTEM_PATHS = ("/usr", "/bin", "/lib", "/lib64", "/etc/ld.so.cache", "/etc/fonts")


class SandboxFailed(Exception):
    pass


def _python_prefixes() -> set[str]:
    """The environment and installation directories, including those of every symlink on the way to the interpreter."""
    prefixes = {sys.prefix, sys.base_prefix, os.path.realpath(sys.base_prefix)}
    executable = sys.executable
    while os.path.islink(executable):
        executable = os.path.normpath(os.path.join(os.path.dirname(executable), os.readlink(executable)))
        prefixes.add(os.path.dirname(os.path.dirname(executable)))
    return prefixes


def _bwrap(work: Path | None) -> list[str]:
    command = ["bwrap", "--unshare-all", "--die-with-parent", "--new-session", "--proc", "/proc", "--dev", "/dev"]
    command += ["--tmpfs", "/tmp"]
    for path in [*_SYSTEM_PATHS, *sorted(_python_prefixes()), str(PACKAGE_ROOT)]:
        if os.path.exists(path):
            command += ["--ro-bind", path, path]
    if work is not None:
        command += ["--bind", str(work), str(work), "--chdir", str(work)]
    return [*command, "--remount-ro", "/"]


@functools.cache
def bwrap_works() -> bool:
    """bwrap may be missing, or present where the kernel forbids user namespaces."""
    if shutil.which("bwrap") is None:
        return False
    probe = [*_bwrap(None), sys.executable, "-I", "-c", "pass"]
    return subprocess.run(probe, env={"PATH": os.defpath}, capture_output=True, timeout=30).returncode == 0


def run(arguments: list[str], work: Path, timeout: float) -> str:
    """Run `python <arguments>` in `work`; return the sandbox used, "bwrap" or "none"."""
    work = Path(work).resolve()
    command = [sys.executable, "-I", "-B", *arguments]
    used = "none"
    if bwrap_works():
        command = [shutil.which("bwrap"), *_bwrap(work)[1:], *command]
        used = "bwrap"
    try:
        # Nothing is inherited. build123d's imports need a home directory, so it is the disposable work directory.
        child = subprocess.run(command, cwd=work, env={"HOME": str(work)}, capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired as error:
        raise SandboxFailed(f"the script timed out after {timeout} s") from error
    if child.returncode != 0:
        tail = child.stderr.decode("utf-8", "replace").strip()[-2000:]
        raise SandboxFailed(f"the script failed (exit {child.returncode}): {tail}")
    return used
