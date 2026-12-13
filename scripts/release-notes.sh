#!/usr/bin/env sh
set -eu
root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
version=${1:?usage: release-notes.sh VERSION}
awk -v heading="## $version" '
  /^## / {
    if (found) exit
    if ($0 == heading) found = 1
    next
  }
  found { print; if (NF) body = 1 }
  END { if (!body) exit 1 }
' "$root/CHANGELOG.md"
