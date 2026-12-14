"""Worker process: run one checked build123d script and export its solid. Started by `atelier.sandbox`.

Reads `job.json`, `script.py` and, when the bundle has them, `case.py` and `coupon.py` from the current directory;
writes `part.step` and `part.3mf` (and `case.*` and `coupon.*` likewise) there.
"""

import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from build123d import Mesher, export_step  # noqa: E402

from atelier.allowlist import ScriptRefused, validate, validate_case, validate_coupon  # noqa: E402

METADATA_NAMESPACE = "metrologie"


def step_string(text: str) -> str:
    """A string literal of ISO 10303-21, printable ASCII only."""
    printable = "".join(c if " " <= c <= "~" else "?" for c in text)
    return "'" + printable.replace("\\", "\\\\").replace("'", "''") + "'"


def write_step(part, job: dict, name: str, title: str, provenance: dict) -> None:
    export_step(part, f"{name}.step", timestamp=job["timestamp"])
    path = Path(f"{name}.step")
    lines = [title, *(f"{label}: {value}" for label, value in provenance.values())]
    description = f"FILE_DESCRIPTION(({','.join(map(step_string, lines))}),'2;1');"
    text, count = re.subn(r"FILE_DESCRIPTION\(.*?\);", lambda _: description, path.read_text(), count=1, flags=re.S)
    if count != 1:
        raise SystemExit("the STEP file has no FILE_DESCRIPTION header")
    path.write_text(text)


def write_3mf(part, job: dict, name: str, title: str, provenance: dict) -> None:
    mesher = Mesher()
    mesher.add_shape(part, linear_deflection=job["linearDeflection"], angular_deflection=job["angularDeflection"])
    mesher.add_meta_data("", "Title", title, "xs:string", True)
    for key, (_, value) in provenance.items():
        mesher.add_meta_data(METADATA_NAMESPACE, key, value, "xs:string", True)
    mesher.write(f"{name}.3mf")


def run_script(filename: str, check, job: dict, name: str, title: str, provenance: dict) -> None:
    """Check the script, run the checked tree with nothing but what its grammar uses, and export its solid."""
    try:
        tree = check(Path(filename).read_text(encoding="utf-8"))[0]
    except ScriptRefused as error:
        raise SystemExit(f"script refused: {error}") from error
    namespace = {"__builtins__": {"__import__": __import__, "max": max, "min": min}, "__name__": "bundle_script"}
    exec(compile(tree, filename, "exec"), namespace)
    part = namespace["result"]
    write_step(part, job, name, title, provenance)
    write_3mf(part, job, name, title, provenance)


def main() -> None:
    job = json.loads(Path("job.json").read_text())
    run_script("script.py", validate, job, "part", job["title"], job["provenance"])
    case = job["case"]
    if case is not None:
        run_script("case.py", validate_case, job, "case", case["title"], case["provenance"])
    coupon = job["coupon"]
    if coupon is not None:
        run_script("coupon.py", validate_coupon, job, "coupon", coupon["title"], coupon["provenance"])


if __name__ == "__main__":
    main()
