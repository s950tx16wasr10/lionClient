#!/bin/sh
# lionClient launcher (Linux / macOS). Requires a Java 21+ runtime on PATH.
cd "$(dirname "$0")" || exit 1
exec java -jar lionclient-launcher.jar "$@"
