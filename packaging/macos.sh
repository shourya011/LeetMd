#!/usr/bin/env bash
# LeetMd macOS packaging — DEPLOYMENT §5.2 (P11-2).
# Run on macOS 12+ with Xcode Command Line Tools (jpackage --type dmg needs them).
# Unsigned MVP build: users right-click → Open (Gatekeeper steps: DEPLOYMENT §7.2).
# NOT executed in the Linux dev sandbox — run on a Mac and record the dmg install →
# launch → fixture-run pass (incl. the xattr workaround) in TESTING §14.
# Optional signing later (ADR-015, needs Apple Developer ID):
#   add: --mac-sign --mac-package-identifier io.leetmd.app
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 17+ that ships jpackage}"

VERSION=$(sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' pom.xml | head -1)
APP_VERSION=${VERSION%%-*}
echo "project=$VERSION app-version=$APP_VERSION"

mvn -q -B package -DskipTests
rm -rf target/pkg-input target/dist
mkdir -p target/pkg-input target/dist
cp "target/leetmd-${VERSION}-all.jar" target/pkg-input/

"$JAVA_HOME/bin/jpackage" \
  --name LeetMd --app-version "$APP_VERSION" \
  --input target/pkg-input --main-jar "leetmd-${VERSION}-all.jar" \
  --main-class com.leetmd.app.Main \
  --icon packaging/icons/app.icns \
  --dest target/dist --type dmg

# fallback artifact for users who already have a JRE 17+
cp "target/leetmd-${VERSION}-all.jar" "target/dist/leetmd-${APP_VERSION}-all.jar"
ls -la target/dist/
