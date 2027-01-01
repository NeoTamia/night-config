#!/usr/bin/env bash
#
# Tests scripts/upstream/formatter-excludes.sh on a throwaway repository: an upstream base with two
# Java files, a fork commit that renames the package, deletes one file and adds its own, then a port
# that adds an upstream file.
#
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
script="$here/../formatter-excludes.sh"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

fail() {
	echo "error: $*" >&2
	exit 1
}

[ -x "$script" ] || fail "formatter-excludes.sh is missing or not executable: $script"

repo="$work/repo"
mkdir -p "$repo"
git -C "$repo" init -q -b main
git -C "$repo" config user.name "Excludes Test"
git -C "$repo" config user.email "excludes-test@example.com"
cd "$repo"

up=core/src/main/java/com/electronwill/nightconfig/core
mkdir -p "$up" core/src/main/java17/com/electronwill/nightconfig/core
printf 'class Config {}\n' > "$up/Config.java"
printf 'class Gone {}\n' > "$up/Gone.java"
printf 'class Record {}\n' > core/src/main/java17/com/electronwill/nightconfig/core/Record.java
printf 'readme\n' > README.md
git add -A
git commit -q -m "Upstream base"
base="$(git rev-parse HEAD)"

# The fork: package renamed, java17 merged into java, one upstream file deleted, one fork file added.
fork=core/src/main/java/re/neotamia/nightconfig/core
mkdir -p "$fork"
git mv -k "$up/Config.java" "$fork/Config.java"
git mv -k core/src/main/java17/com/electronwill/nightconfig/core/Record.java "$fork/Record.java"
git rm -q "$up/Gone.java"
printf 'class ForkOnly {}\n' > "$fork/ForkOnly.java"
git add -A
git commit -q -m "feat: fork the project"

# A port that adds an upstream file, and an ordinary fork commit that adds another one.
printf 'class Ported {}\n' > "$fork/Ported.java"
git add -A
git commit -q -m "feat: port an upstream change" -m "Upstream-Commit: 0123456789abcdef0123456789abcdef01234567"
printf 'class ForkToo {}\n' > "$fork/ForkToo.java"
git add -A
git commit -q -m "feat: add a fork class"

printf -- '- Fork base: `%s` (upstream tag)\n' "$base" > UPSTREAM-SYNC.md

"$script" >/dev/null || fail "the script failed"
expected="$(printf '%s\n' "$fork/Config.java" "$fork/Ported.java" "$fork/Record.java")"
actual="$(cat config/spotless/upstream-files.txt)"
[ "$actual" = "$expected" ] || fail "unexpected list:
$actual
expected:
$expected"

"$script" --check >/dev/null || fail "--check fails on an up-to-date list"
(cd "$fork" && "$script" --check >/dev/null) || fail "--check fails when called from a subdirectory"

printf '%s\n' "$fork/Config.java" > config/spotless/upstream-files.txt
set +e
"$script" --check >/dev/null 2>&1
status=$?
set -e
[ "$status" -eq 1 ] || fail "--check on a stale list: exit $status, expected 1"

printf -- '- Fork base: none\n' > UPSTREAM-SYNC.md
set +e
"$script" >/dev/null 2>&1
status=$?
set -e
[ "$status" -eq 2 ] || fail "registry without a fork base: exit $status, expected 2"

echo "formatter-excludes.sh: all tests passed"
