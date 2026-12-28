#!/usr/bin/env bash
#
# Fails when a list of temporary exceptions of the checks of tests holds an entry that the base of
# a pull request has fewer times: an entry added, or put in place of another. It names each one.
#
#     .github/scripts/check-exceptions-only-shrink.sh <base ref>
#
# The lists are the findings of Checkstyle in config/checkstyle/exceptions-in-tests/, one file per
# module and one <suppress line per finding, and the copies in config/cpd/copies-in-tests.txt, one
# line per copy. They only shrink (C15). A list the base does not have passes, with a message.
#
# Run it from the root of the checkout, with the base fetched. CI passes the first parent of the
# merge commit; locally, pass "$(git merge-base HEAD origin/master)".

set -euo pipefail

fail() {
  echo "check-exceptions-only-shrink: $*" >&2
  exit 1
}

base=${1:?usage: check-exceptions-only-shrink.sh <base ref>}
git rev-parse --verify --quiet "$base^{commit}" >/dev/null || fail "no commit $base: fetch it first"
test -f pom.xml || fail "no pom.xml here: run it from the root of the checkout"

findings=config/checkstyle/exceptions-in-tests
copies=config/cpd/copies-in-tests.txt
added_somewhere=false

# The entries of the findings, in the checkout or at a commit: every line of every list that opens
# an element <suppress or <suppress-xpath.
findings_here() {
  if test -d "$findings"; then
    cat "$findings"/*.xml 2>/dev/null | grep -E '<suppress[ -]' || true
  fi
}
findings_at() {
  git ls-tree --name-only "$1:$findings" | while IFS= read -r list; do
    git show "$1:$findings/$list"
  done | grep -E '<suppress[ -]' || true
}

# The entries of the copies: every line that does not start with #, as the build reads them.
copies_here() {
  if test -f "$copies"; then
    grep -v '^#' "$copies" || true
  fi
}
copies_at() {
  git show "$1:$copies" | grep -v '^#' || true
}

# comm -13 on sorted lines keeps the lines of the second input that the first has fewer times.
compare() {
  local what=$1 here=$2 at=$3 added
  if ! git cat-file -e "$base:$what" 2>/dev/null; then
    echo "$what: $base has none, so no entry can be new"
    return
  fi
  added=$(LC_ALL=C comm -13 <("$at" "$base" | LC_ALL=C sort) <("$here" | LC_ALL=C sort))
  if test -n "$added"; then
    echo "$what holds entries that $base does not have, or has fewer times; fix the finding instead:" >&2
    printf '%s\n' "$added" >&2
    added_somewhere=true
  else
    echo "$what: no entry added"
  fi
}

compare "$findings" findings_here findings_at
compare "$copies" copies_here copies_at

if "$added_somewhere"; then
  exit 1
fi
