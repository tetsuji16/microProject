#!/usr/bin/env bash
# Launch the already-built installDist layout using the generated launcher.
# The generated launcher is the single source of truth for classpath and JVM options.
set -euo pipefail

ROOT="$(CDPATH= cd -- "$(dirname "$0")/.." && pwd -P)" || exit 1
LAUNCHER="$ROOT/modules/microproject_ui/build/install/microproject_ui/bin/microproject_ui"

if [ ! -x "$LAUNCHER" ]; then
    echo "ERROR: Generated launcher not found at $LAUNCHER" >&2
    echo "Run './gradlew :microproject_ui:installDist' first." >&2
    exit 1
fi

exec "$LAUNCHER" "$@"
