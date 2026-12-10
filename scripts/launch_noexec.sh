#!/usr/bin/env bash
# Launch using the generated launcher WITHOUT exec so the process stays a child
# and inherits our stderr redirect. Logs are written inside the script.
set -uo pipefail
ROOT="$(CDPATH= cd -- "$(dirname "$0")/.." && pwd -P)" || exit 1
LAUNCHER="$ROOT/modules/microproject_ui/build/install/microproject_ui/bin/microproject_ui"
LOG="${MICROPROJECT_LOG:-$ROOT/build/gui_dbg.log}"

if [ ! -x "$LAUNCHER" ]; then
    echo "ERROR: Generated launcher not found at $LAUNCHER" >&2
    echo "Run './gradlew :microproject_ui:installDist' first." >&2
    exit 1
fi

echo "Launching with $LAUNCHER"
echo "Logging to $LOG"
"$LAUNCHER" "$@" > "$LOG" 2>&1
