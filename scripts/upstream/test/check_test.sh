#!/usr/bin/env bash
#
# Tests scripts/upstream/check.sh on a throwaway repository: a base commit, three ordinary commits
# and a merge of a side branch.
#
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
check="$here/../check.sh"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

fail() {
	echo "error: $*" >&2
	exit 1
}

[ -x "$check" ] || fail "check.sh is missing or not executable: $check"

repo="$work/repo"
mkdir -p "$repo"
git -C "$repo" init -q -b main
git -C "$repo" config user.name "Check Test"
git -C "$repo" config user.email "check-test@example.com"

printf 'base\n' > "$repo/base.txt"
git -C "$repo" add base.txt
git -C "$repo" commit -q -m "Add the base file"
base="$(git -C "$repo" rev-parse HEAD)"

for i in 1 2 3; do
	printf '%s\n' "$i" > "$repo/file$i.txt"
	git -C "$repo" add "file$i.txt"
	git -C "$repo" commit -q -m "Commit $i"
	case "$i" in
		1) commit1="$(git -C "$repo" rev-parse HEAD)" ;;
		2) commit2="$(git -C "$repo" rev-parse HEAD)" ;;
		3) commit3="$(git -C "$repo" rev-parse HEAD)" ;;
	esac
done

# A side branch, merged into main: its commit is not a merge, the merge itself never is listed.
git -C "$repo" checkout -q -b side "$base"
printf 'side\n' > "$repo/side.txt"
git -C "$repo" add side.txt
git -C "$repo" commit -q -m "Side commit"
side="$(git -C "$repo" rev-parse HEAD)"
git -C "$repo" checkout -q main
# A squash merge of the port of commit1: the merge is not an origin commit, but its body keeps the
# Upstream-Commit trailer that port.sh wrote, which is what R4 checks.
git -C "$repo" merge -q --no-ff -m "Merge the side branch" -m "Upstream-Commit: $commit1" side
merge="$(git -C "$repo" rev-parse HEAD)"

row() {
	# row <sha> <status> <detail>
	printf '| `%s` | 2026-12-09 | Subject of %s | batch | %s | %s |\n' "$1" "$1" "$2" "$3"
}

write_registry() {
	local file="$1"
	{
		echo '# Synchronization with the upstream night-config'
		echo ''
		echo '- Origin: https://github.com/TheElectronWill/night-config (branch `master`)'
		echo "- Fork base: \`$base\` (2025-08-08, upstream tag \`v3.8.3\`)"
		echo '- Merge commits are not listed.'
		echo ''
		echo '| SHA | Date | Upstream subject | Batch | Status | Detail |'
		echo '|---|---|---|---|---|---|'
		cat
	} > "$file"
}

complete_registry() {
	{
		row "$commit1" 'pending' ''
		row "$commit2" 'pending' ''
		row "$commit3" 'pending' ''
		row "$side" 'pending' ''
	} | write_registry "$1"
}

registry="$work/registry.md"

# 1. A complete registry is valid and up to date.
complete_registry "$registry"
set +e
out="$(cd "$repo" && "$check" --registry "$registry" --ref main 2>&1)"
status=$?
set -e
[ "$status" -eq 0 ] || fail "a complete registry must exit 0, got $status: $out"

# 2. A missing line is reported, with the SHA of the missing commit, and never the merge.
{
	row "$commit1" 'pending' ''
	row "$commit2" 'pending' ''
	row "$side" 'pending' ''
} | write_registry "$registry"
set +e
out="$(cd "$repo" && "$check" --registry "$registry" --ref main 2>&1)"
status=$?
set -e
[ "$status" -eq 1 ] || fail "a missing commit must exit 1, got $status: $out"
case "$out" in
*"$commit3"*) ;;
*) fail "the output must contain the missing commit $commit3: $out" ;;
esac
case "$out" in
*"$merge"*) fail "the merge commit must never be requested: $out" ;;
*) ;;
esac

# 3. An invalid registry is refused, one case per rule.
expect_invalid() {
	local label="$1" file="$2"
	set +e
	out="$(cd "$repo" && "$check" --registry "$file" --ref main 2>&1)"
	status=$?
	set -e
	[ "$status" -eq 2 ] || fail "$label must exit 2, got $status: $out"
}

