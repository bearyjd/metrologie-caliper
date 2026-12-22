# Oracles

Compares what the engine says about rank, degrees of freedom and determined dimensions with independent programs (BACKLOG E4-1 and
E4-13, MVP AC-07, Experiment 9 b). CI runs it in `.github/workflows/oracles.yml`. It is outside the Gradle build, and nothing in this
folder is part of the app (ADR-0004 item 3).

| Oracle | Licence | Compared |
|---|---|---|
| NumPy 2.5.5 | BSD-3-Clause and other permissive ones | `:core:numerics` on 1000 random and 144 adversarial matrices: rank by SVD and by pivoted QR, singular values, null space, leverage, rank without each row, least squares. `:engine:constraints` on sets of readings of every template, with every combination of assumptions: rank, DOF, determined parameters and outputs, critical readings, estimate, posterior sigma |
| libslvs (`slvs` 3.3 from PyPI) | GPL-3.0 (the text in the wheel; its PyPI classifier says MIT) | DOF of the 8 shipped templates, drawn as sketches |
| ezpz 0.2.29 (Rust) | MIT; its dependencies are permissive too | which parameters of the same sketches are determined |

`Templates.all()` are the 8 shipped templates. The other sizes the template picker offers (hole plates up to 6 x 6, shafts with 2 to 8
steps) are compared with NumPy only.

**What is independent.** `check.py` builds the Jacobian from the template's text (parameters, ties, expressions) with its own code.
`sketches.py` does not use the expressions at all: the parts are drawn by hand, a reading is the distance between the two places the
jaws touch, and each must give the same number of millimetres as the template's expression.

**Close calls.** SVD and pivoted QR measure "almost singular" differently. Where a singular value lies within a factor 100 of the rank
tolerance (1e-10, ASSUMED) the QR rank may differ; the SVD rank still has to agree. The report counts these matrices, and they do not
count towards the required 1000 and 100. For a set of readings a close call is a failure.

**What it does not show.** All readings are synthetic and all sigmas are PLACEHOLDER. Agreement means that the numbers are computed
correctly, not that a real part is measured correctly.

**Left out.**

- planegcs (named in ADR-0004): not needed, two sketch solvers already cover the shipped templates.
- libslvs and ezpz for the other plate and shaft sizes: they are not drawn.
- Number of degrees of freedom from ezpz: it only reports the set of free variables.
- Curved or slanted profiles: no template has any; all measurement models are linear, and `check.py` refuses one that is not.

## Run it

```sh
. scripts/env.sh
./gradlew :engine:constraints:oracleFiles
python3.12 -m venv /tmp/oracles                    # Linux x86_64
/tmp/oracles/bin/pip install --no-deps --only-binary :all: --require-hashes -r oracles/check.lock
(cd oracles/ezpz && cargo build --release --locked)
/tmp/oracles/bin/python oracles/check.py engine/constraints/build/oracle --ezpz oracles/ezpz/target/release/ezpz-oracle
```

Add `--self-test` to corrupt the engine's results one at a time (rank off by one, a parameter determined or not); it fails if one is not
noticed. If the check fails, fix the engine, not the limit. A new template in `Templates.all()` needs a drawing in `sketches.py`.

To change a Python version, edit `check.in` and run
`uv pip compile --python-version 3.12 --python-platform x86_64-manylinux_2_31 --generate-hashes check.in -o check.lock`.
