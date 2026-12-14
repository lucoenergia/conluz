#!/usr/bin/env bash
# Fails when the tracked tree names the operator's private deployment repository (#690), in a file's contents or in
# a file's path. This repository is public: environment-specific values, and the repository that holds them, stay
# out of it. The rule is the "Deployment & infrastructure boundary" section of AGENTS.md.
#
# Run it from anywhere inside a checkout: it scans the whole tracked tree, whatever the working directory. Outside a
# Git repository, or when Git fails, it fails rather than pass.
#
# The pattern does not match its own text, because after the first word comes "[", so this script never reports
# itself.

set -euo pipefail

readonly PATTERN='conluz[-_ ]?infra'
readonly SECTION='AGENTS.md#deployment--infrastructure-boundary'

# indent <lines>: prints each line indented by two spaces.
indent() {
  local line
  while IFS= read -r line; do
    printf '  %s\n' "$line"
  done <<< "$1"
}

top_level="$(git rev-parse --show-toplevel)"
cd "$top_level"

status=0
content_hits="$(git grep -n -i -E "$PATTERN")" || status=$?
if [[ $status -gt 1 ]]; then
  echo "git grep failed with status $status" >&2
  exit "$status"
fi

tracked="$(git ls-files)"
status=0
path_hits="$(grep -i -E "$PATTERN" <<< "$tracked")" || status=$?
if [[ $status -gt 1 ]]; then
  echo "grep failed with status $status" >&2
  exit "$status"
fi

if [[ -z "$content_hits" && -z "$path_hits" ]]; then
  echo "No references to the private deployment repository."
  exit 0
fi

{
  echo "The tracked tree references the private deployment repository."
  if [[ -n "$content_hits" ]]; then
    echo
    echo "File contents:"
    indent "$content_hits"
  fi
  if [[ -n "$path_hits" ]]; then
    echo
    echo "File paths:"
    indent "$path_hits"
  fi
  echo
  echo "Environment-specific values belong to the operator's private deployment configuration and to gitignored"
  echo ".env files on the host. This public repository never names the repository that holds them: replace each"
  echo "reference with a generic phrase. See $SECTION."
} >&2
exit 1
