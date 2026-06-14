#!/bin/sh
# lionClient launcher for macOS (double-clickable in Finder). Requires Java 21+.
cd "$(dirname "$0")" || exit 1
exec java -jar lionclient-launcher.jar "$@"
