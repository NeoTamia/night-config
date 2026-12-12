#!/usr/bin/env bash
#
# Tests the upstream port tooling: first the path and package rewriting rules on a sample patch,
# then every scripts/upstream/test/*_test.sh script.
#
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
upstream_dir="$(cd "$here/.." && pwd)"
fixtures="$here/fixtures"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

echo "== rewrite.sed on the sample patch"
sed -f "$upstream_dir/rewrite.sed" "$fixtures/sample.patch" > "$work/sample.actual.patch"
if ! diff -u "$fixtures/sample.expected.patch" "$work/sample.actual.patch"; then
	echo "error: rewrite.sed does not produce the expected patch" >&2
	exit 1
fi

for test_script in "$here"/*_test.sh; do
	[ -e "$test_script" ] || continue
	echo "== $(basename "$test_script")"
	bash "$test_script"
done

echo "all upstream port tests passed"
