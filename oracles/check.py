"""Oracle check (BACKLOG E4-1 and E4-13, MVP AC-07, Experiment 9 b): the engine's rank and DOF against NumPy, libslvs and ezpz.

Reads the files written by `./gradlew :engine:constraints:oracleFiles`:

  * matrices.json   `:core:numerics` against NumPy's SVD on random and adversarial matrices;
  * templates.json  `:engine:constraints` against NumPy on sets of readings of every template. The Jacobian is built HERE, from the
                    text of the template. The shipped templates are also solved as sketches by libslvs and ezpz (sketches.py).

  check.py FILES --ezpz BINARY              the check; exit 1 on any disagreement
  check.py FILES --ezpz BINARY --self-test  corrupts the engine's results one at a time and fails if a corruption is NOT noticed

It says that the numbers are computed correctly. It says nothing about real parts, calipers or accuracy: all readings are synthetic.
"""
import argparse
import ast
import collections
import json
import operator
import sys
from fractions import Fraction
from pathlib import Path

import numpy as np

import sketches

TOLERANCE = 1e-10  # DEFAULT_RANK_TOLERANCE of :core:numerics, typed again on purpose
DETERMINED = 1e-9  # ParameterState.DETERMINED_TOLERANCE
# Column-pivoted QR and SVD measure "almost singular" differently: |r_kk| is within a factor of the k-th singular value. If a
# singular value lies this close to the tolerance the rank is a matter of definition, and only the engine's SVD has to agree.
BAND = 1e2
MIN_RANDOM, MIN_ADVERSARIAL = 1000, 100  # AC-07 / E4-1


def rank_of(s):
    """Rank from singular values, and whether it depends on the exact tolerance."""
    if not s.size or s[0] == 0:
        return 0, False
    ratio = s / s[0]
    return int((ratio > TOLERANCE).sum()), bool(((ratio > TOLERANCE / BAND) & (ratio < TOLERANCE * BAND)).any())


def exact_rank(a):
    rows = [[Fraction(x) for x in r] for r in a]
    rank = 0
    for c in range(a.shape[1]):
        pivot = next((i for i in range(rank, len(rows)) if rows[i][c]), None)
        if pivot is None:
            continue
        rows[rank], rows[pivot] = rows[pivot], rows[rank]
        for i in range(rank + 1, len(rows)):
            f = rows[i][c] / rows[rank][c]
            rows[i] = [x - f * y for x, y in zip(rows[i], rows[rank])]
        rank += 1
    return rank


class Report:
    def __init__(self):
        self.failures = []

    def same(self, what, engine, oracle):
        if engine != oracle:
            self.failures.append(f"{what}: engine {engine}, oracle {oracle}")

    def close(self, what, engine, oracle, limit):
        engine, oracle = np.asarray(engine, float), np.asarray(oracle, float)
        if engine.shape != oracle.shape or not (np.abs(engine - oracle) <= limit).all():
            self.failures.append(f"{what}: engine {engine}, oracle {oracle}")


# ---------------------------------------------------------------- :core:numerics


def equilibrated(a):
    norm = np.linalg.norm(a, axis=0)
    return a / np.where(norm == 0, 1, norm)


