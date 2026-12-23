# Contributing (DCO chosen by the owner, OQ-19; in force when this file is merged)

By contributing you agree your contribution is licensed under AGPL-3.0-or-later (inbound = outbound), including the additional
permission in `NOTICE`, and you certify the Developer Certificate of Origin 1.1 (https://developercertificate.org/): sign every commit
with `git commit -s`, which adds `Signed-off-by: Your Name <you@example.com>`. Use your real name; pseudonymous sign-offs are for the
maintainer to decide.

Rules that also protect the licence (see `AGENTS.md`): do not copy code from unlicensed or incompatible projects (for example
`Bluetooth-Calipers` has no licence); do not vendor Sylvac libraries or PDFs; keep Google Mobile Services, ARCore and ML Kit out of the
`foss` flavour; run OpenSCAD only as a separate process; label evidence honestly and never present a hypothesis as a result.

A CI check (`.github/workflows/dco.yml`) fails a pull request when any of its commits lacks the sign-off; fix it with `git rebase --signoff` or `git commit --amend -s`. Commits by bots such as Renovate are exempt. A pull request needs green CI and an adversarial review before merge.

`check` also runs a claims lint (`./gradlew claimsLint`): UI strings, export text and `README.md` must not use the claims prohibited in `docs/MVP.md` section 6.2. Reword rather than add an exception. A disclaimer that has to name a term goes, as its exact sentence with a reason, into `config/claims-lint-allow.txt`, which is reviewed like code.

`check` also runs a dependency audit (`./gradlew :app:dependencyAudit`): Google Mobile Services, ARCore, Firebase, ML Kit and Play libraries fail the `foss` flavour, and every runtime module must declare a licence on the allow-list in `docs/LICENSING_AND_PRIVACY.md` section 8. An unknown licence fails. Adding a spelling of an allowed licence to `Licences.kt` in `build-logic` is a fix; adding a licence is a decision for the maintainer. `./gradlew :app:apkAudit` builds the APKs and checks that native libraries are 16 KB aligned and that a bundled model weight is listed in `config/models.lock`.
