#!/usr/bin/env bash
#
# Lists the Java files that come from the upstream night-config, so that the formatter leaves them
# alone: reformatting one of them would make every later port of an upstream change conflict on it.
# A file comes from upstream when it is in the tree of the fork base (with the paths rewritten by
# rewrite.sed), or when a ported commit (one with an Upstream-Commit trailer) added it. Only the files
# that still exist are listed.
#
set -euo pipefail

usage() {
	cat <<'EOF'
Usage: scripts/upstream/formatter-excludes.sh [--check] [--registry UPSTREAM-SYNC.md] [--output FILE]

Writes the Java files that come from upstream, one path per line, sorted, to the list that the
Spotless configuration excludes.

  --check      do not write: exit 1 if the list is not up to date
  --registry   the registry that names the fork base (default: UPSTREAM-SYNC.md)
  --output     the list (default: config/spotless/upstream-files.txt)

It runs from the root of the repository, wherever it is called from: the paths above, and the ones
it lists, are relative to that root.

It needs the history down to the fork base (a full clone, or fetch-depth: 0 in CI).

Exit codes: 0 list written, or up to date with --check
            1 list out of date (--check)
            2 usage error, fork base not found
EOF
}

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
check=false
registry="UPSTREAM-SYNC.md"
output="config/spotless/upstream-files.txt"

while [ $# -gt 0 ]; do
	case "$1" in
		--check) check=true; shift ;;
		--registry) registry="${2:?--registry needs a value}"; shift 2 ;;
		--output) output="${2:?--output needs a value}"; shift 2 ;;
		-h|--help) usage; exit 0 ;;
		*) echo "error: unknown argument: $1" >&2; usage >&2; exit 2 ;;
	esac
done

# The paths of the fork base tree and of git log are relative to the root, and so is the list.
cd "$(git rev-parse --show-toplevel)"

[ -f "$registry" ] || { echo "error: registry not found: $registry" >&2; exit 2; }
base="$(sed -n 's/^- Fork base: `\([0-9a-f]\{40\}\)`.*/\1/p' "$registry" | head -n 1)"
[ -n "$base" ] || { echo "error: no 'Fork base' line in $registry" >&2; exit 2; }
git cat-file -e "$base^{commit}" 2>/dev/null || {
	echo "error: fork base $base is not in the history (shallow clone?)" >&2
	exit 2
}

list="$(
	{
		git ls-tree -r --name-only "$base" | sed -f "$here/rewrite.sed"
		git log --grep='^Upstream-Commit:' --diff-filter=A --name-only --format= HEAD
	} | grep '\.java$' | LC_ALL=C sort -u | while IFS= read -r path; do
		if [ -f "$path" ]; then printf '%s\n' "$path"; fi
	done
)"

if [ "$check" = true ]; then
	if [ "$list" != "$(cat "$output" 2>/dev/null)" ]; then
		echo "error: $output is out of date, run scripts/upstream/formatter-excludes.sh" >&2
		diff <(printf '%s\n' "$list") "$output" >&2 || true
		exit 1
	fi
	echo "$output is up to date"
	exit 0
fi

mkdir -p "$(dirname "$output")"
printf '%s\n' "$list" > "$output"
echo "wrote $(printf '%s\n' "$list" | grep -c .) paths to $output"
