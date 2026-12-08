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

# The upstream branch: the file lives in the upstream package.
git -C "$repo" checkout -q -b up "$base"
mkdir -p "$repo/core/src/main/java/com/electronwill/nightconfig/core"
printf 'package com.electronwill.nightconfig.core;\n\npublic final class A {\n\tint value = 1;\n}\n' \
	> "$repo/core/src/main/java/com/electronwill/nightconfig/core/A.java"
git -C "$repo" add -A
git -C "$repo" commit -q -m "Add A"

sed -i 's/int value = 1;/int value = 2;/' "$repo/core/src/main/java/com/electronwill/nightconfig/core/A.java"
git -C "$repo" commit -q -am "Change A"
upstream_sha="$(git -C "$repo" rev-parse HEAD)"

# The fork branch: the same file, in the fork's package.
git -C "$repo" checkout -q main
mkdir -p "$repo/core/src/main/java/re/neotamia/nightconfig/core"
printf 'package re.neotamia.nightconfig.core;\n\npublic final class A {\n\tint value = 1;\n}\n' \
	> "$repo/core/src/main/java/re/neotamia/nightconfig/core/A.java"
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

# 1. Porting the commit rewrites the subject, adds the trailer and applies the change.
(cd "$repo" && "$port" --type 'fix(core)' "$upstream_sha")

subject="$(git -C "$repo" log -1 --format=%s)"
[ "$subject" = "fix(core): Change A" ] || fail "unexpected subject: $subject"

body="$(git -C "$repo" log -1 --format=%B)"
case "$body" in
*"Upstream-Commit: $upstream_sha"*) ;;
*) fail "the commit body has no Upstream-Commit trailer: $body" ;;
esac

ported_file="$repo/core/src/main/java/re/neotamia/nightconfig/core/A.java"
grep -q 'int value = 2;' "$ported_file" || fail "the ported change is missing from the fork file"
grep -q 'package re.neotamia.nightconfig.core;' "$ported_file" \
	|| fail "the ported file lost its package declaration"

# 2. Porting the same commit again is refused.
set +e
out="$(cd "$repo" && "$port" --type 'fix(core)' "$upstream_sha" 2>&1)"
status=$?
set -e
[ "$status" -eq 2 ] || fail "the second run must exit with 2, got $status: $out"
case "$out" in
*"already ported"*) ;;
*) fail "the second run must say 'already ported': $out" ;;
esac

echo "port.sh: ok"
