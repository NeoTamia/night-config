#!/usr/bin/env bash
#
# Tests scripts/upstream/port.sh on a throwaway repository: an "upstream" branch with the original
# package names, and a "fork" branch with the rewritten ones.
#
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
port="$here/../port.sh"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

fail() {
	echo "error: $*" >&2
	exit 1
}

[ -x "$port" ] || fail "port.sh is missing or not executable: $port"

repo="$work/repo"
mkdir -p "$repo"
git -C "$repo" init -q -b main
git -C "$repo" config user.name "Port Test"
git -C "$repo" config user.email "port-test@example.com"

printf 'base\n' > "$repo/base.txt"
git -C "$repo" add base.txt
git -C "$repo" commit -q -m "Add the base file"
base="$(git -C "$repo" rev-parse HEAD)"

up_file="core/src/main/java/com/electronwill/nightconfig/core/A.java"
fork_file="core/src/main/java/re/neotamia/nightconfig/core/A.java"

write_up() {
	mkdir -p "$repo/$(dirname "$up_file")"
	printf 'package com.electronwill.nightconfig.core;\n\npublic final class A {\n\tint value = %s;\n}\n' "$1" \
		> "$repo/$up_file"
}

commit_up() {
	# commit_up <message> <value>
	write_up "$2"
	git -C "$repo" add -A
	git -C "$repo" commit -q -m "$1"
	git -C "$repo" rev-parse HEAD
}

# The upstream branch: the file lives in the upstream package.
git -C "$repo" checkout -q -b up "$base"
git -C "$repo" commit -q --allow-empty -m "Start the upstream branch"
upstream_add="$(commit_up "Add A" 1)"
upstream_change="$(commit_up "Change A" 2)"
# A subject long enough for git format-patch to fold it onto a continuation line.
long_subject="Change the value of A to three, with a subject long enough for git format-patch to fold it onto a continuation line"
upstream_long="$(commit_up "$long_subject" 3)"
# A subject that already carries the scope of the ported commit.
upstream_scoped="$(commit_up "core: Change A again" 4)"
# Both variants of a file: the rewriting rules map them onto one path.
mkdir -p "$repo/core/src/main/java17/com/electronwill/nightconfig/core"
printf 'package com.electronwill.nightconfig.core;\n\npublic final class D {\n}\n' \
	> "$repo/core/src/main/java17/com/electronwill/nightconfig/core/D.java"
printf 'package com.electronwill.nightconfig.core;\n\npublic final class D {\n}\n' \
	> "$repo/core/src/main/java/com/electronwill/nightconfig/core/D.java"
git -C "$repo" add -A
git -C "$repo" commit -q -m "Add D twice"
upstream_duplicate="$(git -C "$repo" rev-parse HEAD)"
# A change that the fork made differently: the port must conflict, not guess.
upstream_conflict="$(commit_up "Change A to five" 5)"

# The fork branch: the same file, in the fork's package.
git -C "$repo" checkout -q main
mkdir -p "$repo/core/src/main/java/re/neotamia/nightconfig/core"
printf 'package re.neotamia.nightconfig.core;\n\npublic final class A {\n\tint value = 1;\n}\n' \
	> "$repo/$fork_file"
git -C "$repo" add -A
git -C "$repo" commit -q -m "Add A for the fork"

# A history larger than the pipe buffer, so the "already ported" check is exercised against the
# SIGPIPE that piping git log into "grep -q" causes once the match comes before the end.
: > "$work/long-body.txt"
i=0
while [ "$i" -lt 6000 ]; do
	printf 'filler line %s of a history larger than the pipe buffer\n' "$i" >> "$work/long-body.txt"
	i=$((i + 1))
done
git -C "$repo" commit -q --allow-empty -F "$work/long-body.txt"

# A git that logs its arguments before handing them to the real one: the flags of an invocation are
# then observable, instead of being read from the source of port.sh.
mkdir -p "$work/bin"
real_git="$(command -v git)"
cat > "$work/bin/git" <<EOF
#!/usr/bin/env bash
printf '%s\n' "\$*" >> "$work/git-args.log"
exec "$real_git" "\$@"
EOF
chmod +x "$work/bin/git"

# 1. Porting the commit rewrites the subject, adds the trailer and applies the change.
(cd "$repo" && PATH="$work/bin:$PATH" "$port" --type 'fix(core)' "$upstream_change")

subject="$(git -C "$repo" log -1 --format=%s)"
[ "$subject" = "fix(core): Change A" ] || fail "unexpected subject: $subject"

body="$(git -C "$repo" log -1 --format=%B)"
case "$body" in
*"Upstream-Commit: $upstream_change"*) ;;
*) fail "the commit body has no Upstream-Commit trailer: $body" ;;
esac