class MatrixCase:
    """What NumPy says about one matrix."""

    def __init__(self, r):
        self.kind, m, n = r["kind"], r["rows"], r["cols"]
        self.a = np.array(r["data"], float).reshape(m, n)
        self.scaled = equilibrated(self.a)
        u, self.s, _ = np.linalg.svd(self.scaled, full_matrices=False)
        self.rank, self.close_call = rank_of(self.s)
        self.known = exact_rank(self.a) if self.kind == "half integers" else r["knownRank"]
        self.leverage = (u[:, : self.rank] ** 2).sum(axis=1)
        self.drops = []  # per row: how much the rank falls without it, None if that is a close call
        for i in range(m):
            rank, close_call = rank_of(np.linalg.svd(np.delete(self.scaled, i, axis=0), compute_uv=False)) if m > 1 else (0, False)
            self.drops.append(None if close_call else self.rank - rank)

        sigma, y = np.array(r["sigma"]), np.array(r["y"])
        white = self.a / sigma[:, None]
        norm = np.linalg.norm(white, axis=0)
        norm[norm == 0] = 1
        u, s, vt = np.linalg.svd(white / norm, full_matrices=False)
        self.wls_rank, self.wls_close_call = rank_of(s)
        k = self.wls_rank
        self.condition = s[0] / s[k - 1] if k else 1.0
        self.z = vt[:k].T @ ((u[:, :k].T @ (y / sigma)) / s[:k])
        self.errors = np.sqrt(((vt[:k].T / s[:k]) ** 2).sum(axis=1))  # both in units of 1/norm
        self.norm = norm
        self.chi2 = (((y / sigma) - white / norm @ self.z) ** 2).sum()
        self.size = np.linalg.norm(y / sigma)

    def check(self, r):
        c, m, n = Report(), *self.a.shape
        if self.known is not None:
            c.same("rank by construction against NumPy", self.rank, self.known)
        c.same("SVD rank", r["svdRank"], self.rank)
        c.same("rank of the row analysis", r["rowRank"], self.rank)
        c.same("rank of the least squares", r["wlsRank"], self.wls_rank)
        c.same("DOF of the least squares", r["wlsDof"], m - self.wls_rank)
        c.close("singular values", r["singularValues"], self.s, 1e-13 * max(m, n) * max(self.s[0], 1e-300))
        if self.close_call:
            return c.failures
        c.same("QR rank", r["qrRank"], self.rank)
        if len(r["nullSpace"]) == n * (n - self.rank):
            null = np.array(r["nullSpace"]).reshape(n, n - self.rank)
            c.close("null space is orthonormal", null.T @ null, np.eye(n - self.rank), 1e-12)
            # 1e-10 of the largest singular value counts as zero, so that is what may be left
            c.close("matrix times null space", self.scaled @ null, np.zeros((m, n - self.rank)), 1e-9)
        else:
            c.failures.append("null space has the wrong size")
        # rounding moves the singular vectors by about 1e-16 times the condition number
        c.close("leverage", r["leverage"], self.leverage, 1e-10 + 1e-14 * (self.s[0] / self.s[self.rank - 1] if self.rank else 0))
        c.same("rank drop per row", [None if d is None else e for e, d in zip(r["rankDrop"], self.drops)], self.drops)
        if self.condition < 1e4 and not self.wls_close_call:
            unit = 1e-11 * self.condition**2
            c.close("least-squares estimate", np.array(r["estimate"]) * self.norm, self.z, unit * self.size)
            c.close("standard errors", np.array(r["standardErrors"]) * self.norm, self.errors, unit)
            c.close("chi-square", r["chiSquare"], self.chi2, unit * self.size**2)
        return c.failures

    def corruptions(self, r):
        """(what, corrupted record): the rank off by one, consistently with the DOF where there is one."""
        for d in 1, -1:
            yield f"SVD rank {d:+}", r | {"svdRank": r["svdRank"] + d}
            yield f"row analysis rank {d:+}", r | {"rowRank": r["rowRank"] + d}
            yield f"least-squares rank {d:+}", r | {"wlsRank": r["wlsRank"] + d, "wlsDof": r["wlsDof"] - d}
            if not self.close_call:
                yield f"QR rank {d:+}", r | {"qrRank": r["qrRank"] + d}
        for i, d in enumerate(self.drops):
            if d is not None and not self.close_call:
                yield f"row {i} critical or not", r | {"rankDrop": [1 - x if i == k else x for k, x in enumerate(r["rankDrop"])]}
                break


# ---------------------------------------------------------------- :engine:constraints

