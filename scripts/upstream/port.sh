#!/usr/bin/env bash
#
# Ports a commit from TheElectronWill/night-config onto this fork: adapts the package names and the
# multi-release source paths, applies the requested conventional commit type, and records the
# original commit in an Upstream-Commit trailer.
#
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
rewrite_rules="$script_dir/rewrite.sed"

usage() {
	cat <<'EOF'
Usage: scripts/upstream/port.sh --type <type(scope)> <sha>...

  --type    conventional commit prefix of the ported commit, e.g. 'fix(toml)', 'feat(toml)'
  <sha>     upstream commits, in chronological order

Requires a clean worktree and every <sha> present locally (run: git fetch upstream).
Exit codes: 0 all applied, 1 conflict (git am stopped), 2 usage error, unknown or already ported sha.
EOF
}

die_usage() {
	echo "error: $*" >&2
	usage >&2
	exit 2
}

type=""
shas=()
while [ $# -gt 0 ]; do
	case "$1" in
		--type)
			[ $# -ge 2 ] || die_usage "--type requires a value"
			type="$2"
			shift 2
			;;
		--type=*) type="${1#--type=}" ; shift ;;
		-h|--help) usage ; exit 0 ;;
		--) shift ; while [ $# -gt 0 ]; do shas+=("$1"); shift; done ;;
		-*) die_usage "unknown option: $1" ;;
		*) shas+=("$1") ; shift ;;
	esac
done

[ -n "$type" ] || die_usage "--type is required"
[ "${#shas[@]}" -gt 0 ] || die_usage "at least one commit is required"
[ -f "$rewrite_rules" ] || { echo "error: missing rewriting rules: $rewrite_rules" >&2; exit 2; }

if [ -n "$(git status --porcelain)" ]; then
	echo "error: the worktree is not clean; commit or stash your changes first." >&2
	exit 2
fi

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# Rewrites the "index <pre>..<post>" lines so that <pre> is the blob of the pre-image after the
# rewriting rules. The rewriting changes the text of the patch, so the blobs recorded by
# git format-patch no longer describe an ancestor git can merge against: without this, git am -3
# refuses the patch instead of reporting the real conflicts.
rebuild_merge_base() {
	local input="$1" output="$2" line pre rest new_pre
	: > "$output"
	while IFS= read -r line || [ -n "$line" ]; do
		case "$line" in
			index\ *..*)
				pre="${line#index }"
				pre="${pre%%..*}"
				rest="${line#index "${pre}"}"
				if [ "${pre}" != "0000000" ] && git cat-file -e "${pre}" 2>/dev/null; then
					new_pre="$(git cat-file blob "${pre}" | sed -f "$rewrite_rules" | git hash-object -w --stdin)"
					line="index ${new_pre}${rest}"
				fi
				;;
		esac
		printf '%s\n' "$line" >> "$output"
	done < "$input"
}

for sha in "${shas[@]}"; do
	if ! git cat-file -e "${sha}^{commit}" 2>/dev/null; then
		echo "error: unknown commit: $sha" >&2
		echo "run: git fetch upstream" >&2
		exit 2
	fi
	full_sha="$(git rev-parse "${sha}^{commit}")"

	# The history is captured first: piping git log into "grep -q" makes grep exit at the first
	# match, so git log dies of SIGPIPE and pipefail turns that into a failed condition. The
	# bug only shows up on a history larger than the pipe buffer.
	history="$(git log --format=%B HEAD)"
	if grep -qx "Upstream-Commit: $full_sha" <<<"$history"; then
		echo "error: commit $sha is already ported" >&2
		exit 2
	fi

	subject="$(git log -1 --format=%s "$full_sha")"

	# Adapt the packages and the source paths, then the subject.
	git format-patch -1 --stdout "$full_sha" | sed -f "$rewrite_rules" > "$work/raw.patch"
	awk -v subject="$type: $subject" '
		!rewritten && /^Subject: / {
			line = $0
			if (match(line, /^Subject: \[PATCH[^]]*\] /)) {
				printf "%s%s\n", substr(line, 1, RLENGTH), subject
			} else {
				printf "Subject: %s\n", subject
			}
			rewritten = 1
			next
		}
		{ print }
	' "$work/raw.patch" > "$work/subject.patch"

	# git interpret-trailers must only see the commit message, not the diff.
	if ! grep -qx -- '---' "$work/subject.patch"; then
		echo "error: $sha does not look like a git format-patch file" >&2
		exit 2
	fi
	sed -n '1,/^---$/p' "$work/subject.patch" | sed '$d' > "$work/message.txt"
	sed -n '/^---$/,$p' "$work/subject.patch" > "$work/rest.txt"
	git interpret-trailers --in-place --trailer "Upstream-Commit: $full_sha" "$work/message.txt"
	cat "$work/message.txt" "$work/rest.txt" > "$work/port.patch"
	rebuild_merge_base "$work/port.patch" "$work/port.fixed.patch"

	head_before="$(git rev-parse HEAD)"
	if ! git am -3 "$work/port.fixed.patch"; then
		{
			echo ""
			echo "error: conflict while applying $full_sha"
			conflicts="$(git diff --name-only --diff-filter=U)"
			if [ -z "$conflicts" ]; then
				conflicts="$(git status --porcelain)"
			fi
			echo "conflicting files:"
			echo "$conflicts"
			echo ""
			echo "Next steps:"
			echo "  1. resolve the conflicts in the files above"
			echo "  2. git add the resolved files"
			echo "  3. git am --continue"
			echo "  4. update UPSTREAM-SYNC.md: set this commit's status to \"reprise\","
			echo "     citing the SHA of the commit created in the fork"
		} >&2
		exit 1
	fi

	# git am succeeds without committing when the patch is already applied ("No changes").
	if [ "$(git rev-parse HEAD)" = "$head_before" ]; then
		echo "error: commit $sha changed nothing; it is already ported" >&2
		exit 2
	fi

	echo "ported $sha as $(git rev-parse --short HEAD): $type: $subject"
done

echo ""
echo "All commits applied. Update UPSTREAM-SYNC.md: set their status to \"reprise\", citing the SHA"
echo "of the fork commit created for each of them."
