#!/usr/bin/env bash
# Notifies the maintainer of vulnerabilities in the container image through one tracking issue
# (lucoenergia/conluz#695).
#
# Run failures are no notification: image-scan.yml runs after a release as github-actions[bot], releases are
# dispatched with GITHUB_TOKEN, HIGH findings never fail a run and code-scanning alerts send no email. So the
# workflows keep a single open issue titled TITLE, and every notification is an issue creation or a comment that
# @mentions NOTIFY_USER. Editing an issue body notifies nobody, so a body is never updated.
#
# Modes:
#   scan             called by image-scan.yml after every scan. Findings with no tracking issue open open one,
#                    assigned to NOTIFY_USER. Findings with one open add a comment only when their set differs
#                    from the set of the last scan notification. No findings with one open add a comment and
#                    close it. Every scan notification ends with a hidden marker holding the fingerprint of its
#                    set, which the next scan compares with.
#   release-blocked  called by build-and-push-image.yml when the gate blocks a release. It comments on the open
#                    tracking issue, or opens one, every time, with the gate findings (fixable CRITICAL). It
#                    carries no marker, so it does not change what the next scan compares with. If the findings
#                    hold no CRITICAL finding, the gate failed for another reason: the notification says so,
#                    and the script then exits non-zero.
#
# A finding is a fixable CRITICAL or HIGH vulnerability not accepted in .trivyignore, as Trivy reports it in
# FINDINGS_JSON. The fingerprint is the SHA-256 of the sorted, unique `VulnerabilityID|PkgName|InstalledVersion`
# lines, and is empty for no findings.
#
# Only issues opened by github-actions and markers in its own posts are read, so a public user can neither
# redirect the notifications with an issue of the same title nor silence them with a forged marker.
#
# Inputs, all through the environment:
#   MODE             scan or release-blocked.
#   FINDINGS_JSON    path of the Trivy JSON report. A missing or unreadable report is an error, never "no
#                    findings".
#   REPO             the repository, `<owner>/<name>`.
#   RUN_URL          the URL of the workflow run, linked from every notification.
#   NOTIFY_USER      the GitHub username to notify, from the repository variable IMAGE_SCAN_NOTIFY_USERNAME.
#   RELEASE_VERSION  the blocked release's version, for release-blocked only.
#   TITLE            the tracking issue's title.
#   GH_TOKEN         a token with `issues: write`, for gh.
#   DRY_RUN          1 to print the decided action and the text it would post instead of calling gh, for local
#                    verification. The issue state is then read from ISSUE_STATE_JSON: the path of a file holding
#                    `null` (no tracking issue open) or `{"number": N, "posts": [{"author": "...", "body":
#                    "..."}]}`, with the issue body first and then its comments, oldest first.

set -euo pipefail

BOT_LOGIN='github-actions[bot]'
LABEL='security'

fail() {
  echo "::error::$1" >&2
  exit 1
}

# The decision, a pure function of its arguments: the mode, the number of findings, whether a tracking issue is
# open (1 or 0), the fingerprint of the findings and the fingerprint in the last scan marker (`-` when there is
# none). Prints one of: create, comment-changed, comment-blocked, close, none.
decide() {
  local mode="$1" count="$2" has_issue="$3" fingerprint="$4" last_marker="$5"
  if [ "$mode" = 'release-blocked' ]; then
    if [ "$has_issue" = 1 ]; then echo 'comment-blocked'; else echo 'create'; fi
  elif [ "$has_issue" = 0 ]; then
    if [ "$count" -gt 0 ]; then echo 'create'; else echo 'none'; fi
  elif [ "$count" -eq 0 ]; then
    echo 'close'
  elif [ "$fingerprint" = "$last_marker" ]; then
    echo 'none'
  else
    echo 'comment-changed'
  fi
}

# --- Inputs ---

MODE="${MODE:-}"
NOTIFY_USER="${NOTIFY_USER:-}"
FINDINGS_JSON="${FINDINGS_JSON:-}"
REPO="${REPO:-}"
RUN_URL="${RUN_URL:-}"
RELEASE_VERSION="${RELEASE_VERSION:-}"
TITLE="${TITLE:-}"
DRY_RUN="${DRY_RUN:-}"

