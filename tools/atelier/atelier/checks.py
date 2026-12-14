"""The list of check results that the verification worker writes."""

from atelier.geometry import Point


class Checks:
    def __init__(self) -> None:
        self.results: list[dict] = []

    def add(self, subject: str, name: str, passed: bool, detail: str = "") -> bool:
        self.results.append({"subject": subject, "name": name, "passed": bool(passed), "detail": detail})
        return bool(passed)


def check_probes(checks: Checks, subject: str, name: str, contains, solid: list[Point], empty: list[Point]) -> None:
    wrong = [f"{p} should be solid" for p in solid if not contains(p)]
    wrong += [f"{p} should be empty" for p in empty if contains(p)]
    checks.add(subject, name, not wrong, "; ".join(wrong[:5]) if wrong else f"{len(solid)} solid, {len(empty)} empty")


def check_amount(checks: Checks, subject: str, name: str, value: float, wanted: float, tolerance: float) -> None:
    relative = (value - wanted) / wanted
    checks.add(subject, name, abs(relative) <= tolerance, f"relative error {relative:.2e}, limit {tolerance:.2e}")
