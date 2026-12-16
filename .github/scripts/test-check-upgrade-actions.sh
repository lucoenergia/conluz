#!/usr/bin/env bash
# Tests for check-upgrade-actions.sh (#503, #689). Run with: bash .github/scripts/test-check-upgrade-actions.sh
#
# The check runs from a temporary working tree holding the registry entries the cases add, and the validator reads
# the other component's tags from the fixtures, so the tests never use the network.

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
readonly CHECK="$script_dir/check-upgrade-actions.sh"
readonly TEMPLATE="$script_dir/../pull_request_template.md"
readonly WORKFLOW="$script_dir/../workflows/pr-upgrade-actions.yml"
readonly REPOSITORY_ROOT="$script_dir/../.."
readonly FIXTURES="$script_dir/upgrade-actions/fixtures"
readonly NO_HEADING="has no '## Upgrade actions' section"
readonly EMPTY="section of the pull request description is empty"
readonly NO_ENTRY="is not None, but the pull request adds no entry under docs/upgrade-actions/"

work_dir="$(mktemp -d)"
trap 'rm -rf "$work_dir"' EXIT

# The check reads the pull request's file list and its component from the environment. Unless a test says
# otherwise, the pull request changes no file.
: > "$work_dir/no-files.tsv"
export PR_FILES="$work_dir/no-files.tsv" COMPONENT=conluz
export UPGRADE_ACTIONS_OTHER_TAGS_FILE="$FIXTURES/conluz-web-tags.txt"

# The working tree the check runs in, with the entries the cases add or modify.
readonly TREE="$work_dir/tree"
mkdir -p "$TREE/docs/upgrade-actions"
cp "$FIXTURES/valid/conluz-699-mail-reply-to.md" "$FIXTURES/valid/conluz-701-needs-web.md" \
  "$FIXTURES/valid/conluz-702-renamed-field.md" "$FIXTURES/invalid/bad-phase/conluz-1-example.md" \
  "$TREE/docs/upgrade-actions/"
sed 's/conluz#1$/conluz#8/' "$FIXTURES/invalid/requires-unknown-tag/conluz-1-example.md" \
  > "$TREE/docs/upgrade-actions/conluz-8-unknown-tag.md"

failures=0
total=0