OPERATORS = {ast.Add: operator.add, ast.Sub: operator.sub, ast.Mult: operator.mul, ast.Div: operator.truediv}


class Linear:
    """A constant plus a combination of the effective parameters; anything else a template might do is refused."""

    def __init__(self, constant, gradient):
        self.constant, self.gradient = constant, gradient

    def at(self, theta):
        return self.constant + self.gradient @ theta

    def combine(self, op, o):
        f = OPERATORS[op]
        if op in (ast.Add, ast.Sub):
            return Linear(f(self.constant, o.constant), f(self.gradient, o.gradient))
        if o.gradient.any() and op is ast.Mult:
            self, o = o, self
        if o.gradient.any():
            raise ValueError("a measurement model is not linear: this check has to be extended")
        return Linear(f(self.constant, o.constant), f(self.gradient, o.constant))


class Variant:
    """One template with a set of active assumptions, rebuilt from its text."""

    def __init__(self, t, v):
        self.t, active = t, v["active"]
        present = [p for p in t["params"] if p["activeWith"] is None or p["activeWith"] in active]
        ties = {}
        for a in t["assumptions"]:
            if a["id"] in active:
                for name, text in a["ties"].items():
                    if any(p["name"] == name for p in present):
                        ties.setdefault(name, text)
        effective = [p for p in present if p["name"] not in ties]
        self.names = [p["name"] for p in effective]
        self.mu = np.array([p["prior"] for p in effective])
        self.s0 = np.array([p["sigma"] for p in effective])
        n = len(effective)
        forms = {name: Linear(0.0, np.eye(n)[i]) for i, name in enumerate(self.names)}

        def form(node):
            match node:
                case ast.Constant(value=x):
                    return Linear(float(x), np.zeros(n))
                case ast.Name(id=name):
                    if name not in forms:
                        forms[name] = parse(ties[name])
                    return forms[name]
                case ast.UnaryOp(op=ast.USub(), operand=a):
                    return Linear(-1.0, np.zeros(n)).combine(ast.Mult, form(a))
                case ast.BinOp(left=a, op=op, right=b):
                    return form(a).combine(type(op), form(b))
            raise ValueError(f"cannot read {ast.dump(node)}")

        def parse(text):
            return form(ast.parse(text, mode="eval").body)

        self.params = {p["name"]: parse(p["name"]) for p in present}
        self.techniques = {k: parse(x) for k, x in t["techniques"].items()}
        self.outputs = {k: parse(x) for k, x in t["outputs"].items()}


