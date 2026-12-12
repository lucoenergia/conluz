#!/usr/bin/env bash
# Validates upgrade-action registry entries (#689). The rules are those of docs/upgrade-actions/README.md, and this
# script is their single implementation: conluz-web CI and the deployment tooling run it at a pinned commit of
# this repository, so it depends on nothing else in it.
#
# Usage:
#   validate.sh --component <conluz|conluz-web> <file>...
#   validate.sh --component <conluz|conluz-web> --all <dir>
#
# --component names the component whose registry the files belong to. A constraint must reference the other one:
# `requires: conluz-web>=X.Y.Z` in conluz, `requires: conluz>=X.Y.Z` in conluz-web. --all validates every file of
# <dir> except README.md and the files starting with "_" (the templates); an empty registry is valid.
#
# Prints one "<file>: <problem>" line per problem found, in every file, and exits 1 if there is any; exits 0 when
# every file is valid, and 2 on a usage error.
#
# The version a constraint references must be a tag of the other component's repository, read with
# `git ls-remote`. When UPGRADE_ACTIONS_OTHER_TAGS_FILE is set, the tags are read from that file instead (one per
# line), so tests never use the network. A failed lookup is a problem, never a pass.

set -euo pipefail

readonly NAME_PATTERN='^(conluz|conluzweb)-([0-9]+)-[a-z0-9-]+\.md$'
readonly NAME_RULE='^(conluz|conluzweb)-[0-9]+-[a-z0-9-]+\.md$'
readonly LINE_PATTERN='^([a-z]+):( (.*))?$'
readonly ISSUE_PATTERN='^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+#[0-9]+$'
readonly VERSION_PATTERN='[0-9]+\.[0-9]+\.[0-9]+'
readonly ANY_REQUIRES_PATTERN='^(conluz|conluz-web)>=[0-9]+\.[0-9]+\.[0-9]+$'
readonly HEADING_2='^[[:space:]]{0,3}##[[:space:]]+(.*)$'
readonly HEADING_1='^[[:space:]]{0,3}#([[:space:]]|$)'
readonly BACKTICK_FENCE_START='^[[:space:]]*```'
readonly BACKTICK_FENCE_END='^[[:space:]]*```+[[:space:]]*$'
readonly TILDE_FENCE_START='^[[:space:]]*~~~'
readonly TILDE_FENCE_END='^[[:space:]]*~~~+[[:space:]]*$'

usage() {
  echo "usage: validate.sh --component <conluz|conluz-web> (<file>... | --all <dir>)" >&2
  exit 2
}

component=''
all_dir=''
files=()
while (($# > 0)); do
  case $1 in
    --component)
      (($# >= 2)) || usage
      component=$2
      shift 2
      ;;
    --all)
      (($# >= 2)) || usage
      all_dir=$2
      shift 2
      ;;
    --)
      shift
      files+=("$@")
      break
      ;;
    -*) usage ;;
    *)
      files+=("$1")
      shift
      ;;
  esac
done

case $component in
  conluz) other=conluz-web ;;
  conluz-web) other=conluz ;;
  *)
    echo "validate.sh: --component must be conluz or conluz-web" >&2
    usage
    ;;
esac
readonly other