[ -n "$NOTIFY_USER" ] || fail 'IMAGE_SCAN_NOTIFY_USERNAME is not set; image-scan notifications cannot be delivered.'
[[ "$NOTIFY_USER" =~ ^[A-Za-z0-9]([A-Za-z0-9-]{0,37}[A-Za-z0-9])?$ ]] \
  || fail 'IMAGE_SCAN_NOTIFY_USERNAME is not a valid GitHub username.'
case "$MODE" in
  scan) ;;
  release-blocked) [ -n "$RELEASE_VERSION" ] || fail 'RELEASE_VERSION is required in release-blocked mode.' ;;
  *) fail 'MODE must be scan or release-blocked.' ;;
esac
[ -n "$REPO" ] || fail 'REPO is not set.'
[ -n "$RUN_URL" ] || fail 'RUN_URL is not set.'
[ -n "$TITLE" ] || fail 'TITLE is not set.'
[ -n "$FINDINGS_JSON" ] && [ -f "$FINDINGS_JSON" ] && [ -r "$FINDINGS_JSON" ] \
  || fail "The findings report ${FINDINGS_JSON:-(FINDINGS_JSON is not set)} is missing or unreadable."
jq -e 'type == "object" and has("SchemaVersion")' "$FINDINGS_JSON" >/dev/null 2>&1 \
  || fail "The findings report $FINDINGS_JSON is not a Trivy JSON report."

# --- Load ---

