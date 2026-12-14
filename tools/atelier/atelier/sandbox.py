"""Run a Python worker inside bwrap, with an empty environment and limits on time, memory and file size.

In bwrap the worker has no network, sees only the system libraries, the Python installation and this package
(all read-only), and can write only to its work directory and a private /tmp. Without a working bwrap nothing
runs, unless the caller explicitly allows an unsandboxed run (the limits still apply).
"""

import functools
import math
import os
import resource
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

PACKAGE_ROOT = Path(__file__).resolve().parent.parent
_SYSTEM_PATHS = ("/usr", "/bin", "/lib", "/lib64", "/etc/ld.so.cache", "/etc/fonts")

MEMORY_LIMIT_BYTES = 4 * 1024**3
"""Address space; a normal export or verification peaks near 1 GiB."""
FILE_LIMIT_BYTES = 256 * 1024**2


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
    command += ["--size", str(FILE_LIMIT_BYTES), "--tmpfs", "/tmp"]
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
    return subprocess.run(probe, env=_environment("/tmp"), capture_output=True, timeout=30).returncode == 0


def _environment(home: str) -> dict[str, str]:
    """Nothing is inherited. build123d's imports need a home directory; the other values bound thread memory."""
    return {
        "HOME": home,
        # An interpreter built with a shared libpython may have no other way to find it (CI tool caches).
        "LD_LIBRARY_PATH": os.path.join(sys.base_prefix, "lib"),
        "MALLOC_ARENA_MAX": "2",
        "OPENBLAS_NUM_THREADS": "1",
        "OMP_NUM_THREADS": "1",
    }


def _limits(timeout: float):
    def apply() -> None:
        cpu = math.ceil(timeout) + 1
        for kind, value in (
            (resource.RLIMIT_AS, MEMORY_LIMIT_BYTES),
            (resource.RLIMIT_CPU, cpu),
            (resource.RLIMIT_FSIZE, FILE_LIMIT_BYTES),
            (resource.RLIMIT_CORE, 0),
        ):
            resource.setrlimit(kind, (value, value))

    return apply


def run(arguments: list[str], work: Path, timeout: float, allow_unsandboxed: bool = False) -> str:
    """Run `python <arguments>` in `work`; return the sandbox used, "bwrap" or "none"."""
    work = Path(work).resolve()
    command = [sys.executable, "-I", "-B", *arguments]
    used = "none"
    if bwrap_works():
        command = [shutil.which("bwrap"), *_bwrap(work)[1:], *command]
        used = "bwrap"
    elif not allow_unsandboxed:
        raise SandboxFailed("bwrap is not usable here; install it, or pass --allow-unsandboxed for bundles you trust")
    # An anonymous file rather than a pipe: what the worker prints cannot grow this process.
    with tempfile.TemporaryFile() as errors:
        try:
            child = subprocess.run(
                command, cwd=work, env=_environment(str(work)), stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                stderr=errors, timeout=timeout, preexec_fn=_limits(timeout),
            )
        except subprocess.TimeoutExpired as error:
            raise SandboxFailed(f"the worker timed out after {timeout} s") from error
        if child.returncode != 0:
            errors.seek(max(0, errors.seek(0, os.SEEK_END) - 2000))
            tail = errors.read().decode("utf-8", "replace").strip()
            raise SandboxFailed(f"the worker failed (exit {child.returncode}): {tail}")
    return used