class ReadingSet:
    """What NumPy says about one set of readings, and with a sketch what libslvs and ezpz say."""

    def __init__(self, variant, r):
        self.v, self.n = variant, len(variant.names)
        forms = [variant.techniques[t] for t in r["techniques"]]
        self.m = m = len(forms)
        sigma = np.array(r["sigmas"])
        jacobian = np.array([f.gradient for f in forms]).reshape(m, self.n) * variant.s0 / sigma[:, None]
        rhs = (np.array(r["values"]) - np.array([f.at(variant.mu) for f in forms])) / sigma
        u, s, vt = np.linalg.svd(jacobian, full_matrices=False)
        self.rank, self.close_call = rank_of(s)
        k = self.rank
        self.row_space = vt[:k]
        z = vt[:k].T @ (u[:, :k].T @ rhs / s[:k])
        self.theta = variant.mu + variant.s0 * z
        self.chi2 = ((rhs - jacobian @ z) ** 2).sum()
        self.redundancy = 1 - (u[:, :k] ** 2).sum(axis=1)
        self.posterior = variant.s0 * np.sqrt(np.diag(np.linalg.inv(jacobian.T @ jacobian + np.eye(self.n))))
        self.determined = {name for name, f in variant.params.items() if self.fixed(f)}
        self.determined_outputs = {name for name, f in variant.outputs.items() if self.fixed(f)}
        self.slvs_dof = self.ezpz_fixed = None

    def fixed(self, form):
        """The readings alone fix this quantity: its gradient lies in their row space."""
        g = form.gradient * self.v.s0
        size = g @ g
        return size == 0 or 1 - ((self.row_space @ g) ** 2).sum() / size <= DETERMINED

    def check(self, r, numpy=True):
        c = Report()
        if numpy:
            if self.close_call:
                c.failures.append("a singular value of a template lies near the rank tolerance")
            c.same("rank", r["rank"], self.rank)
            c.same("DOF", r["dof"], self.n - self.rank)
            c.same("redundancy", r["redundancy"], self.m - self.rank)
            c.same("non-generic flag (the models are linear)", r["nonGeneric"], False)
            c.same("determined parameters", sorted(r["determined"]), sorted(self.determined))
            c.same("determined outputs", sorted(r["determinedOutputs"]), sorted(self.determined_outputs))
            c.same("critical readings", r["critical"], [bool(x < 1e-9) for x in self.redundancy])
            c.close("redundancy numbers", r["redundancyNumbers"], self.redundancy, 1e-9)
            c.close("estimate (mm)", r["theta"], self.theta, 1e-7)
            c.close("chi-square", r["chiSquare"], self.chi2, 1e-6 * max(1.0, self.chi2))
            c.close("posterior sigma (mm)", r["posteriorSigmas"], self.posterior, 1e-7)
        if self.slvs_dof is not None:
            c.same("DOF, libslvs", r["dof"], self.slvs_dof)
            c.same("determined parameters, ezpz", sorted(r["determined"]), sorted(self.ezpz_fixed))
        return c.failures

    def corruptions(self, r):
        for d in 1, -1:
            yield f"rank {d:+}", r | {"rank": r["rank"] + d, "dof": r["dof"] - d, "redundancy": r["redundancy"] - d}
        name = next(iter(self.v.params))
        yield f"{name} determined or not", r | {"determined": sorted({name} ^ set(r["determined"]))}
        name = next(iter(self.v.outputs))
        yield f"output {name} determined or not", r | {"determinedOutputs": sorted({name} ^ set(r["determinedOutputs"]))}


def load_templates(data, ezpz, failures):
    """(label, ReadingSet, record) of every set, with the answers of the sketch solvers for the shipped templates."""
    cases, jobs = [], []
    for t in data:
        for v in t["variants"]:
            label = f"{t['id']}[{','.join(v['active'])}]"
            variant = Variant(t, v)
            if variant.names != v["effective"]:
                failures.append(f"{label}: effective parameters: engine {v['effective']}, oracle {variant.names}")
                continue
            sketch = sketches.draw(t["id"], v["truth"], v["active"]) if t["shipped"] else None
            if sketch:
                theta = np.array([v["truth"][name] for name in variant.names])
                for name, form in variant.techniques.items():
                    if name not in sketch.readings:
                        failures.append(f"{label}: {name} is not drawn")
                    elif abs(form.at(theta) - sketch.value(name)) > 1e-9:
                        failures.append(f"{label}: {name} is {form.at(theta)} mm by the template, {sketch.value(name)} mm in the sketch")
                if missing := variant.params.keys() - sketch.params.keys():
                    failures.append(f"{label}: parameters not drawn: {sorted(missing)}")
                if failures:
                    continue
            for i, r in enumerate(v["sets"]):
                case = ReadingSet(variant, r)
                cases.append((f"{label} set {i} ({len(r['techniques'])} readings)", case, r))
                if sketch:
                    case.slvs_dof = sketches.libslvs_dof(sketch, r["techniques"])
                    jobs.append((case, sketch, r["techniques"]))
    for (case, sketch, _), free in zip(jobs, sketches.ezpz_free(ezpz, [j[1:] for j in jobs]) if jobs else []):
        case.ezpz_fixed = {name for name in case.v.params if sketch.params[name] not in free}
    return cases


# ---------------------------------------------------------------- main


