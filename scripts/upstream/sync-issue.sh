#!/usr/bin/env bash
#
# Keeps a single open 'upstream-sync' issue in sync with the result of scripts/upstream/check.sh:
# creates it when upstream commits are missing, updates it while they still are, and comments then
# closes it once the registry covers everything.
#
set -euo pipefail

GH="${GH:-gh}"
LABEL="upstream-sync"

usage() {
	cat <<'EOF'
Usage: scripts/upstream/sync-issue.sh <check-exit-code> <issue-body-file> <origin-sha>

  <check-exit-code>  the exit code of scripts/upstream/check.sh (0 up to date, 1 missing, 2 invalid)
  <issue-body-file>  the body of the issue, as written by check.sh --format issue
  <origin-sha>       the upstream commit that was checked

Env: GH (default: gh), the GitHub CLI to call; the tests replace it with a fake script.
Exit: 0 action done or nothing to do, 2 invalid registry (code 2) or usage error.
EOF
}

die_usage() {
	echo "error: $*" >&2
	usage >&2
	exit 2
}

[ $# -eq 3 ] || die_usage "expected three arguments, got $#"

code="$1"
body="$2"
origin="$3"

case "$code" in
	0|1|2) ;;
	*) die_usage "unknown check exit code: $code" ;;
esac

# An invalid registry fails the job: GitHub notifies the maintainer of the failure.
if [ "$code" = '2' ]; then
	echo "error: the synchronization registry is invalid, see the check.sh output" >&2
	exit 2
fi

[ -f "$body" ] || die_usage "no such body file: $body"

number="$("$GH" issue list --label "$LABEL" --state open --json number --jq '.[0].number')"
case "$number" in
	''|'null') number='' ;;
esac

if [ "$code" = '1' ]; then
	missing="$(grep -c '^| `' "$body" || true)"
	title="Upstream sync: ${missing} upstream change(s) not listed in the registry"
	if [ -z "$number" ]; then
		"$GH" label create "$LABEL" --force >/dev/null 2>&1 || true
		"$GH" issue create --title "$title" --body-file "$body" --label "$LABEL"
	else
		"$GH" issue edit "$number" --title "$title" --body-file "$body"
	fi
elif [ -n "$number" ]; then
	"$GH" issue comment "$number" --body "Registry up to date (${origin})."
	"$GH" issue close "$number"
fi

exit 0
