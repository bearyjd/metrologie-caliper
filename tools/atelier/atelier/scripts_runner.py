"""Worker process: run one OpenSCAD or CadQuery script and write its geometry. Started by `atelier.sandbox`.

Reads `job.json` and the script it names from the current directory; writes `geometry`, a binary STL (OpenSCAD) or a
BREP of every solid of the `result` workplane (CadQuery). It judges nothing: the script runs in this process, so
whatever it writes here is only geometry, which `scripts_verify` measures in a process of its own.
"""

import json
import runpy
import subprocess
import sys
from pathlib import Path


def openscad(script: str) -> None:
    command = ["openscad", "--hardwarnings", "--export-format", "binstl", "-o", "geometry", script]
    done = subprocess.run(command, capture_output=True)
    if done.returncode != 0:
        sys.exit(done.stderr.decode("utf-8", "replace")[-1500:])


def cadquery(script: str) -> None:
    from cadquery import Compound

    solids = runpy.run_path(script)["result"].solids().vals()
    if not solids:
        sys.exit("the result holds no solid")
    Compound.makeCompound(solids).exportBrep("geometry")


def main() -> None:
    script = json.loads(Path("job.json").read_text())["script"]
    (openscad if script.endswith(".scad") else cadquery)(script)


if __name__ == "__main__":
    main()