ported_file="$repo/core/src/main/java/re/neotamia/nightconfig/core/A.java"
grep -q 'int value = 2;' "$ported_file" || fail "the ported change is missing from the fork file"
grep -q 'package re.neotamia.nightconfig.core;' "$ported_file" \
	|| fail "the ported file lost its package declaration"

# 2. Porting the same commit again is refused.
set +e
out="$(cd "$repo" && "$port" --type 'fix(core)' "$upstream_change" 2>&1)"
status=$?
set -e
[ "$status" -eq 2 ] || fail "the second run must exit with 2, got $status: $out"
case "$out" in
*"already ported"*) ;;
*) fail "the second run must say 'already ported': $out" ;;
esac

# 3. The patch carries full blob ids, so rebuild_merge_base never works from an ambiguous short id.
# The ambiguity it protects against (a short id matching several objects) cannot be built in a test
# repository, so what is checked is the flag that removes it: the git wrapper of test 1 recorded that
# format-patch really received --full-index.
grep -q '^format-patch -1 --full-index --stdout ' "$work/git-args.log" \
	|| fail "port.sh must pass --full-index to format-patch"

# 4. A long subject is not duplicated by the continuation line git format-patch folds it on.
(cd "$repo" && "$port" --type 'fix(core)' "$upstream_long")
subject="$(git -C "$repo" log -1 --format=%s)"
[ "$subject" = "fix(core): $long_subject" ] || fail "unexpected long subject: $subject"
tail_word="fold it onto a continuation line"
occurrences="$(git -C "$repo" log -1 --format=%B | grep -c "$tail_word" || true)"
[ "$occurrences" = "1" ] || fail "the tail of the long subject appears $occurrences times"
grep -q 'int value = 3;' "$ported_file" || fail "the long-subject commit was not applied"

# 5. A scope already present in the origin subject is not doubled.
(cd "$repo" && "$port" --type 'fix(core)' "$upstream_scoped")
subject="$(git -C "$repo" log -1 --format=%s)"
[ "$subject" = "fix(core): Change A again" ] || fail "the scope was doubled: $subject"
grep -q 'int value = 4;' "$ported_file" || fail "the scoped commit was not applied"

# 6. A commit that the rewriting rules map onto one path twice is refused, and nothing is applied.
head_before="$(git -C "$repo" rev-parse HEAD)"
set +e
out="$(cd "$repo" && "$port" --type 'feat(core)' "$upstream_duplicate" 2>&1)"
status=$?
set -e
[ "$status" -eq 2 ] || fail "a collapsing rewrite must exit with 2, got $status: $out"
case "$out" in
*"more than one file onto the same path"*) ;;
*) fail "the refusal must name the cause: $out" ;;
esac
case "$out" in
*"re/neotamia/nightconfig/core/D.java"*) ;;
*) fail "the refusal must name the path: $out" ;;
esac
[ "$(git -C "$repo" rev-parse HEAD)" = "$head_before" ] || fail "a refused port must not commit"

# 7. A conflicting commit stops with the recovery procedure, leaves real conflict markers and no
# commit.
printf 'package re.neotamia.nightconfig.core;\n\npublic final class A {\n\tint value = 99;\n}\n' \
	> "$ported_file"
git -C "$repo" commit -q -am "Use another value in the fork"
head_before="$(git -C "$repo" rev-parse HEAD)"
status_before="$(git -C "$repo" status --porcelain)"

set +e
out="$(cd "$repo" && "$port" --type 'fix(core)' "$upstream_conflict" 2>&1)"
status=$?
set -e

[ "$status" -eq 1 ] || fail "a conflict must exit with 1, got $status: $out"
case "$out" in
*"conflict while applying"*) ;;
*) fail "the conflict report must name the commit: $out" ;;
esac
case "$out" in
*"git am --continue"*) ;;
*) fail "the conflict report must document the recovery: $out" ;;
esac
[ "$(git -C "$repo" rev-parse HEAD)" = "$head_before" ] \
	|| fail "a conflicting port must not commit"
grep -q '^<<<<<<<' "$ported_file" || fail "the conflicting file has no conflict markers"
grep -q '^>>>>>>>' "$ported_file" || fail "the conflicting file has no conflict markers"
case "$(git -C "$repo" status --porcelain)" in
*'UU '*|*'AA '*) ;;
*) fail "the conflicting file is not unmerged: $(git -C "$repo" status --porcelain)" ;;
esac
(cd "$repo" && git am --abort)
[ "$(git -C "$repo" rev-parse HEAD)" = "$head_before" ] || fail "git am --abort must return to HEAD"
[ "$(git -C "$repo" status --porcelain)" = "$status_before" ] \
	|| fail "git am --abort must leave a clean worktree"

echo "port.sh: ok"
