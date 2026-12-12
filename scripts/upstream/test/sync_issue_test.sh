#!/usr/bin/env bash
#
# Tests scripts/upstream/sync-issue.sh with a fake gh: the script must create, update, comment and
# close at most one 'upstream-sync' issue, and never write when the registry is invalid.
#
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
sync_issue="$here/../sync-issue.sh"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

fail() {
	echo "error: $*" >&2
	exit 1
}

[ -x "$sync_issue" ] || fail "sync-issue.sh is missing or not executable: $sync_issue"

# A fake gh: records its arguments, simulates the list of the open issue, and creates that issue.
cat > "$work/gh" <<'FAKE'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >> "$GH_LOG"
case "$*" in
	issue\ create*) printf '7\n' > "$GH_ISSUE_STATE" ;;
	issue\ list*)
		if [ -f "$GH_ISSUE_STATE" ]; then
			cat "$GH_ISSUE_STATE"
		fi
		;;
esac
exit 0
FAKE
chmod +x "$work/gh"

missing_body="$work/missing.md"
cat > "$missing_body" <<'BODY'
- Base du fork : `a3f403b26eb8cfd8a87ab4d49418798b6e8efe3b`
- Commits d'origine non répertoriés : **1**

| SHA | Date | Auteur | Sujet | Lien |
|---|---|---|---|---|
| `1234567` | 2026-12-09 | Test | Commit | https://github.com/TheElectronWill/night-config/commit/1234567 |
BODY

current_body="$work/current.md"
cat > "$current_body" <<'BODY'
- Base du fork : `a3f403b26eb8cfd8a87ab4d49418798b6e8efe3b`
- Commits d'origine non répertoriés : **0**
BODY

log="$work/gh.log"
state="$work/issue.state"

reset() {
	: > "$log"
	rm -f "$state"
}

run() {
	# run <check-exit-code> <body-file>
	GH="$work/gh" GH_LOG="$log" GH_ISSUE_STATE="$state" \
		"$sync_issue" "$1" "$2" "0123456789abcdef0123456789abcdef01234567"
}

# 1. Missing commits and no open issue: the label and the issue are created.
reset
run 1 "$missing_body" || fail "case 1 must exit 0"
grep -q 'label create upstream-sync' "$log" || fail "case 1 must create the label: $(cat "$log")"
grep -q 'issue create' "$log" || fail "case 1 must create the issue: $(cat "$log")"
grep -q -- '--body-file' "$log" || fail "case 1 must pass the body file: $(cat "$log")"

# 2. Missing commits and an open issue: the issue is updated, never recreated.
reset
printf '7\n' > "$state"
run 1 "$missing_body" || fail "case 2 must exit 0"
grep -q 'issue edit 7' "$log" || fail "case 2 must edit issue 7: $(cat "$log")"
grep -q -- '--title' "$log" || fail "case 2 must replace the title: $(cat "$log")"
grep -q -- '--body-file' "$log" || fail "case 2 must replace the body: $(cat "$log")"
if grep -q 'issue create' "$log"; then
	fail "case 2 must not create another issue: $(cat "$log")"
fi

# 3. Up to date and an open issue: a comment, then the issue is closed.
reset
printf '7\n' > "$state"
run 0 "$current_body" || fail "case 3 must exit 0"
grep -q 'issue comment 7' "$log" || fail "case 3 must comment issue 7: $(cat "$log")"
grep -q 'issue close 7' "$log" || fail "case 3 must close issue 7: $(cat "$log")"

# 4. Up to date and no open issue: nothing to write.
reset
run 0 "$current_body" || fail "case 4 must exit 0"
for forbidden in 'issue create' 'issue edit' 'issue comment' 'issue close' 'label create'; do
	if grep -q "$forbidden" "$log"; then
		fail "case 4 must not call '$forbidden': $(cat "$log")"
	fi
done

# 5. Invalid registry: the job fails, and nothing is written.
reset
set +e
out="$(GH="$work/gh" GH_LOG="$log" GH_ISSUE_STATE="$state" \
	"$sync_issue" 2 "$missing_body" "0123456789abcdef0123456789abcdef01234567" 2>&1)"
status=$?
set -e
[ "$status" -eq 2 ] || fail "case 5 must exit 2, got $status: $out"
[ -s "$log" ] && fail "case 5 must not call gh: $(cat "$log")"

# 6. Two runs in a row, the second one seeing the issue created by the first: a single creation.
reset
run 1 "$missing_body" || fail "case 6 first run must exit 0"
run 1 "$missing_body" || fail "case 6 second run must exit 0"
creations="$(grep -c 'issue create' "$log" || true)"
[ "$creations" = '1' ] || fail "at most one issue may be created, got $creations: $(cat "$log")"
editions="$(grep -c 'issue edit 7' "$log" || true)"
[ "$editions" = '1' ] || fail "the second run must update issue 7, got $editions: $(cat "$log")"

echo "sync-issue.sh: ok"
