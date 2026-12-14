#!/usr/bin/env bash
# Tests for check-no-private-repo-references.sh (#690). Run with:
#   bash .github/scripts/test-check-no-private-repo-references.sh
#
# Every case runs the check in a temporary Git repository of its own, holding only the files the case tracks.
#
# The forbidden spellings are built at run time and never written out in this file: a literal would make the check
# fail on this repository.

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
readonly CHECK="$script_dir/check-no-private-repo-references.sh"

work_dir="$(mktemp -d)"
trap 'rm -rf "$work_dir"' EXIT

failures=0
total=0
cases=0

# forbidden <first word> <separator> <second word>: prints a spelling the check must refuse.
forbidden() {
  printf '%s%s%s' "$1" "$2" "$3"
}

# new_repo: creates an empty Git repository for the next case and sets repo to its path.
new_repo() {
  cases=$((cases + 1))
  repo="$work_dir/repo-$cases"
  mkdir -p "$repo"
  git -C "$repo" init -q
}

# track <repo> <path> <contents>: writes the file and adds it to the index, so the check sees it as tracked.
track() {
  mkdir -p "$(dirname "$1/$2")"
  printf '%s\n' "$3" > "$1/$2"
  git -C "$1" add -- "$2"
}

# run_check <directory>: runs the check from the directory, setting output and status.
run_check() {
  status=0
  output="$(cd "$1" && LC_ALL=C GIT_CEILING_DIRECTORIES="$work_dir" bash "$CHECK" 2>&1)" || status=$?
}

indent() {
  local line
  while IFS= read -r line; do
    echo "    $line"
  done <<< "$1"
}

# check_result <pass|fail> <name> [fragment the output must contain]
check_result() {
  local expected="$1" name="$2" fragment="${3:-}"
  local actual=pass
  total=$((total + 1))
  [[ $status -eq 0 ]] || actual=fail
  if [[ $actual != "$expected" ]]; then
    echo "FAIL: $name (expected $expected, got $actual, exit $status)"
    indent "$output"
    failures=$((failures + 1))
  elif [[ -n $fragment && $output != *"$fragment"* ]]; then
    echo "FAIL: $name (output does not contain: $fragment)"
    indent "$output"
    failures=$((failures + 1))
  else
    echo "ok:   $name"
  fi
}

# A clean tree passes.
new_repo
track "$repo" README.md "A public project, deployed with its own private configuration."
track "$repo" docs/ops/runbook.md "Take a database backup with your deployment's backup tooling."
run_check "$repo"
check_result pass "a clean tree passes" "No references to the private deployment repository."

# Every spelling in a file's contents fails, and the output names the file and the boundary rule.
for spelling in "$(forbidden conluz - infra)" "$(forbidden conluz _ infra)" "$(forbidden conluz ' ' infra)" \
  "$(forbidden conluz '' infra)" "$(forbidden Conluz - Infra)"; do
  new_repo
  track "$repo" README.md "A public project."
  track "$repo" docs/notes.md "The upgrade action is registered in $spelling."
  run_check "$repo"
  check_result fail "'$spelling' in a file's contents fails and names the file" "docs/notes.md:1:"
  check_result fail "'$spelling' in a file's contents states the boundary rule" \
    "AGENTS.md#deployment--infrastructure-boundary"
done

# The check scans the whole tree when run from a subdirectory.
new_repo
track "$repo" docs/clean.md "Nothing to see."
track "$repo" deploy/compose.yml "# See $(forbidden conluz - infra)."
run_check "$repo/docs"
check_result fail "run from a subdirectory, a hit elsewhere in the tree fails" "deploy/compose.yml:1:"

# A tracked path fails even when the file's contents are clean.
new_repo
track "$repo" "deploy/$(forbidden conluz - infra)/notes.md" "Nothing to see."
run_check "$repo"
check_result fail "a tracked path fails and is named" "deploy/$(forbidden conluz - infra)/notes.md"
check_result fail "a tracked path is listed under the file paths" "File paths:"

# An untracked file is not part of the tree.
new_repo
track "$repo" README.md "A public project."
printf 'See %s.\n' "$(forbidden conluz - infra)" > "$repo/untracked.md"
run_check "$repo"
check_result pass "an untracked file is ignored"

# The check itself, tracked in the tree, does not trigger it.
new_repo
mkdir -p "$repo/.github/scripts"
cp "$CHECK" "$repo/.github/scripts/check-no-private-repo-references.sh"
git -C "$repo" add -- .github/scripts/check-no-private-repo-references.sh
run_check "$repo"
check_result pass "the check script copied into the tree passes"

# Outside a Git repository, the check fails rather than pass.
mkdir -p "$work_dir/not-a-repo"
run_check "$work_dir/not-a-repo"
check_result fail "outside a Git repository it fails" "not a git repository"

echo
echo "$((total - failures))/$total passed"
[[ $failures -eq 0 ]]
