#!/usr/bin/env bash
# Checks that a pull request description declares its upgrade actions, and that the declaration agrees with the
# upgrade-action registry entries the pull request adds (#503, #689). The rules are in docs/upgrade-actions/README.md.
#
# The check fails when:
# - the description has no "## Upgrade actions" section, or the section is empty;
# - the section is "None" and the pull request adds an entry;
# - the section is not "None" and the pull request adds no entry;
# - the section does not name the file name of an entry the pull request adds;
# - the pull request removes or renames an entry, or adds a file in a subdirectory of the registry;
# - an entry the pull request adds or modifies fails the validator.
# Every problem but the first two is reported in one run.
#
# The section counts as "None" when, without its comments, it holds a single line that is "None", optionally
# followed by a short reason ("None.", "None — docs only"), in any case.
#
# Consumers: conluz-web runs this check at a pinned commit of this repository. It fetches these three files and
# keeps their relative layout:
#   check-upgrade-actions.sh
#   upgrade-actions/validate.sh
#   upgrade-actions/entries.sh
# and runs it from the root of its own checkout, where its registry is docs/upgrade-actions/. Inputs, all through
# the environment:
#   PR_BODY        the pull request description.
#   PR_FILES       path of the pull request's file list, TSV: `status<TAB>filename<TAB>previous_filename`, from
#                  GitHub's "list pull request files" API (see upgrade-actions/entries.sh). Required.
#   COMPONENT      the component whose registry this is: conluz or conluz-web. Required.
#   VALIDATOR      path of validate.sh; entries.sh is read from the same directory. Defaults to
#                  upgrade-actions/validate.sh next to this script.
#   UPGRADE_ACTIONS_OTHER_TAGS_FILE
#                  optional, passed on to the validator: a file listing the other component's tags, for tests.
#
# The description is never read from arguments, and is only ever compared as text: it is written by whoever opens
# the pull request.
#
# The section starts at a "## Upgrade actions" line (any case, surrounding whitespace allowed) and ends at the next
# level-1 or level-2 heading, or at the end of the description; deeper headings belong to it.
#
# What GitHub does not render as markup is not read as markup, so the result matches what a reader
# sees:
# - An HTML comment is removed when its "<!--" starts a line (after optional whitespace), as GitHub
#   hides those, up to the first "-->" or, when unclosed, to the end of the description. So neither
#   the template's instructions nor a heading inside a comment count. A "<!--" in the middle of a
#   line, such as one quoted in inline code, is text (#511 was failed by one).
# - Inside a fenced code block (``` or ~~~), lines are text: they are neither headings nor comments.

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
readonly README='docs/upgrade-actions/README.md'
readonly NONE_PATTERN='^none([^[:alnum:]].*)?$'
readonly SECTION_START='^[[:space:]]*##[[:space:]]+upgrade actions[[:space:]]*$'
readonly SECTION_END='^[[:space:]]*#{1,2}([[:space:]]|$)'
readonly COMMENT_START='^[[:space:]]*<!--'
readonly BACKTICK_FENCE_START='^[[:space:]]*```'
readonly BACKTICK_FENCE_END='^[[:space:]]*```+[[:space:]]*$'
readonly TILDE_FENCE_START='^[[:space:]]*~~~'
readonly TILDE_FENCE_END='^[[:space:]]*~~~+[[:space:]]*$'

# fail <problem>...: reports every problem, with how to fix it, and fails.
fail() {
  local problem
  for problem in "$@"; do
    echo "::error title=Upgrade actions::$problem"
    echo "$problem" >&2
  done
  echo "Under a '## Upgrade actions' heading, write 'None' when the pull request needs no upgrade action." >&2
  echo "Otherwise add one entry per action under docs/upgrade-actions/ in the pull request, and name each" >&2
  echo "file in the section. Follow ${README}." >&2
  echo "Editing the description re-runs this check; no new commit is needed for it." >&2
  exit 1
}

# misconfigured <problem>: the workflow, not the pull request, is wrong.
misconfigured() {
  echo "::error title=Upgrade actions check misconfigured::$1"
  echo "$1" >&2
  exit 2
}

case ${COMPONENT:-} in
  conluz | conluz-web) ;;
  *) misconfigured "COMPONENT must be conluz or conluz-web." ;;
esac
if [[ -z ${PR_FILES:-} || ! -f $PR_FILES || ! -r $PR_FILES ]]; then
  misconfigured "PR_FILES must name a readable file with the pull request's file list."
