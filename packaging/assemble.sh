#!/usr/bin/env bash
# Assemble per-platform lionClient launcher bundles from a completed build.
# Run after: ant jars launcher
set -euo pipefail

VER="${GITHUB_REF_NAME:-dev}"
OUT="dist-release"
BUILD="build"

rm -rf staging "$OUT"
mkdir -p "$OUT" staging

# Client jars shipped in every bundle. haven-res.jar is intentionally NOT bundled
# (the client downloads game resources at runtime; we don't redistribute them).
COMMON_JARS="lionclient-launcher.jar maid.jar jogl-all.jar gluegen-rt.jar groovy.jar rhino.jar antlr.jar asm.jar asm-analysis.jar asm-commons.jar asm-tree.jar asm-util.jar sqlite-jdbc.jar slf4j-api.jar slf4j-nop.jar"

bundle() {
  name="$1"; shift
  natives="$*"
  d="staging/lionClient-${VER}-${name}"
  mkdir -p "$d/res" "$d/scripts" "$d/doc"
  for j in $COMMON_JARS; do cp "$BUILD/$j" "$d/"; done
  for n in $natives; do cp "natives/$n" "$d/"; done
  [ -d "$BUILD/res" ] && cp -R "$BUILD/res/." "$d/res/" || true
  [ -d scripts ] && cp -R scripts/. "$d/scripts/" || true
  cp ./*.conf "$d/" 2>/dev/null || true
  cp README.md COPYING "$d/"
  cp geoloc.dat "$d/"                       # world-map geolocation index (read from cwd at runtime)
  cp doc/LGPL-3 doc/GPL-3 doc/lionclient-logo.png "$d/doc/"
  cp packaging/run.sh packaging/run.command packaging/run.bat "$d/"
  chmod +x "$d/run.sh" "$d/run.command"
  ( cd staging && zip -rq "../$OUT/lionClient-${VER}-${name}.zip" "lionClient-${VER}-${name}" )
  echo "built  $OUT/lionClient-${VER}-${name}.zip"
}

MAC="jogl-all-natives-macosx-universal.jar gluegen-rt-natives-macosx-universal.jar"
WIN="jogl-all-natives-windows-amd64.jar gluegen-rt-natives-windows-amd64.jar"
LX64="jogl-all-natives-linux-amd64.jar gluegen-rt-natives-linux-amd64.jar"
LARM="jogl-all-natives-linux-aarch64.jar gluegen-rt-natives-linux-aarch64.jar"

bundle macos       $MAC
bundle windows-x64 $WIN
bundle linux-x64   $LX64
bundle linux-arm64 $LARM
bundle universal   $MAC $WIN $LX64 $LARM

ls -la "$OUT"
