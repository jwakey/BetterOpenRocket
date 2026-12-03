#!/usr/bin/env bash
# Sets build.version to the given release version and adds a section for it to ReleaseNotes.md.
# The welcome window after an update, and WelcomeInfoTest, read the running version's section.
# Usage: set-release-version.sh <version> <owner/repo>
set -euo pipefail

version="$1"
repo="$2"

perl -pi -e "s/^build\.version=.*/build.version=${version}/" core/src/main/resources/build.properties
grep -q "^build.version=${version}\$" core/src/main/resources/build.properties

python=$(command -v python3 || command -v python)
"$python" - "$version" "$repo" <<'PY'
import datetime, sys
version, repo = sys.argv[1], sys.argv[2]
title = f"BetterOpenRocket {version} ({datetime.date.today().isoformat()})"
lines = [
    f'<div id="{version}">', "", title, "-" * len(title), "",
    "Welcome to the new version of BetterOpenRocket, the redesigned OpenRocket interface.", "",
    f"See what changed on the release page: https://github.com/{repo}/releases/tag/release-{version}", "",
    "</div>", "", "",
]
path = "ReleaseNotes.md"
with open(path, encoding="utf-8", newline="") as f:
    text = f.read()
marker = text.index('<div id="')
with open(path, "w", encoding="utf-8", newline="") as f:
    f.write(text[:marker] + "\n".join(lines) + text[marker:])
PY
grep -q "<div id=\"${version}\">" ReleaseNotes.md
echo "Release version: ${version}"
