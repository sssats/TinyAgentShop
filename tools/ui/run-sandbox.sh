#!/usr/bin/env bash
# Starts the sandbox IDE on a throwaway project with background mode off (tools/ui/README.md).
# Claude Code's own environment is dropped, or a `claude` started in the sandbox would count as a child
# session and not show in `claude agents`.
# --demo: made-up sessions only (tools/ui/make-demo.py), for screenshots.
set -e
cd "$(dirname "$0")/../.."
dir="$PWD/build/ui-project"
demo=()
if [ "$1" = "--demo" ]; then
  dir="$(python tools/ui/make-demo.py | tr -d '\r')"
  demo=(-PdemoHome="$(dirname "$(dirname "$dir")")")
fi
mkdir -p "$dir/.idea"
[ -f "$dir/.idea/workspace.xml" ] || cat > "$dir/.idea/workspace.xml" <<'XML'
<?xml version="1.0" encoding="UTF-8"?>
<project version="4">
  <component name="ClaudeSessions">
    <option name="attach" value="false" />
  </component>
</project>
XML
exec env $(env | grep -o '^CLAUDE[A-Z_]*' | sed 's/^/-u /') ./gradlew runIde "${demo[@]}" -PopenProject="$(cygpath -w "$dir" 2>/dev/null || echo "$dir")"
