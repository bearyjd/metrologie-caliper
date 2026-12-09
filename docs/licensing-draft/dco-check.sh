#!/usr/bin/env bash
# DRAFT DCO check: every non-merge commit in BASE..HEAD must carry a Signed-off-by line. Usage: dco-check.sh <base-ref> [head-ref]
set -euo pipefail
base="${1:?base ref}"; head="${2:-HEAD}"; bad=0
for c in $(git rev-list --no-merges "$base..$head"); do
  if ! git log -1 --format=%B "$c" | grep -qE '^Signed-off-by: .+ <.+>$'; then echo "missing Signed-off-by: $(git log -1 --format='%h %s' "$c")"; bad=1; fi
done
exit $bad