fi
validator="${VALIDATOR:-$script_dir/upgrade-actions/validate.sh}"
entries_library="$(dirname "$validator")/entries.sh"
if [[ ! -f $validator || ! -f $entries_library ]]; then
  misconfigured "The validator and entries.sh must both exist, in the same directory: $validator"
fi
# shellcheck source-path=SCRIPTDIR source=upgrade-actions/entries.sh
source "$entries_library"

# Descriptions written on github.com end their lines with CRLF. Every pattern below treats the
# carriage return as [[:space:]], so it needs no separate handling.
body="${PR_BODY:-}"

shopt -s nocasematch
in_comment=false
fence_end=''
found=false
section=''
while IFS= read -r line || [[ -n $line ]]; do
  if [[ -n $fence_end ]]; then
    if [[ $line =~ $fence_end ]]; then
      fence_end=''
    fi
  else
    while true; do
      if [[ $in_comment == true ]]; then
        if [[ $line == *'-->'* ]]; then
          line="${line#*'-->'}"
          in_comment=false
        else
          line=''
          break
        fi
      elif [[ $line =~ $COMMENT_START ]]; then
        line="${line#*'<!--'}"
        in_comment=true
      else
        break
      fi
    done

    if [[ $line =~ $BACKTICK_FENCE_START ]]; then
      fence_end="$BACKTICK_FENCE_END"
    elif [[ $line =~ $TILDE_FENCE_START ]]; then
      fence_end="$TILDE_FENCE_END"
    elif [[ $found == false ]]; then
      if [[ $line =~ $SECTION_START ]]; then
        found=true
      fi
      continue
    elif [[ $line =~ $SECTION_END ]]; then
      break
    fi
  fi

  if [[ $found == true ]]; then
    section+="$line"$'\n'
  fi
done <<< "$body"

if [[ $found == false ]]; then
  fail "The pull request description has no '## Upgrade actions' section."
fi
if [[ -z ${section//[[:space:]]/} ]]; then
  fail "The '## Upgrade actions' section of the pull request description is empty."
fi

none=false
lines=()
while IFS= read -r line; do
  line="${line#"${line%%[![:space:]]*}"}"
  line="${line%"${line##*[![:space:]]}"}"
  [[ -z $line ]] || lines+=("$line")
done <<< "$section"
if ((${#lines[@]} == 1)) && [[ ${lines[0]} =~ $NONE_PATTERN ]]; then
  none=true
fi
shopt -u nocasematch

# The words of the section, so a file name counts only when it is named whole: "conluz-1-a.md" is not named by
# "conluz-1-a.md.bak", but is by "`docs/upgrade-actions/conluz-1-a.md`." at the end of a sentence.
read -r -a words <<< "${section//[^A-Za-z0-9._-]/ }"
names() {
  local name="$1" word
  for word in "${words[@]}"; do
    while [[ $word == *. ]]; do
      word="${word%.}"
    done
    [[ $word != "$name" ]] || return 0
  done
  return 1
}

upgrade_actions_classify "$PR_FILES"

problems=()
for line in "${unknown_lines[@]}"; do
  problems+=("The pull request's file list has a status this check does not know: $line")
done
if [[ $none == true ]]; then
  for entry in "${added_entries[@]}"; do
    problems+=("The '## Upgrade actions' section says None, but the pull request adds $entry.")
  done
else
  if ((${#added_entries[@]} == 0)); then
    problems+=("The '## Upgrade actions' section is not None, but the pull request adds no entry under docs/upgrade-actions/.")
  fi
  for entry in "${added_entries[@]}"; do
    names "${entry##*/}" \
      || problems+=("The '## Upgrade actions' section does not name ${entry##*/}, which the pull request adds.")
  done
fi
for entry in "${removed_entries[@]}"; do
  problems+=("The pull request removes or renames $entry; registry entries are never removed or renamed.")
done
for file in "${nested_files[@]}"; do
  problems+=("The pull request adds or changes $file; the registry has no subdirectories.")
done

to_validate=("${added_entries[@]}" "${modified_entries[@]}")
if ((${#to_validate[@]} > 0)); then
  status=0
  output="$(bash "$validator" --component "$COMPONENT" -- "${to_validate[@]}" 2>&1)" || status=$?
  if ((status == 2)); then
    misconfigured "The validator refused its arguments: $output"
  fi
  while IFS= read -r line; do
    [[ -z $line ]] || problems+=("$line")
  done <<< "$output"
  if ((status != 0 && ${#problems[@]} == 0)); then
    problems+=("The validator failed without saying why (exit $status).")
  fi
fi

if ((${#problems[@]} > 0)); then
  fail "${problems[@]}"
fi

echo "The pull request description declares its upgrade actions, and they agree with the registry."
