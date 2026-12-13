#!/usr/bin/env bash
# Finds the upgrade-action registry entries in a pull request's file list (#689). Shared by the PR coherence check
# (check-upgrade-actions.sh), which sources it, and by the labelling workflow, which runs it.
#
# The file list is TSV, one changed file per line: `status<TAB>filename<TAB>previous_filename`, with the statuses of
# GitHub's "list pull request files" API (added, removed, modified, renamed, copied, changed, unchanged) and
# previous_filename empty unless renamed. Filenames are only ever compared as text.
#
# An entry is a file directly in docs/upgrade-actions/, other than README.md and the files starting with "_" (the
# templates), as docs/upgrade-actions/README.md defines it.
#
# Sourced, it defines upgrade_actions_classify. Run, `entries.sh added <file list>` prints the entries the pull
# request adds, one per line.

readonly UPGRADE_ACTIONS_DIR='docs/upgrade-actions/'

# upgrade_actions_path_kind <path>: prints "entry", "nested" (a file in a subdirectory of the registry) or "other".
upgrade_actions_path_kind() {
  local path="$1" rest
  rest="${path#"$UPGRADE_ACTIONS_DIR"}"
  if [[ $rest == "$path" || -z $rest ]]; then
    echo other
  elif [[ $rest == */* ]]; then
    echo nested
  elif [[ $rest == README.md || $rest == _* ]]; then
    echo other
  else
    echo entry
  fi
}

# upgrade_actions_classify <file list>: fills these arrays with paths.
#   added_entries      entries the pull request adds (added, copied, or renamed into the registry)
#   modified_entries   entries the pull request changes
#   removed_entries    entries the pull request removes, or renames (at their previous path)
#   nested_files       files the pull request adds or changes in a subdirectory of the registry
#   unknown_lines      lines whose status is not one GitHub documents, which the caller must not ignore
upgrade_actions_classify() {
  local list="$1" status filename previous
  added_entries=()
  modified_entries=()
  removed_entries=()
  nested_files=()
  unknown_lines=()
  while IFS=$'\t' read -r status filename previous || [[ -n $status ]]; do
    filename="${filename%$'\r'}"
    previous="${previous%$'\r'}"
    case $status in
      added | copied | modified | changed)
        case "$(upgrade_actions_path_kind "$filename")" in
          entry)
            if [[ $status == added || $status == copied ]]; then
              added_entries+=("$filename")
            else
              modified_entries+=("$filename")
            fi
            ;;
          nested) nested_files+=("$filename") ;;
        esac
        ;;
      renamed)
        [[ $(upgrade_actions_path_kind "$previous") != entry ]] || removed_entries+=("$previous")
        case "$(upgrade_actions_path_kind "$filename")" in
          entry) added_entries+=("$filename") ;;
          nested) nested_files+=("$filename") ;;
        esac
        ;;
      removed)
        [[ $(upgrade_actions_path_kind "$filename") != entry ]] || removed_entries+=("$filename")
        ;;
      unchanged | '') ;;
      *) unknown_lines+=("$status $filename") ;;
    esac
  done < "$list"
}

if [[ ${BASH_SOURCE[0]} == "$0" ]]; then
  set -euo pipefail
  if [[ $# -ne 2 || $1 != added ]]; then
    echo "usage: entries.sh added <file list>" >&2
    exit 2
  fi
  upgrade_actions_classify "$2"
  if ((${#unknown_lines[@]} > 0)); then
    printf 'entries.sh: unknown file status: %s\n' "${unknown_lines[@]}" >&2
    exit 1
  fi
  ((${#added_entries[@]} == 0)) || printf '%s\n' "${added_entries[@]}"
fi
