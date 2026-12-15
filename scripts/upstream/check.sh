#!/usr/bin/env bash
#
# Checks that every commit of TheElectronWill/night-config after the fork base is listed in the
# synchronization registry, with a valid status. Rules R1 to R7 come from
# specs/001-serde-seam-upstream-sync/contracts/upstream-sync-registry.md section 1.
#
# A 'ported' row is proven by the Upstream-Commit trailer that port.sh wrote and that a squash merge
# keeps in the squashed body: the SHAs of the fork are not stable enough to be cited, and nothing in
# the registry itself is a proof (R4).
#
set -euo pipefail

ORIGIN_URL="https://github.com/TheElectronWill/night-config"

usage() {
	cat <<'EOF'
Usage: scripts/upstream/check.sh [--registry UPSTREAM-SYNC.md] [--ref upstream/master] [--format text|issue]

Checks that every upstream commit after the fork base is listed in the registry, with a valid status.

  --registry   the registry to read (default: UPSTREAM-SYNC.md)
  --ref        the upstream reference to compare with (default: upstream/master)
  --format     text, or issue for the body of the GitHub issue

Exit codes: 0 registry valid and complete
            1 registry valid, upstream commits missing from it
            2 registry invalid (format rules R1-R7), unknown ref, or usage error
EOF
}

die_usage() {
	echo "error: $*" >&2
	usage >&2
	exit 2
}

die_invalid() {
	echo "error: invalid registry: $*" >&2
	exit 2
}

registry="UPSTREAM-SYNC.md"
ref="upstream/master"
format="text"

while [ $# -gt 0 ]; do
	case "$1" in
		--registry) [ $# -ge 2 ] || die_usage "--registry requires a value" ; registry="$2" ; shift 2 ;;
		--registry=*) registry="${1#--registry=}" ; shift ;;
		--ref) [ $# -ge 2 ] || die_usage "--ref requires a value" ; ref="$2" ; shift 2 ;;
		--ref=*) ref="${1#--ref=}" ; shift ;;
		--format) [ $# -ge 2 ] || die_usage "--format requires a value" ; format="$2" ; shift 2 ;;
		--format=*) format="${1#--format=}" ; shift ;;
		-h|--help) usage ; exit 0 ;;
		*) die_usage "unknown argument: $1" ;;
	esac
done

case "$format" in
	text|issue) ;;
	*) die_usage "unknown format: $format" ;;
esac

[ -f "$registry" ] || die_invalid "no such registry: $registry"
git rev-parse --verify "$ref" >/dev/null 2>&1 || die_invalid "unknown ref: $ref (run: git fetch upstream)"

# The Upstream-Commit trailers of the current history: the proof that an origin commit was ported.
# They survive a squash merge, which rewrites the SHAs of the fork, so they are what a 'ported'
# row is checked against (R4).
trailers="$(git log --format=%B | sed -n 's/^Upstream-Commit: *\([0-9a-f]\{7,40\}\)$/\1/p' | sort -u)"

# Tells whether an origin SHA was ported, by finding a trailer of the history that starts with it.
is_ported() {
	local wanted="$1" trailer
	while IFS= read -r trailer; do
		case "$trailer" in
			"$wanted"*) return 0 ;;
		esac
	done <<<"$trailers"
	return 1
}

# R1: one base line, with a SHA of at least 7 characters.
base="$(sed -n 's/.*Fork base *: *`\([0-9a-fA-F]\{7,40\}\)`.*/\1/p' "$registry" | head -n 1)"
[ -n "$base" ] || die_invalid "R1: no line 'Fork base: \`<sha>\`'"

cell() {
	printf '%s\n' "$2" | awk -F'|' -v i="$1" '{ v = $(i); gsub(/^[ \t]+|[ \t]+$/, "", v); print v }'
}

