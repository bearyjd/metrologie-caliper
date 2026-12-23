"""Runs one unedited CadQuery or build123d script and prints what it built as JSON. Used by check.py, in that tool's own environment."""
import json
import runpy
import sys

result = runpy.run_path(sys.argv[1])["result"]
if hasattr(result, "vals"):  # cadquery.Workplane
    (shape,) = result.vals()
    box = shape.BoundingBox(tolerance=1e-4)
    solids = shape.Solids()
    low, high = (box.xmin, box.ymin, box.zmin), (box.xmax, box.ymax, box.zmax)
    volume, valid = shape.Volume(), shape.isValid()
    centre = shape.centerOfMass(shape).toTuple()
    points = [p.toTuple() for p in shape.tessellate(0.001, 0.1)[0]]
else:  # build123d Part
    from build123d import CenterOf

    box = result.bounding_box(optimal=True)
    solids = result.solids()
    low, high = tuple(box.min), tuple(box.max)
    valid = result.is_valid
    volume, valid = result.volume, valid() if callable(valid) else valid
    centre = tuple(result.center(CenterOf.MASS))
    points = [tuple(p) for p in result.tessellate(0.001, 0.1)[0]]
print(json.dumps({"volume": volume, "centre": centre, "low": low, "high": high, "solids": len(solids), "valid": bool(valid), "points": points}))