if [[ -n $all_dir ]]; then
  ((${#files[@]} == 0)) || usage
  if [[ ! -d $all_dir ]]; then
    echo "validate.sh: $all_dir is not a directory" >&2
    exit 2
  fi
  shopt -s nullglob
  for path in "$all_dir"/*; do
    name="${path##*/}"
    if [[ $name != README.md && $name != _* ]]; then
      files+=("$path")
    fi
  done
  shopt -u nullglob
elif ((${#files[@]} == 0)); then
  usage
fi

problems=0
report() {
  echo "$1: $2"
  problems=$((problems + 1))
}

# The other component's tags, one per line between newlines, loaded on the first constraint that needs them.
tags_loaded=false
tags_found=false
known_tags=$'\n'
load_tags() {
  [[ $tags_loaded == false ]] || return 0
  tags_loaded=true
  local listing line
  if [[ -n ${UPGRADE_ACTIONS_OTHER_TAGS_FILE:-} ]]; then
    listing="$(cat -- "$UPGRADE_ACTIONS_OTHER_TAGS_FILE" 2>/dev/null)" || return 0
  else
    listing="$(GIT_TERMINAL_PROMPT=0 git ls-remote --tags --refs "https://github.com/lucoenergia/$other.git" 2>/dev/null)" \
      || return 0
  fi
  while IFS= read -r line; do
    line="${line%$'\r'}"
    line="${line##*refs/tags/}"
    [[ -z $line ]] || known_tags+="$line"$'\n'
  done <<< "$listing"
  tags_found=true
}

contains() {
  local needle="$1" item
  shift
  for item in "$@"; do
    [[ $item != "$needle" ]] || return 0
  done
  return 1
}

validate_file() {
  local file="$1" name="${1##*/}" expected_issue=''
  if [[ ! -f $file || ! -r $file ]]; then
    report "$file" "not a readable file"
    return 0
  fi

  if [[ $name =~ $NAME_PATTERN ]]; then
    if [[ ${BASH_REMATCH[1]} == conluz ]]; then
      expected_issue="lucoenergia/conluz#${BASH_REMATCH[2]}"
    else
      expected_issue="lucoenergia/conluz-web#${BASH_REMATCH[2]}"
    fi
  else
    report "$file" "the file name does not match $NAME_RULE"
  fi

  local -a lines
  mapfile -t lines < "$file"
  local count=${#lines[@]}
  if ((count == 0)) || [[ ${lines[0]%$'\r'} != '---' ]]; then
    report "$file" "line 1 must be '---', the start of the front matter"
    return 0
  fi

  # Front matter: one "key: value" per line, up to the closing "---".
  local index=1 end=0 line key
  while ((index < count)); do
    line="${lines[index]%$'\r'}"
    if [[ ${line%"${line##*[![:space:]]}"} == '---' ]]; then
      end=$index
      break
    fi
    index=$((index + 1))
  done
  if ((end == 0)); then
    report "$file" "the front matter is not closed by a '---' line"
    return 0
  fi

  local -A values=() counts=()
  local -a keys=()
  index=1
  while ((index < end)); do
    line="${lines[index]%$'\r'}"
    line="${line%"${line##*[![:space:]]}"}"
    index=$((index + 1))
    if [[ $line =~ $LINE_PATTERN ]]; then
      key="${BASH_REMATCH[1]}"
      if [[ -z ${counts[$key]+set} ]]; then
        counts[$key]=1
        values[$key]="${BASH_REMATCH[3]}"
        keys+=("$key")
      else
        counts[$key]=$((counts[$key] + 1))
      fi
    else
      report "$file" "line $index of the front matter is not 'key: value'"
    fi
  done
  index=$((end + 1))
  for key in "${keys[@]}"; do
    if ((counts[$key] > 1)); then
      report "$file" "key '$key' is repeated"
    fi
  done

  local kind="${values[kind]-}"
  local -a allowed=() required=() sections=()
  local optional_section=''
  case $kind in
    action)
      allowed=(kind phase required title issue)
      required=(kind phase required title issue)
      sections=('Why' 'Steps' 'How to check')
      optional_section='If it is already done'
      ;;
    constraint)
      allowed=(kind requires mode title issue)
      required=(kind requires title issue)
      sections=('Why')
      ;;
    *)
      if [[ -z ${counts[kind]+set} ]]; then
        report "$file" "key 'kind' is missing"
      else
        report "$file" "kind must be 'action' or 'constraint', not '$kind'"
      fi
      ;;
  esac

  if [[ -n $kind && ${#allowed[@]} -gt 0 ]]; then
    for key in "${keys[@]}"; do
      contains "$key" "${allowed[@]}" || report "$file" "key '$key' is not allowed in kind '$kind'"
    done
    for key in "${required[@]}"; do
      [[ -n ${counts[$key]+set} ]] || report "$file" "key '$key' is missing"
    done
  fi

  if [[ -n ${counts[title]+set} && -z ${values[title]} ]]; then
    report "$file" "title is empty"
  fi

  if [[ -n ${counts[issue]+set} ]]; then
    local issue="${values[issue]}"
    if [[ ! $issue =~ $ISSUE_PATTERN ]]; then
      report "$file" "issue must be 'owner/repo#N', not '$issue'"
    elif [[ -n $expected_issue && $issue != "$expected_issue" ]]; then
      report "$file" "issue is '$issue', but the file name needs '$expected_issue'"
    fi
  fi

  if [[ $kind == action ]]; then
    if [[ -n ${counts[phase]+set} && ${values[phase]} != pre && ${values[phase]} != post ]]; then
      report "$file" "phase must be 'pre' or 'post', not '${values[phase]}'"
    fi
    if [[ -n ${counts[required]+set} && ${values[required]} != true && ${values[required]} != false ]]; then
      report "$file" "required must be 'true' or 'false', not '${values[required]}'"
    fi
  elif [[ $kind == constraint ]]; then
    if [[ -n ${counts[mode]+set} && ${values[mode]} != after && ${values[mode]} != together ]]; then
      report "$file" "mode must be 'after' or 'together', not '${values[mode]}'"
    fi
    if [[ -n ${counts[requires]+set} ]]; then
      local requires="${values[requires]}" requires_pattern="^${other}>=(${VERSION_PATTERN})$"
      if [[ $requires =~ $requires_pattern ]]; then
        local version="${BASH_REMATCH[1]}"
        load_tags
        if [[ $tags_found == false ]]; then
          report "$file" "could not list the tags of lucoenergia/$other to check requires"
        elif [[ $known_tags != *$'\n'"$version"$'\n'* ]]; then
          report "$file" "requires $other $version, which is not a tag of lucoenergia/$other"
        fi
      elif [[ $requires =~ $ANY_REQUIRES_PATTERN ]]; then
        report "$file" "requires must reference the other component, $other, not '$requires'"
      else
        report "$file" "requires must be '$other>=X.Y.Z', not '$requires'"
      fi
    fi
  fi

  [[ -n $kind && ${#allowed[@]} -gt 0 ]] || return 0

  # Body: the level-2 headings outside code fences, compared with the sections of the kind.
  local -a found=()
  local fence_end=''
  while ((index < count)); do
    line="${lines[index]%$'\r'}"
    index=$((index + 1))
    if [[ -n $fence_end ]]; then
      [[ ! $line =~ $fence_end ]] || fence_end=''
    elif [[ $line =~ $BACKTICK_FENCE_START ]]; then
      fence_end="$BACKTICK_FENCE_END"
    elif [[ $line =~ $TILDE_FENCE_START ]]; then
      fence_end="$TILDE_FENCE_END"
    elif [[ $line =~ $HEADING_2 ]]; then
      line="${BASH_REMATCH[1]}"
      found+=("${line%"${line##*[![:space:]]}"}")
    elif [[ $line =~ $HEADING_1 ]]; then
      report "$file" "line $index is a level-1 heading; the body has only '## ' sections"
    fi
  done

  local -a expected=("${sections[@]}")
  [[ -z $optional_section ]] || expected+=("$optional_section")
  local -A seen=()
  local heading position last=-1 in_order=true
  for heading in "${found[@]}"; do
    if ! contains "$heading" "${expected[@]}"; then
      report "$file" "section '## $heading' is not allowed in kind '$kind'"
    elif [[ -n ${seen[$heading]+set} ]]; then
      report "$file" "section '## $heading' is repeated"
    else
      seen[$heading]=1
      for position in "${!expected[@]}"; do
        if [[ ${expected[position]} == "$heading" ]]; then
          ((position > last)) || in_order=false
          last=$position
        fi
      done
    fi
  done
  for heading in "${sections[@]}"; do
    [[ -n ${seen[$heading]+set} ]] || report "$file" "section '## $heading' is missing"
  done
  if [[ $in_order == false ]]; then
    local order
    order="$(printf "'## %s', " "${expected[@]}")"
    report "$file" "sections are out of order; the order is ${order%, }"
  fi
}

for file in "${files[@]}"; do
  validate_file "$file"
done

((problems == 0))
