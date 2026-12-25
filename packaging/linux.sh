#!/usr/bin/env bash
# LeetMd Linux packaging — DEPLOYMENT §5.3 (P11-3).
# Builds: portable app-image tar.gz + .deb with desktop entry and icon.
# Requires: JDK 17+ with jpackage on PATH via JAVA_HOME, Maven, dpkg-deb (standard on Debian/Ubuntu).
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 17+ that ships jpackage}"

VERSION=$(sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' pom.xml | head -1)
APP_VERSION=${VERSION%%-*}   # strip -SNAPSHOT → numeric x.y.z (DEPLOYMENT §10)
echo "project=$VERSION app-version=$APP_VERSION"

mvn -q -B package -DskipTests

rm -rf target/pkg-input target/dist
mkdir -p target/pkg-input target/dist
# jpackage input = shaded fat jar (thin jar alone has no runtime deps — §4/§5 wording fixed in P12-2)
cp "target/leetmd-${VERSION}-all.jar" target/pkg-input/

JP="$JAVA_HOME/bin/jpackage"
BASE=(--name LeetMd --app-version "$APP_VERSION"
      --input target/pkg-input --main-jar "leetmd-${VERSION}-all.jar"
      --main-class com.leetmd.app.Main
      --icon packaging/icons/leetmd-256.png
      --dest target/dist)

# 1) portable app-image → tar.gz (no extra tools needed)
"$JP" "${BASE[@]}" --type app-image
tar -czf "target/dist/LeetMd-${APP_VERSION}-linux-x64.tar.gz" -C target/dist LeetMd

# 2) distro package + menu entry — jpackage --type deb hard-requires fakeroot (absent on many
#    machines, no root here); packaging/build-deb.sh stages the same layout and builds with
#    `dpkg-deb --root-owner-group` instead (equivalent .deb, no fakeroot needed).
./packaging/build-deb.sh

echo "== artifacts =="
ls -la target/dist/
