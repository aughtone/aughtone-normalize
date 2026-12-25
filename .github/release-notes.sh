#!/usr/bin/env bash
# Prints one version's section of CHANGELOG.md, without its heading, as the notes for its GitHub release.
#
# Usage: .github/release-notes.sh <version> [changelog]
#
# A section runs from its "## [<version>]" heading to the next "## " heading, or, for the last section in the
# file, to the link definitions at its foot. The version must match exactly: 0.1.1 never matches 0.1.10.
# Exits non-zero, printing nothing, when the section is missing, empty, or longer than the 125,000 characters
# GitHub accepts for release notes.
set -euo pipefail

if [ $# -lt 1 ] || [ $# -gt 2 ] || [ -z "$1" ]; then
  echo "usage: $0 <version> [changelog]" >&2
  exit 2
fi

version="${1#v}"
changelog="${2:-$(dirname "$0")/../CHANGELOG.md}"
limit=125000

if [ ! -f "$changelog" ]; then
  echo "release-notes: no changelog at $changelog" >&2
  exit 1
fi

# Field comparison rather than a regex, so the dots in a version are never wildcards. Blank lines are held back
# until a line with text follows, which drops them from both ends of the section. Exit 3 means no heading matched.
status=0
notes=$(awk -v want="[$version]" '
  in_section && (/^## / || (substr($0, 1, 1) == "[" && index($0, "]: ") > 1)) { exit }
  in_section {
    if ($0 ~ /^[ \t\r]*$/) { if (started) blanks = blanks $0 "\n"; next }
    printf "%s%s\n", blanks, $0
    blanks = ""
    started = 1
    next
  }
  $1 == "##" && $2 == want { in_section = 1 }
  END { if (!in_section) exit 3 }
' "$changelog") || status=$?

if [ "$status" -eq 3 ]; then
  echo "release-notes: $changelog has no section for $version" >&2
  exit 1
elif [ "$status" -ne 0 ]; then
  exit "$status"
fi

if [ -z "$notes" ]; then
  echo "release-notes: the $version section of $changelog is empty" >&2
  exit 1
fi

# Counted in characters under a UTF-8 locale. Where that locale is missing, wc counts bytes, which is never fewer.
chars=$(printf '%s' "$notes" | LC_ALL=C.UTF-8 wc -m | tr -d '[:space:]')
if [ "$chars" -gt "$limit" ]; then
  echo "release-notes: the $version section is $chars characters; GitHub accepts at most $limit" >&2
  exit 1
fi

printf '%s\n' "$notes"