# R3: unknown status.
{
	row "$commit1" 'done' ''
	row "$commit2" 'pending' ''
	row "$commit3" 'pending' ''
	row "$side" 'pending' ''
} | write_registry "$work/r3.md"
expect_invalid "R3 unknown status" "$work/r3.md"

# R5: 'declined' without a reason.
{
	row "$commit1" 'declined' ''
	row "$commit2" 'pending' ''
	row "$commit3" 'pending' ''
	row "$side" 'pending' ''
} | write_registry "$work/r5.md"
expect_invalid "R5 discarded without a reason" "$work/r5.md"

# R4: 'ported' without the trailer of the origin commit nor a pull request.
{
	row "$commit2" 'ported' 'port later'
	row "$commit1" 'pending' ''
	row "$commit3" 'pending' ''
	row "$side" 'pending' ''
} | write_registry "$work/r4.md"
expect_invalid "R4 ported without a reference" "$work/r4.md"

# R4: a fork SHA is not a reference any more, a squash merge rewrites it.
{
	row "$commit2" 'ported' "\`deadbee\`"
	row "$commit1" 'pending' ''
	row "$commit3" 'pending' ''
	row "$side" 'pending' ''
} | write_registry "$work/r4sha.md"
expect_invalid "R4 ported citing a fork SHA" "$work/r4sha.md"

# R4: a pull request number is not a reference either, only the trailer of the history is.
{
	row "$side" 'ported' '#12'
	row "$commit1" 'pending' ''
	row "$commit2" 'pending' ''
	row "$commit3" 'pending' ''
} | write_registry "$work/r4pr.md"
expect_invalid "R4 ported citing a pull request number" "$work/r4pr.md"

# R7: the same SHA twice.
{
	row "$commit1" 'pending' ''
	row "$commit1" 'pending' ''
	row "$commit2" 'pending' ''
	row "$commit3" 'pending' ''
	row "$side" 'pending' ''
} | write_registry "$work/r7.md"
expect_invalid "R7 duplicate SHA" "$work/r7.md"

# R1: no base line.
{
	echo '# Synchronization with the upstream night-config'
	echo ''
	echo '- Origin: https://github.com/TheElectronWill/night-config (branch `master`)'
	echo ''
	echo '| SHA | Date | Upstream subject | Batch | Status | Detail |'
	echo '|---|---|---|---|---|---|'
	row "$commit1" 'pending' ''
} > "$work/r1.md"
expect_invalid "R1 missing base" "$work/r1.md"

# 4. Valid statuses: 'ported' proven by an Upstream-Commit trailer, 'declined' with a reason,
# 'pending' with a note.
{
	row "$commit1" 'ported' 'version hunk removed'
	row "$commit2" 'declined' 'targets another library; proof: a test'
	row "$commit3" 'pending' 'conflict expected'
	row "$side" 'pending' ''
} | write_registry "$registry"
set +e
out="$(cd "$repo" && "$check" --registry "$registry" --ref main 2>&1)"
status=$?
set -e
[ "$status" -eq 0 ] || fail "every valid status must be accepted, got $status: $out"

# 5. --format issue writes the body of the issue, with a link to the origin commit.
{
	row "$commit1" 'pending' ''
	row "$commit2" 'pending' ''
	row "$side" 'pending' ''
} | write_registry "$registry"
set +e
out="$(cd "$repo" && "$check" --registry "$registry" --ref main --format issue 2>&1)"
status=$?
set -e
[ "$status" -eq 1 ] || fail "--format issue must keep the exit code 1, got $status: $out"
case "$out" in
*"https://github.com/TheElectronWill/night-config/commit/$commit3"*) ;;
*) fail "--format issue must link the missing commit: $out" ;;
esac
case "$out" in
*'|'*'SHA'*) ;;
*'| '*) ;;
*) fail "--format issue must write a Markdown table: $out" ;;
esac

# 6. --format issue on a complete registry exits 0 and lists nothing.
complete_registry "$registry"
set +e
out="$(cd "$repo" && "$check" --registry "$registry" --ref main --format issue 2>&1)"
status=$?
set -e
[ "$status" -eq 0 ] || fail "--format issue on a complete registry must exit 0, got $status: $out"
case "$out" in
*"https://github.com/TheElectronWill/night-config/commit/"*)
	fail "--format issue must not link a commit of a complete registry: $out"
	;;
*) ;;
esac

echo "check.sh: ok"
