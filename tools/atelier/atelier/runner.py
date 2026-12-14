"""Worker process: run one checked build123d script and export its solid. Started by `atelier.sandbox`.

Reads `job.json` and `script.py` from the current directory; writes `part.step` and `part.3mf` there.
"""

import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from build123d import Mesher, export_step  # noqa: E402

from atelier.allowlist import ScriptRefused, validate  # noqa: E402

METADATA_NAMESPACE = "metrologie"


def step_string(text: str) -> str:
    """A string literal of ISO 10303-21, printable ASCII only."""
    printable = "".join(c if " " <= c <= "~" else "?" for c in text)
    return "'" + printable.replace("\\", "\\\\").replace("'", "''") + "'"


def write_step(part, job: dict) -> None:
    export_step(part, "part.step", timestamp=job["timestamp"])
    path = Path("part.step")
    lines = [job["title"], *(f"{label}: {value}" for label, value in job["provenance"].values())]
    description = f"FILE_DESCRIPTION(({','.join(map(step_string, lines))}),'2;1');"
    text, count = re.subn(r"FILE_DESCRIPTION\(.*?\);", lambda _: description, path.read_text(), count=1, flags=re.S)
    if count != 1:
        raise SystemExit("the STEP file has no FILE_DESCRIPTION header")
    path.write_text(text)


def write_3mf(part, job: dict) -> None:
    mesher = Mesher()
    mesher.add_shape(part, linear_deflection=job["linearDeflection"], angular_deflection=job["angularDeflection"])
    mesher.add_meta_data("", "Title", job["title"], "xs:string", True)
    for key, (_, value) in job["provenance"].items():
        mesher.add_meta_data(METADATA_NAMESPACE, key, value, "xs:string", True)
    mesher.write("part.3mf")


def main() -> None:
    job = json.loads(Path("job.json").read_text())
    try:
        tree, _ = validate(Path("script.py").read_text(encoding="utf-8"))
    except ScriptRefused as error:
        raise SystemExit(f"script refused: {error}") from error
    namespace = {"__builtins__": {"__import__": __import__}, "__name__": "bundle_script"}
    exec(compile(tree, "script.py", "exec"), namespace)
    part = namespace["result"]
    write_step(part, job)
    write_3mf(part, job)


if __name__ == "__main__":
    main()
