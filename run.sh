#!/bin/zsh
# Launch Anemone on native macOS arm64 with JDK 25/26 + JogAmp 2.6.0 + Groovy 4.
# Build first:  JAVA_HOME=$(/usr/libexec/java_home -v 25) ant jars
set -e
JH=$(/usr/libexec/java_home -v 25 2>/dev/null || /usr/libexec/java_home)
cd "$(dirname "$0")/build"
exec "$JH/bin/java" \
  --enable-native-access=ALL-UNNAMED \
  --add-opens java.base/java.lang=ALL-UNNAMED \
  --add-opens java.base/java.lang.reflect=ALL-UNNAMED \
  --add-opens java.base/java.lang.invoke=ALL-UNNAMED \
  --add-opens java.base/java.util=ALL-UNNAMED \
  --add-opens java.base/java.io=ALL-UNNAMED \
  --add-opens java.base/java.net=ALL-UNNAMED \
  --add-opens java.base/java.text=ALL-UNNAMED \
  --add-opens java.desktop/java.awt=ALL-UNNAMED \
  --add-opens java.desktop/sun.awt=ALL-UNNAMED \
  --add-opens java.desktop/java.awt.font=ALL-UNNAMED \
  --add-opens java.desktop/sun.java2d=ALL-UNNAMED \
  -Dsun.java2d.opengl=false \
  -Dsun.java2d.pmoffscreen=false \
  -Dsun.awt.noerasebackground=true \
  -Dhaven.resdir=res \
  -jar maid.jar "${@:-legacy.havenandhearth.com}"
