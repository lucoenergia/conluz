#!/usr/bin/env bash
# Tests for validate.sh (#689). Run with: bash .github/scripts/upgrade-actions/test-validate.sh
#
# The tags are always read from the fixtures' tag files through UPGRADE_ACTIONS_OTHER_TAGS_FILE, so the tests never
# use the network.

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
readonly VALIDATE="$script_dir/validate.sh"
readonly FIXTURES="$script_dir/fixtures"
readonly TEMPLATES="$script_dir/../../../docs/upgrade-actions"

work_dir="$(mktemp -d)"
trap 'rm -rf "$work_dir"' EXIT

failures=0
total=0

indent() {
  local line
  while IFS= read -r line; do
    echo "    $line"
  done <<< "$1"
}

check_result() {
  local expected="$1" name="$2" status="$3" output="$4" fragment="$5"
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

tags_of_other() {
  if [[ $1 == conluz ]]; then
    echo "$FIXTURES/conluz-web-tags.txt"
  else
    echo "$FIXTURES/conluz-tags.txt"
  fi
}

# expect <pass|fail> <name> <component> <fragment> <validate.sh arguments after --component>...
expect() {
  local expected="$1" name="$2" component="$3" fragment="$4"
  shift 4
  local output status=0
  output="$(UPGRADE_ACTIONS_OTHER_TAGS_FILE="$(tags_of_other "$component")" \
    bash "$VALIDATE" --component "$component" "$@" 2>&1)" || status=$?
  check_result "$expected" "$name" "$status" "$output" "$fragment"
}

# expect_invalid <fixture directory under invalid/> <problem>: the fixture's only file fails with exactly that one
# problem, so each fixture breaks exactly one rule.
expect_invalid() {
  local rule="$1" problem="$2" file output status=0
  file="$(echo "$FIXTURES/invalid/$rule"/*)"
  output="$(UPGRADE_ACTIONS_OTHER_TAGS_FILE="$FIXTURES/conluz-web-tags.txt" \
    bash "$VALIDATE" --component conluz "$file" 2>&1)" || status=$?
  check_result fail "invalid: $rule" "$status" "$output" "$file: $problem"
  total=$((total + 1))
  if [[ $(wc -l <<< "$output") -ne 1 ]]; then
    echo "FAIL: invalid: $rule reports more than one problem"
    indent "$output"
    failures=$((failures + 1))
  else
    echo "ok:   invalid: $rule reports one problem"
  fi
}

# Valid entries of each kind.
for file in "$FIXTURES"/valid/*.md; do
  expect pass "valid: ${file##*/}" conluz '' "$file"