shas=()
seen=""
while IFS= read -r line; do
	case "$line" in
		'| `'*) ;;
		*) continue ;;
	esac

	sha_cell="$(cell 2 "$line")"
	status="$(cell 6 "$line")"
	detail="$(cell 7 "$line")"

	case "$sha_cell" in
		\`*\`) sha="${sha_cell#\`}" ; sha="${sha%\`}" ;;
		*) die_invalid "R2: the first cell of a commit row must be a SHA in backticks: $line" ;;
	esac
	case "$sha" in
		''|*[!0-9a-f]*) die_invalid "R2: the SHA must be lowercase hexadecimal: $line" ;;
	esac
	[ "${#sha}" -ge 7 ] && [ "${#sha}" -le 40 ] \
		|| die_invalid "R2: the SHA must have 7 to 40 characters: $line"

	case "$status" in
		'ported'|'pending'|'declined') ;;
		*) die_invalid "R3: unknown status '$status' (expected ported, pending or declined)" ;;
	esac

	if [ "$status" = 'ported' ] && ! is_ported "$sha"; then
		die_invalid "R4: a 'ported' row needs an 'Upstream-Commit: $sha' trailer in the history: $line"
	fi
	if [ "$status" = 'declined' ] && [ -z "$detail" ]; then
		die_invalid "R5: a 'declined' row needs a reason in its detail: $line"
	fi

	case "$seen" in
		*"|${sha}|"*) die_invalid "R7: the SHA $sha is listed more than once" ;;
	esac
	seen="${seen}|${sha}|"
	shas+=("$sha")
done < "$registry"

# Completeness: every upstream commit that is not a merge, after the base, has a registry line whose
# SHA is a prefix of it.
commits="$(git rev-list --no-merges --reverse "${base}..${ref}")" \
	|| die_invalid "cannot list the commits of ${base}..${ref}"

missing=()
while IFS= read -r commit; do
	[ -n "$commit" ] || continue
	listed=0
	for entry in ${shas[@]+"${shas[@]}"}; do
		case "$commit" in
			"$entry"*) listed=1 ; break ;;
		esac
	done
	[ "$listed" -eq 1 ] || missing+=("$commit")
done <<< "$commits"

missing_count=${#missing[@]}

if [ "$format" = 'text' ]; then
	if [ "$missing_count" -eq 0 ]; then
		echo "registry up to date: every upstream commit after $base is listed"
		exit 0
	fi
	echo "registry incomplete: $missing_count upstream commit(s) after $base are not listed" >&2
	for commit in "${missing[@]}"; do
		printf '%s %s %s\n' "$commit" "$(git log -1 --format='%ad' --date=short "$commit")" \
			"$(git log -1 --format='%s' "$commit")"
	done
	exit 1
fi

# --format issue: the body of the upstream-sync issue.
echo "The changes of \`${ORIGIN_URL}\` published after the fork base are not all"
echo "listed in \`UPSTREAM-SYNC.md\`."
echo ""
echo "- Fork base: \`${base}\`"
echo "- Unlisted upstream commits: **${missing_count}**"
echo ""
if [ "$missing_count" -gt 0 ]; then
	echo "| SHA | Date | Author | Subject | Link |"
	echo "|---|---|---|---|---|"
	for commit in "${missing[@]}"; do
		date="$(git log -1 --format='%ad' --date=short "$commit")"
		author="$(git log -1 --format='%an' "$commit")"
		subject="$(git log -1 --format='%s' "$commit" | tr '|' '/')"
		printf '| `%s` | %s | %s | %s | %s |\n' "${commit:0:7}" "$date" "$author" "$subject" \
			"${ORIGIN_URL}/commit/${commit}"
	done
	echo ""
	echo "Add one line per commit to \`UPSTREAM-SYNC.md\` (see \"Porting a change\"), then run"
	echo "\`scripts/upstream/check.sh\` again."
fi

[ "$missing_count" -eq 0 ] && exit 0
exit 1