# One object per unique finding, CRITICAL first. release-blocked keeps the gate's set only.
findings=$(jq -c --arg mode "$MODE" '
  [.Results[]? | .Vulnerabilities[]?
    | {id: .VulnerabilityID, pkg: .PkgName, installed: .InstalledVersion, fixed: (.FixedVersion // ""),
       severity: .Severity}]
  | map(select($mode == "scan" or .severity == "CRITICAL"))
  | unique
  | sort_by(.severity != "CRITICAL", .id, .pkg, .installed)' "$FINDINGS_JSON")
count=$(jq 'length' <<<"$findings")
fingerprint=''
if [ "$count" -gt 0 ]; then
  fingerprint=$(jq -r '.[] | "\(.id)|\(.pkg)|\(.installed)"' <<<"$findings" | LC_ALL=C sort -u | sha256sum | cut -d ' ' -f 1)
fi

if [ "$DRY_RUN" = 1 ]; then
  [ -n "${ISSUE_STATE_JSON:-}" ] && [ -r "$ISSUE_STATE_JSON" ] || fail 'DRY_RUN needs ISSUE_STATE_JSON.'
  issue_state=$(jq -c '.' "$ISSUE_STATE_JSON")
else
  [ -n "${GH_TOKEN:-}" ] || fail 'GH_TOKEN is not set.'
  number=$(gh issue list --repo "$REPO" --state open --author app/github-actions \
      --search "\"$TITLE\" in:title" --limit 100 --json number,title \
    | jq -r --arg title "$TITLE" '[.[] | select(.title == $title) | .number] | sort | first // empty')
  if [ -z "$number" ]; then
    issue_state='null'
  else
    issue_state=$( {
        gh api "repos/$REPO/issues/$number" --jq '{author: .user.login, body: .body}'
        gh api --paginate "repos/$REPO/issues/$number/comments" --jq '.[] | {author: .user.login, body: .body}'
      } | jq -cs --argjson number "$number" '{number: $number, posts: .}')
  fi
fi

has_issue=0
number=''
last_marker='-'
if [ "$issue_state" != 'null' ]; then
  has_issue=1
  number=$(jq -r '.number' <<<"$issue_state")
  last_marker=$(jq -r --arg bot "$BOT_LOGIN" '
    [.posts[] | select(.author == $bot) | .body // ""
      | scan("<!-- image-scan-fingerprint: *([0-9a-f]*) *-->") | .[0]]
    | last // "-"' <<<"$issue_state")
fi

# --- Decide ---

action=$(decide "$MODE" "$count" "$has_issue" "$fingerprint" "$last_marker")

# --- Act ---

table() {
  echo '| ID | Package | Installed | Fixed | Severity |'
  echo '| --- | --- | --- | --- | --- |'
  # Code spans keep a package name such as `@scope/name` from mentioning anyone.
  jq -r 'def cell: "`" + (tostring | gsub("[`\n]"; "") | gsub("\\|"; "\\|")) + "`";
    .[] | "| \(.id | cell) | \(.pkg | cell) | \(.installed | cell) | \(.fixed | cell) | \(.severity) |"' \
    <<<"$findings"
}

marker() {
  echo
  echo "<!-- image-scan-fingerprint: $fingerprint -->"
}

text() {
  if [ "$MODE" = 'release-blocked' ]; then
    if [ "$count" -gt 0 ]; then
      echo "@$NOTIFY_USER the image gate blocked release \`$RELEASE_VERSION\`: the image has fixable CRITICAL" \
        "vulnerabilities that \`.trivyignore\` does not accept. Nothing was pushed."
      echo
      echo "Run: $RUN_URL"
      echo
      table
    else
      echo "@$NOTIFY_USER the image gate blocked release \`$RELEASE_VERSION\`. Nothing was pushed."
      echo
      echo 'The image gate failed, but the findings scan reported no CRITICAL finding. See the run log.'
      echo
      echo "Run: $RUN_URL"
    fi
  elif [ "$action" = 'close' ]; then
    echo "@$NOTIFY_USER the published image has no fixable CRITICAL or HIGH vulnerability left that" \
      "\`.trivyignore\` does not accept. Closing this issue."
    echo
    echo "Run: $RUN_URL"
    marker
  else
    if [ "$action" = 'create' ]; then
      echo "@$NOTIFY_USER the published image has fixable CRITICAL or HIGH vulnerabilities that" \
        "\`.trivyignore\` does not accept."
    else
      echo "@$NOTIFY_USER the fixable CRITICAL or HIGH vulnerabilities in the published image changed."
    fi
    echo
    echo "Run: $RUN_URL"
    echo
    table
    marker
  fi
  if [ "$action" = 'create' ]; then
    echo
    echo 'This issue is kept by the image scans (lucoenergia/conluz#695). A scan comments when the set of findings' \
      'changes and closes the issue when it finds none. A release blocked by the image gate always comments.'
  fi
}

# A blocked release whose findings hold no CRITICAL finding is notified, then fails the step: the gate failed
# for a reason the findings do not explain.
finish() {
  if [ "$MODE" = 'release-blocked' ] && [ "$count" -eq 0 ]; then
    fail 'The image gate failed, but the findings JSON has no CRITICAL finding; see the run log.'
  fi
}

echo "action: $action"
[ -z "$number" ] || echo "issue: #$number"

if [ "$action" = 'none' ]; then
  finish
  exit 0
fi

body_file=$(mktemp)
trap 'rm -f "$body_file"' EXIT
text >"$body_file"

if [ "$DRY_RUN" = 1 ]; then
  if [ "$action" = 'create' ]; then
    echo "title: $TITLE"
    echo "assignee: $NOTIFY_USER"
    echo "label: $LABEL, if it exists"
  fi
  echo '--- text ---'
  cat "$body_file"
  echo '--- end ---'
  [ "$action" != 'close' ] || echo "then: close #$number"
  finish
  exit 0
fi

case "$action" in
  create)
    label_args=()
    if [ "$(gh label list --repo "$REPO" --search "$LABEL" --limit 100 --json name \
        | jq --arg label "$LABEL" '[.[] | select(.name == $label)] | length')" -gt 0 ]; then
      label_args=(--label "$LABEL")
    fi
    gh issue create --repo "$REPO" --title "$TITLE" --body-file "$body_file" --assignee "$NOTIFY_USER" \
      "${label_args[@]}"
    ;;
  comment-changed | comment-blocked)
    gh issue comment "$number" --repo "$REPO" --body-file "$body_file"
    ;;
  close)
    gh issue comment "$number" --repo "$REPO" --body-file "$body_file"
    gh issue close "$number" --repo "$REPO"
    ;;
esac
finish
