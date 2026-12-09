#!/usr/bin/env bash
# DCO check: every non-merge commit in BASE..HEAD must carry "Signed-off-by: Name <email>", except commits authored by bots
# (e.g. Renovate), whose changes are reviewed and merged by a maintainer. Usage: dco-check.sh <base-ref> [head-ref]
set -euo pipefail
base="${1:?base ref}"; head="${2:-HEAD}"; bad=0
for c in $(git rev-list --no-merges "$base..$head"); do
  author="$(git log -1 --format='%an' "$c")"
  if [[ "$author" == *"[bot]" || "$author" == "renovate"* ]]; then continue; fi
  if ! git log -1 --format=%B "$c" | grep -qE '^Signed-off-by: .+ <.+>$'; then
    echo "missing Signed-off-by: $(git log -1 --format='%h %s' "$c") (fix with: git commit --amend -s, or git rebase --signoff)"; bad=1
  fi
done
exit $bad