def check(matrices, templates, failures):
    kinds = collections.defaultdict(list)
    for label, case, r in matrices:
        kinds[case.kind].append((case, r))
        failures += [f"{label}: {x}" for x in case.check(r)]
    print("matrices, engine against NumPy. Close calls have a singular value near the tolerance: there a different QR rank is no failure")
    decided = collections.Counter()
    for kind, cases in kinds.items():
        lost = sum(c.rank < min(c.a.shape) for c, _ in cases)
        close = [(c, r) for c, r in cases if c.close_call]
        decided["random" if kind == "random" else "adversarial"] += len(cases) - len(close)
        print(f"  {kind:22} {len(cases):5}   rank deficient {lost:4}   close calls {len(close):3}, QR rank differs in {sum(c.rank != r['qrRank'] for c, r in close)}")
    if decided["random"] < MIN_RANDOM or decided["adversarial"] < MIN_ADVERSARIAL:
        failures.append(f"too few matrices that are no close call: {dict(decided)}, required {MIN_RANDOM} random and {MIN_ADVERSARIAL} adversarial")

    sets = collections.defaultdict(list)
    for label, case, r in templates:
        sets[case.v.t["id"]].append(case)
        failures += [f"{label}: {x}" for x in case.check(r)]
    drawn = {t for t, cases in sets.items() if all(c.slvs_dof is not None for c in cases)}
    print("sets of readings, engine against NumPy; the first ones also against libslvs (DOF) and ezpz (determined parameters)")
    for t in sorted(sets, key=lambda t: (t not in drawn, t)):
        open_ = sum(c.rank < c.n for c in sets[t])
        print(f"  {t:22} {len(sets[t]):5}   under-constrained {open_:4}   {'NumPy, libslvs, ezpz' if t in drawn else 'NumPy'}")
    if drawn != set(sketches.DRAWINGS):
        failures.append(f"compared with the sketch solvers: {sorted(drawn)}, but {sorted(sketches.DRAWINGS)} are drawn")

    for f in failures[:40]:
        print("DISAGREES", f)
    print(f"{len(matrices)} matrices and {len(templates)} sets of readings compared, {len(failures)} disagreements")


def self_test(matrices, templates):
    """Every corruption has to be noticed; for the drawn templates by the sketch solvers alone as well."""
    tried, missed = collections.Counter(), []

    def notice(group, label, what, failures):
        tried[group] += 1
        if not failures:
            missed.append(f"{label}: {what} ({group})")

    for label, case, r in matrices:
        for what, bad in case.corruptions(r):
            notice("matrices, NumPy", label, what, case.check(bad))
    for label, case, r in templates:
        for what, bad in case.corruptions(r):
            notice("templates, NumPy and sketches", label, what, case.check(bad))
            if case.slvs_dof is not None and not what.startswith("output"):
                notice("templates, sketch solvers alone", label, what, case.check(bad, numpy=False))
    for group, n in tried.items():
        print(f"{group}: {n} corrupted results tried")
    for m in missed[:40]:
        print("NOT NOTICED", m)
    print(f"{len(missed)} of {tried.total()} corruptions were not noticed")
    return missed if tried.total() else ["nothing was tried"]


def main():
    p = argparse.ArgumentParser()
    p.add_argument("files", type=Path)
    p.add_argument("--ezpz", required=True, help="the program built from oracles/ezpz")
    p.add_argument("--self-test", action="store_true")
    a = p.parse_args()
    failures = []
    matrices = [(f"matrix {i} ({r['kind']}, {r['rows']}x{r['cols']})", MatrixCase(r), r) for i, r in enumerate(json.loads((a.files / "matrices.json").read_text()))]
    templates = load_templates(json.loads((a.files / "templates.json").read_text()), a.ezpz, failures)
    if a.self_test:
        failures += self_test(matrices, templates)
    else:
        check(matrices, templates, failures)
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