# run_check <body> [file list, TSV]: runs the check in the working tree, setting output and status.
run_check() {
  local body="$1" files="${2-}" list="$PR_FILES"
  if [[ $# -ge 2 ]]; then
    list="$work_dir/files.tsv"
    printf '%s' "$files" > "$list"
  fi
  status=0
  output="$(cd "$TREE" && PR_BODY="$body" PR_FILES="$list" bash "$CHECK" 2>&1)" || status=$?
}

# expect <pass|fail> <name> <body> [fragment the output must contain] [file list, TSV]
expect() {
  local expected="$1" name="$2" body="$3" fragment="${4:-}"
  if [[ $# -ge 5 ]]; then
    run_check "$body" "$5"
  else
    run_check "$body"
  fi
  check_result "$expected" "$name" "$status" "$output" "$fragment"
}

# expect_absent <name> <fragment>: the output of the last run does not contain the fragment.
expect_absent() {
  total=$((total + 1))
  if [[ $output == *"$2"* ]]; then
    echo "FAIL: $1 (output contains: $2)"
    indent "$output"
    failures=$((failures + 1))
  else
    echo "ok:   $1"
  fi
}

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

template_comment='<!-- Upgrade actions: mandatory, checked by CI. Write "None", or describe each manual step. -->'
template_multiline_comment='<!-- Upgrade actions: mandatory, checked by CI. Write "None", or describe
     each manual step an operator must take when upgrading.
     ## Not a heading: this line is inside the comment. -->'

expect fail "no heading" $'## Summary\n\nSomething changed.' "$NO_HEADING"
expect fail "heading with nothing under it" '## Upgrade actions' "$EMPTY"
expect fail "heading with only whitespace" $'## Upgrade actions\n\n   \n\t\n' "$EMPTY"
expect fail "heading with only the single-line template comment" \
  $'## Upgrade actions\n\n'"$template_comment"$'\n' "$EMPTY"
expect fail "heading with only the multi-line template comment" \
  $'## Upgrade actions\n\n'"$template_multiline_comment"$'\n\n## Frontend impact\n\nNone' "$EMPTY"
expect fail "heading only inside an HTML comment" \
  $'## Summary\n\n<!--\n## Upgrade actions\nNone\n-->\n' "$NO_HEADING"
expect fail "unclosed comment hides the rest of the section" \
  $'## Upgrade actions\n\n<!-- unclosed\nNone' "$EMPTY"
expect fail "several comments on one line" $'## Upgrade actions\n\n<!-- one --> <!-- two -->\n' "$EMPTY"
expect pass "text after a comment on the same line" $'## Upgrade actions\n\n<!-- instructions --> None'
expect pass "a comment marker in inline code before the section is text (#511)" \
  $'## Decisions\n\nAn unclosed `<!--` drops everything after it.\n\n## Upgrade actions\n\nNone\n\n## How to verify\n'
expect fail "a comment marker in the middle of a line inside the section is text" \
  $'## Upgrade actions\n\nSee the `<!--` marker.' "$NO_ENTRY"
expect fail "a heading inside a backtick fence does not count" \
  $'## Summary\n\n```markdown\n## Upgrade actions\nNone\n```\n' "$NO_HEADING"
expect fail "a heading inside a tilde fence does not count" \
  $'## Summary\n\n~~~\n## Upgrade actions\nNone\n~~~\n' "$NO_HEADING"
expect pass "a heading after a closed fence counts" \
  $'## Summary\n\n```\n<!-- not a comment\n```\n\n## Upgrade actions\n\nNone'
expect pass "None" $'## Upgrade actions\n\nNone'
expect pass "none" $'## Upgrade actions\n\nnone'
expect pass "None after the template comment" \
  $'## Upgrade actions\n\n'"$template_multiline_comment"$'\n\nNone\n\n## Frontend impact\n'
expect fail "a real action description" \
  $'## Upgrade actions\n\nBefore starting the new version, set the new mandatory variable CONLUZ_EXAMPLE. Required. Check that the backend starts.' \
  "$NO_ENTRY"
expect fail "a ### subheading inside the section" $'## Upgrade actions\n\n### Before the upgrade\nSet CONLUZ_EXAMPLE.' \
  "$NO_ENTRY"
expect fail "a ### subheading alone inside the section" $'## Upgrade actions\n### Before the upgrade\n' "$NO_ENTRY"
expect fail "content under the next ## heading does not count" \
  $'## Upgrade actions\n\n## Frontend impact\n\nRegenerate the client.' "$EMPTY"
expect fail "content under the next # heading does not count" \
  $'## Upgrade actions\n\n# Appendix\n\nNotes.' "$EMPTY"
expect pass "heading in upper case" $'## UPGRADE ACTIONS\n\nNone'
expect pass "heading in mixed case with surrounding whitespace" $'  ## Upgrade Actions  \n\nNone'
expect fail "a different heading that starts the same" $'## Upgrade actions taken\n\nNone' "$NO_HEADING"
expect pass "CRLF line endings" $'## Summary\r\n\r\nText.\r\n\r\n## Upgrade actions\r\n\r\nNone\r\n\r\n## Frontend impact\r\n'
expect fail "CRLF line endings with an empty section" $'## Upgrade actions\r\n\r\n## Frontend impact\r\nNone\r\n' "$EMPTY"
expect fail "empty PR_BODY" '' "$NO_HEADING"

status=0
output="$(env -u PR_BODY bash "$CHECK" 2>&1)" || status=$?
check_result fail "unset PR_BODY" "$status" "$output" "$NO_HEADING"

marker="$work_dir/executed"
# shellcheck disable=SC2016 # the expansions must reach the check unexpanded
metacharacters='$(touch '"$marker"') `touch '"$marker"'` ; touch '"$marker"' && touch '"$marker"' | touch '"$marker"
expect fail "shell metacharacters are text" $'## Upgrade actions\n\n'"$metacharacters" "$NO_ENTRY"
expect fail "shell metacharacters outside the section are text" $'## Summary\n\n'"$metacharacters" "$NO_HEADING"
total=$((total + 1))
if [[ -e $marker ]]; then
  echo "FAIL: shell metacharacters were executed"
  failures=$((failures + 1))
else
  echo "ok:   shell metacharacters were not executed"
fi

template="$(cat "$TEMPLATE")"
expect fail "the untouched pull request template" "$template" "$EMPTY"
filled="$(sed 's/^## Upgrade actions$/## Upgrade actions\n\nNone/' "$TEMPLATE")"
expect pass "the pull request template with None filled in" "$filled"

# The coherence between the section and the registry entries (#689).
readonly ENTRY=docs/upgrade-actions/conluz-699-mail-reply-to.md
readonly CONSTRAINT=docs/upgrade-actions/conluz-701-needs-web.md
readonly INVALID=docs/upgrade-actions/conluz-1-example.md
readonly OLD=docs/upgrade-actions/conluz-5-old.md
readonly CODE_ONLY=$'modified\tsrc/main/java/Example.java\t\n'
readonly NAMES_ENTRY=$'## Upgrade actions\n\nAdds `'"$ENTRY"'`.'

expect pass "AC1: None, and the pull request adds no entry" $'## Upgrade actions\n\nNone' '' "$CODE_ONLY"
expect pass "AC1: None with a period" $'## Upgrade actions\n\nNone.' '' "$CODE_ONLY"
expect pass "AC1: None with a short reason" $'## Upgrade actions\n\nNone — this only changes the docs.' '' "$CODE_ONLY"
expect pass "AC1: none with a reason after a colon" $'## Upgrade actions\n\nnone: tests only' '' "$CODE_ONLY"
expect fail "a word that starts with None is not None" $'## Upgrade actions\n\nNonetheless, nothing to do.' \
  "$NO_ENTRY" "$CODE_ONLY"
expect fail "None followed by another line is not None" $'## Upgrade actions\n\nNone\n\nBut restart the backend.' \
  "$NO_ENTRY" "$CODE_ONLY"

expect fail "AC2: None, but the pull request adds an entry" $'## Upgrade actions\n\nNone' \
  "says None, but the pull request adds $ENTRY." $'added\t'"$ENTRY"$'\t\n'
expect fail "None, but the pull request copies an entry" $'## Upgrade actions\n\nNone' \
  "says None, but the pull request adds $ENTRY." $'copied\t'"$ENTRY"$'\t\n'
expect pass "None, and the pull request only changes the README and a template" $'## Upgrade actions\n\nNone' '' \
  $'modified\tdocs/upgrade-actions/README.md\t\nadded\tdocs/upgrade-actions/_template-other.md\t\nremoved\tdocs/upgrade-actions/_template-action.md\t\n'

expect fail "AC3: an action described in the section, but no entry" \
  $'## Upgrade actions\n\nBefore starting the new version, set CONLUZ_EXAMPLE.' "$NO_ENTRY" "$CODE_ONLY"

expect pass "AC4: a valid action entry, named in the section" "$NAMES_ENTRY" '' \
  $'added\t'"$ENTRY"$'\t\n'"$CODE_ONLY"
expect pass "a valid constraint without mode, named at the end of a sentence" \
  $'## Upgrade actions\n\nThis needs conluz-701-needs-web.md.' '' $'added\t'"$CONSTRAINT"$'\t\n'
expect pass "a file renamed into the registry is an added entry" "$NAMES_ENTRY" '' \
  $'renamed\t'"$ENTRY"$'\tdocs/drafts/conluz-699-mail-reply-to.md\n'
expect pass "two entries, both named" \
  $'## Upgrade actions\n\n- conluz-699-mail-reply-to.md\n- conluz-702-renamed-field.md' '' \
  $'added\t'"$ENTRY"$'\t\nadded\tdocs/upgrade-actions/conluz-702-renamed-field.md\t\n'
expect fail "an added entry that the section does not name" $'## Upgrade actions\n\nSee conluz-702-renamed-field.md.' \
  "does not name conluz-699-mail-reply-to.md, which the pull request adds." $'added\t'"$ENTRY"$'\t\n'
expect fail "a longer name does not name the entry" $'## Upgrade actions\n\nSee conluz-699-mail-reply-to.md.bak.' \
  "does not name conluz-699-mail-reply-to.md" $'added\t'"$ENTRY"$'\t\n'
expect fail "two entries, one named" $'## Upgrade actions\n\nconluz-699-mail-reply-to.md' \
  "does not name conluz-702-renamed-field.md" \
  $'added\t'"$ENTRY"$'\t\nadded\tdocs/upgrade-actions/conluz-702-renamed-field.md\t\n'

expect fail "AC5: the pull request removes an entry" $'## Upgrade actions\n\nNone' \
  "removes or renames $OLD; registry entries are never removed or renamed." $'removed\t'"$OLD"$'\t\n'
expect fail "AC5: the pull request renames an entry out of the registry" $'## Upgrade actions\n\nNone' \
  "removes or renames $OLD" $'renamed\tdocs/archive/conluz-5-old.md\t'"$OLD"$'\n'
expect fail "AC5: the pull request renames an entry within the registry" "$NAMES_ENTRY" \
  "removes or renames $OLD" $'renamed\t'"$ENTRY"$'\t'"$OLD"$'\n'
expect fail "a file in a subdirectory of the registry" $'## Upgrade actions\n\nNone' \
  "adds or changes docs/upgrade-actions/drafts/conluz-6-x.md; the registry has no subdirectories." \
  $'added\tdocs/upgrade-actions/drafts/conluz-6-x.md\t\n'

expect fail "AC6: an invalid added entry fails with the validator's problem" \
  $'## Upgrade actions\n\nconluz-1-example.md' "$INVALID: phase must be 'pre' or 'post', not 'during'" \
  $'added\t'"$INVALID"$'\t\n'
expect fail "an invalid modified entry fails, even when the section is None" $'## Upgrade actions\n\nNone' \
  "$INVALID: phase must be 'pre' or 'post'" $'modified\t'"$INVALID"$'\t\n'
expect fail "AC7: a constraint on a conluz-web version with no tag" \
  $'## Upgrade actions\n\nconluz-8-unknown-tag.md' \
  "docs/upgrade-actions/conluz-8-unknown-tag.md: requires conluz-web 9.9.9, which is not a tag of lucoenergia/conluz-web" \
  $'added\tdocs/upgrade-actions/conluz-8-unknown-tag.md\t\n'
expect fail "a removed entry is not validated" $'## Upgrade actions\n\nNone' "removes or renames $INVALID" \
  $'removed\t'"$INVALID"$'\t\n'
expect_absent "a removed entry is not validated: no validator problem" "phase must be"
expect fail "a status the check does not know" $'## Upgrade actions\n\nNone' \
  "has a status this check does not know: moved $ENTRY" $'moved\t'"$ENTRY"$'\t\n'

# Every problem is reported in one run.
run_check $'## Upgrade actions\n\nNone' $'added\t'"$ENTRY"$'\t\nremoved\t'"$OLD"$'\t\nmodified\t'"$INVALID"$'\t\n'
check_result fail "all problems at once: the added entry" "$status" "$output" "says None, but the pull request adds $ENTRY."
check_result fail "all problems at once: the removed entry" "$status" "$output" "removes or renames $OLD"
check_result fail "all problems at once: the invalid entry" "$status" "$output" "$INVALID: phase must be"

# A missing input fails, never passes.
status=0
output="$(cd "$TREE" && PR_BODY=$'## Upgrade actions\n\nNone' env -u PR_FILES bash "$CHECK" 2>&1)" || status=$?
check_result fail "unset PR_FILES" "$status" "$output" "PR_FILES must name a readable file"
status=0
output="$(cd "$TREE" && PR_BODY=$'## Upgrade actions\n\nNone' PR_FILES="$work_dir/no-such-file" bash "$CHECK" 2>&1)" \
  || status=$?
check_result fail "PR_FILES names no file" "$status" "$output" "PR_FILES must name a readable file"
status=0
output="$(cd "$TREE" && PR_BODY=$'## Upgrade actions\n\nNone' env -u COMPONENT bash "$CHECK" 2>&1)" || status=$?
check_result fail "unset COMPONENT" "$status" "$output" "COMPONENT must be conluz or conluz-web."
status=0
output="$(cd "$TREE" && PR_BODY=$'## Upgrade actions\n\nNone' COMPONENT=conluzweb bash "$CHECK" 2>&1)" || status=$?
check_result fail "an unknown COMPONENT" "$status" "$output" "COMPONENT must be conluz or conluz-web."
mkdir "$work_dir/lonely-validator"
cp "$script_dir/upgrade-actions/validate.sh" "$work_dir/lonely-validator/"
status=0
output="$(cd "$TREE" && PR_BODY=$'## Upgrade actions\n\nNone' VALIDATOR="$work_dir/lonely-validator/validate.sh" \
  bash "$CHECK" 2>&1)" || status=$?
check_result fail "a VALIDATOR without entries.sh next to it" "$status" "$output" "must both exist"

# AC8: Dependabot pull requests are skipped by the workflow, which still runs on pull_request.
total=$((total + 1))
if grep -qxF "    if: github.event.pull_request.user.login != 'dependabot[bot]'" "$WORKFLOW" \
  && grep -qxF '  pull_request:' "$WORKFLOW" && ! grep -qE '^[[:space:]]+pull_request_target:' "$WORKFLOW"; then
  echo "ok:   AC8: the workflow skips dependabot[bot] and runs on pull_request"
else
  echo "FAIL: AC8: the workflow skips dependabot[bot] and runs on pull_request"
  failures=$((failures + 1))
fi

# AC9: the failure message points to the registry README of this repository, which exists, and nothing names
# another repository's documentation.
run_check $'## Upgrade actions\n\nNone' $'added\t'"$ENTRY"$'\t\n'
check_result fail "AC9: the failure message points to the registry README" "$status" "$output" \
  "Follow docs/upgrade-actions/README.md."
total=$((total + 1))
if [[ -f $REPOSITORY_ROOT/docs/upgrade-actions/README.md ]]; then
  echo "ok:   AC9: docs/upgrade-actions/README.md exists"
else
  echo "FAIL: AC9: docs/upgrade-actions/README.md exists"
  failures=$((failures + 1))
fi
total=$((total + 1))
if grep -qiE 'conluz[-_ ]?infra|https?://' <<< "$output" \
  || grep -qiE 'conluz[-_ ]?infra' "$CHECK" "$script_dir"/upgrade-actions/*.sh "$WORKFLOW"; then
  echo "FAIL: AC9: no other repository is named in the message or the scripts"
  failures=$((failures + 1))
else
  echo "ok:   AC9: no other repository is named in the message or the scripts"
fi

# entries.sh, run as the labelling workflow runs it, prints the entries a pull request adds.
readonly ENTRIES="$script_dir/upgrade-actions/entries.sh"
printf 'added\t%s\t\nmodified\t%s\t\nadded\tdocs/upgrade-actions/_template-x.md\t\nrenamed\t%s\tdocs/drafts/x.md\nremoved\t%s\t\nadded\tsrc/A.java\t\n' \
  "$ENTRY" "$INVALID" "$CONSTRAINT" "$OLD" > "$work_dir/label.tsv"
status=0
output="$(bash "$ENTRIES" added "$work_dir/label.tsv" 2>&1)" || status=$?
check_result pass "entries.sh lists the added entries" "$status" "$output" "$ENTRY"$'\n'"$CONSTRAINT"
total=$((total + 1))
if [[ $output == "$ENTRY"$'\n'"$CONSTRAINT" ]]; then
  echo "ok:   entries.sh lists only the added entries"
else
  echo "FAIL: entries.sh lists only the added entries"
  indent "$output"
  failures=$((failures + 1))
fi
status=0
output="$(bash "$ENTRIES" added "$work_dir/no-files.tsv" 2>&1)" || status=$?
[[ -z $output ]] || status=1
check_result pass "entries.sh lists nothing when no entry is added" "$status" "$output" ''
printf 'moved\t%s\t\n' "$ENTRY" > "$work_dir/unknown.tsv"
status=0
output="$(bash "$ENTRIES" added "$work_dir/unknown.tsv" 2>&1)" || status=$?
check_result fail "entries.sh fails on a status it does not know" "$status" "$output" "unknown file status: moved"
status=0
output="$(bash "$ENTRIES" 2>&1)" || status=$?
check_result fail "entries.sh needs its arguments" "$status" "$output" "usage: entries.sh added <file list>"

# The labelling workflow: pull_request, fork pull requests skipped, a token that can read contents and write only
# to pull requests, never the pull request's code, and labels only ever added.
readonly LABEL_WORKFLOW="$script_dir/../workflows/pr-upgrade-actions-label.yml"
lacks() {
  ! grep -qiE "$1" "$2"
}
label_check() {
  total=$((total + 1))
  if "${@:2}"; then
    echo "ok:   label workflow: $1"
  else
    echo "FAIL: label workflow: $1"
    failures=$((failures + 1))
  fi
}
label_check "runs on pull_request" grep -qxF '  pull_request:' "$LABEL_WORKFLOW"
label_check "never runs on pull_request_target" lacks '^[[:space:]]+pull_request_target:' "$LABEL_WORKFLOW"
label_check "skips fork pull requests" \
  grep -qxF '    if: github.event.pull_request.head.repo.full_name == github.repository' "$LABEL_WORKFLOW"
label_check "runs when a pull request is opened, edited, reopened or synchronized" \
  grep -qxF '    types: [opened, edited, reopened, synchronize]' "$LABEL_WORKFLOW"
label_check "has exactly contents: read and pull-requests: write" \
  test "$(sed -n '/^permissions:/,/^[^[:space:]]/p' "$LABEL_WORKFLOW" | grep -E '^[[:space:]]+[a-z-]+:' | sort)" \
  = $'  contents: read\n  pull-requests: write'
# shellcheck disable=SC2016 # the workflow expression is matched as text
label_check "checks out the base commit" \
  grep -qF 'ref: ${{ github.event.pull_request.base.sha }}' "$LABEL_WORKFLOW"
label_check "never refers to the pull request's head" \
  lacks 'head\.(sha|ref)|head_ref|merge_commit_sha|refs/pull' "$LABEL_WORKFLOW"
label_check "does not persist the token in the checkout" grep -qF 'persist-credentials: false' "$LABEL_WORKFLOW"
label_check "fails on any error" grep -qF 'set -euo pipefail' "$LABEL_WORKFLOW"
label_check "never swallows an error" lacks '\|\| *(true|:)|continue-on-error' "$LABEL_WORKFLOW"
label_check "adds the breaking label" grep -qF "labels[]=breaking" "$LABEL_WORKFLOW"
label_check "never removes a label" lacks 'DELETE|remove-label|--remove' "$LABEL_WORKFLOW"
label_check "uses entries.sh to find the entries" grep -qF 'upgrade-actions/entries.sh added' "$LABEL_WORKFLOW"

# conluz-web runs the three scripts at a pinned commit, from a directory outside this repository.
readonly CONSUMER="$work_dir/consumer"
mkdir -p "$CONSUMER/scripts/upgrade-actions" "$CONSUMER/web/docs/upgrade-actions"
cp "$CHECK" "$CONSUMER/scripts/"
cp "$script_dir/upgrade-actions/validate.sh" "$script_dir/upgrade-actions/entries.sh" \
  "$CONSUMER/scripts/upgrade-actions/"
cp "$FIXTURES/valid-for-web/conluzweb-413-needs-backend.md" "$CONSUMER/web/docs/upgrade-actions/"
cp "$FIXTURES/valid/conluz-701-needs-web.md" "$CONSUMER/web/docs/upgrade-actions/"
printf 'added\tdocs/upgrade-actions/conluzweb-413-needs-backend.md\t\n' > "$CONSUMER/web-entry.tsv"
printf 'added\tdocs/upgrade-actions/conluz-701-needs-web.md\t\n' > "$CONSUMER/backend-entry.tsv"
status=0
output="$(cd "$CONSUMER/web" && PR_BODY=$'## Upgrade actions\n\nconluzweb-413-needs-backend.md' \
  PR_FILES="$CONSUMER/web-entry.tsv" COMPONENT=conluz-web VALIDATOR="$CONSUMER/scripts/upgrade-actions/validate.sh" \
  UPGRADE_ACTIONS_OTHER_TAGS_FILE="$FIXTURES/conluz-tags.txt" bash "$CONSUMER/scripts/check-upgrade-actions.sh" 2>&1)" \
  || status=$?
check_result pass "conluz-web: a copy outside the repository passes a valid entry" "$status" "$output" ''
status=0
output="$(cd "$CONSUMER/web" && PR_BODY=$'## Upgrade actions\n\nconluz-701-needs-web.md' \
  PR_FILES="$CONSUMER/backend-entry.tsv" COMPONENT=conluz-web \
  UPGRADE_ACTIONS_OTHER_TAGS_FILE="$FIXTURES/conluz-tags.txt" bash "$CONSUMER/scripts/check-upgrade-actions.sh" 2>&1)" \
  || status=$?
check_result fail "conluz-web: the copy, with its default VALIDATOR, refuses a constraint on itself" "$status" \
  "$output" "requires must reference the other component, conluz, not 'conluz-web>=1.0.5'"

echo
echo "$((total - failures))/$total passed"
[[ $failures -eq 0 ]]