done
expect pass "valid: several files at once" conluz '' "$FIXTURES"/valid/*.md
expect pass "AC6b: conluz-699-mail-reply-to.md with issue lucoenergia/conluz#699" conluz '' \
  "$FIXTURES/valid/conluz-699-mail-reply-to.md"
expect pass "AC7: a constraint without mode is valid" conluz '' "$FIXTURES/valid/conluz-701-needs-web.md"

# One rule per invalid fixture.
expect_invalid name-pattern "the file name does not match ^(conluz|conluzweb)-[0-9]+-[a-z0-9-]+\.md$"
expect_invalid no-front-matter "line 1 must be '---', the start of the front matter"
expect_invalid unclosed-front-matter "the front matter is not closed by a '---' line"
expect_invalid malformed-line "line 7 of the front matter is not 'key: value'"
expect_invalid missing-kind "key 'kind' is missing"
expect_invalid invalid-kind "kind must be 'action' or 'constraint', not 'step'"
expect_invalid unknown-key "key 'owner' is not allowed in kind 'action'"
expect_invalid action-with-requires "key 'requires' is not allowed in kind 'action'"
expect_invalid repeated-key "key 'phase' is repeated"
expect_invalid missing-key "key 'required' is missing"
expect_invalid bad-phase "phase must be 'pre' or 'post', not 'during'"
expect_invalid bad-required "required must be 'true' or 'false', not 'yes'"
expect_invalid empty-title "title is empty"
expect_invalid malformed-issue "issue must be 'owner/repo#N', not '#1'"
expect_invalid issue-mismatch "issue is 'lucoenergia/conluz#700', but the file name needs 'lucoenergia/conluz#699'"
expect_invalid issue-wrong-repository \
  "issue is 'lucoenergia/conluz#1', but the file name needs 'lucoenergia/conluz-web#1'"
expect_invalid missing-section "section '## How to check' is missing"
expect_invalid out-of-order-section "sections are out of order"
expect_invalid extra-section "section '## Notes' is not allowed in kind 'action'"
expect_invalid repeated-section "section '## Why' is repeated"
expect_invalid level-1-heading "line 9 is a level-1 heading"
expect_invalid constraint-with-action-section "section '## Steps' is not allowed in kind 'constraint'"
expect_invalid bad-mode "mode must be 'after' or 'together', not 'before'"
expect_invalid bad-requires-syntax "requires must be 'conluz-web>=X.Y.Z', not 'conluz-web 1.0.5'"
expect_invalid requires-operator "requires must be 'conluz-web>=X.Y.Z', not 'conluz-web<=1.0.5'"
expect_invalid requires-unknown-tag "requires conluz-web 9.9.9, which is not a tag of lucoenergia/conluz-web"

# Every problem of every file is reported in one run.
output="$(UPGRADE_ACTIONS_OTHER_TAGS_FILE="$FIXTURES/conluz-web-tags.txt" bash "$VALIDATE" --component conluz \
  "$FIXTURES/invalid/bad-phase/conluz-1-example.md" "$FIXTURES/valid/conluz-699-mail-reply-to.md" \
  "$FIXTURES/invalid/missing-key/conluz-1-example.md" 2>&1)" && status=0 || status=$?
check_result fail "every invalid file is reported" "$status" "$output" "missing-key/conluz-1-example.md: key 'required'"
check_result fail "the first invalid file is reported too" "$status" "$output" "bad-phase/conluz-1-example.md: phase"
expect fail "a file that does not exist" conluz "$work_dir/conluz-1-missing.md: not a readable file" \
  "$work_dir/conluz-1-missing.md"

# The constraint must reference the other component.
readonly WEB_CONSTRAINT="$FIXTURES/valid-for-web/conluzweb-413-needs-backend.md"
readonly BACKEND_CONSTRAINT="$FIXTURES/valid/conluz-701-needs-web.md"
expect pass "requires conluz>= passes under --component conluz-web" conluz-web '' "$WEB_CONSTRAINT"
expect fail "requires conluz>= fails under --component conluz" conluz \
  "requires must reference the other component, conluz-web, not 'conluz>=1.0.320'" "$WEB_CONSTRAINT"
expect pass "requires conluz-web>= passes under --component conluz" conluz '' "$BACKEND_CONSTRAINT"
expect fail "requires conluz-web>= fails under --component conluz-web" conluz-web \
  "requires must reference the other component, conluz, not 'conluz-web>=1.0.5'" "$BACKEND_CONSTRAINT"
sed 's/conluz>=1.0.320/conluz>=1.0.5/' "$WEB_CONSTRAINT" > "$work_dir/conluzweb-413-needs-backend.md"
expect fail "a version that is a tag of the wrong component" conluz-web \
  "requires conluz 1.0.5, which is not a tag of lucoenergia/conluz" "$work_dir/conluzweb-413-needs-backend.md"

# A failed tag lookup fails closed.
status=0
output="$(UPGRADE_ACTIONS_OTHER_TAGS_FILE="$work_dir/no-such-file" bash "$VALIDATE" --component conluz \
  "$BACKEND_CONSTRAINT" 2>&1)" || status=$?
check_result fail "a failed tag lookup fails" "$status" "$output" \
  "$BACKEND_CONSTRAINT: could not list the tags of lucoenergia/conluz-web"
status=0
output="$(UPGRADE_ACTIONS_OTHER_TAGS_FILE="$work_dir/no-such-file" bash "$VALIDATE" --component conluz \
  "$FIXTURES/valid/conluz-699-mail-reply-to.md" 2>&1)" || status=$?
check_result pass "an action needs no tag lookup" "$status" "$output" ''

# --all
mkdir "$work_dir/empty"
expect pass "--all on an empty registry" conluz '' --all "$work_dir/empty"
expect pass "--all on the registry of this repository" conluz '' --all "$TEMPLATES"
mkdir "$work_dir/mixed" "$work_dir/mixed/conluz-9-subdirectory"
cp "$FIXTURES/valid/conluz-699-mail-reply-to.md" "$FIXTURES/invalid/bad-phase/conluz-1-example.md" "$work_dir/mixed/"
cp "$FIXTURES/invalid/missing-key/conluz-1-example.md" "$work_dir/mixed/_draft.md"
cp "$FIXTURES/invalid/missing-key/conluz-1-example.md" "$work_dir/mixed/README.md"
cp "$FIXTURES/valid/conluz-699-mail-reply-to.md" "$work_dir/mixed/notes.txt"
status=0
output="$(bash "$VALIDATE" --component conluz --all "$work_dir/mixed" 2>&1)" || status=$?
check_result fail "--all reports a bad entry" "$status" "$output" "$work_dir/mixed/conluz-1-example.md: phase"
check_result fail "--all reports a file with another name" "$status" "$output" \
  "$work_dir/mixed/notes.txt: the file name does not match"
check_result fail "--all reports a subdirectory" "$status" "$output" \
  "$work_dir/mixed/conluz-9-subdirectory: not a readable file"
total=$((total + 1))
if [[ $output == *"_draft.md"* || $output == *"README.md"* || $output == *"conluz-699-mail-reply-to.md"* ]]; then
  echo "FAIL: --all skips README.md, the _ files and the valid entries"
  indent "$output"
  failures=$((failures + 1))
else
  echo "ok:   --all skips README.md, the _ files and the valid entries"
fi

# Usage errors.
status=0
output="$(bash "$VALIDATE" "$BACKEND_CONSTRAINT" 2>&1)" || status=$?
check_result fail "--component is required" "$status" "$output" "--component must be conluz or conluz-web"
status=0
output="$(bash "$VALIDATE" --component conluzweb "$BACKEND_CONSTRAINT" 2>&1)" || status=$?
check_result fail "--component must be a known component" "$status" "$output" "--component must be conluz or conluz-web"
expect fail "no file to validate" conluz "usage:"
expect fail "--all and files together" conluz "usage:" --all "$work_dir/empty" "$BACKEND_CONSTRAINT"
expect fail "--all on a missing directory" conluz "is not a directory" --all "$work_dir/no-such-directory"

# The templates are valid once their placeholders are filled, so they cannot drift from the rules.
sed 's/<N>/1/' "$TEMPLATES/_template-action.md" > "$work_dir/conluz-1-from-template.md"
expect pass "the action template, filled in" conluz '' "$work_dir/conluz-1-from-template.md"
sed 's/<N>/2/; s/<X\.Y\.Z>/1.0.5/' "$TEMPLATES/_template-constraint.md" > "$work_dir/conluz-2-from-template.md"
expect pass "the constraint template, filled in" conluz '' "$work_dir/conluz-2-from-template.md"

echo
echo "$((total - failures))/$total passed"
[[ $failures -eq 0 ]]
