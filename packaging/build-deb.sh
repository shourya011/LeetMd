#!/usr/bin/env bash
# LeetMd .deb without fakeroot (P11-3 fallback): stages the jpackage app-image by hand and
# builds with `dpkg-deb --root-owner-group` (dpkg >= 1.19). Equivalent output to
# `jpackage --type deb` (which hard-requires fakeroot — DEPLOYMENT §5.3 note).
# Prereq: packaging/linux.sh already produced target/dist/LeetMd (app-image).
set -euo pipefail
cd "$(dirname "$0")/.."

VERSION=$(sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' pom.xml | head -1)
APP_VERSION=${VERSION%%-*}
[ -d target/dist/LeetMd ] || { echo "run packaging/linux.sh first (app-image missing)"; exit 1; }

R=target/deb-root
rm -rf "$R"
mkdir -p "$R/DEBIAN" "$R/opt/leetmd" "$R/usr/bin" "$R/usr/share/applications" \
         "$R/usr/share/icons/hicolor/256x256/apps"

cp -a target/dist/LeetMd "$R/opt/leetmd/"

cat > "$R/DEBIAN/control" <<EOF
Package: leetmd
Version: ${APP_VERSION}
Architecture: amd64
Maintainer: leetmd-maintainer <leetmd-maintainer@users.noreply.github.com>
Section: devel
Priority: optional
Depends: libc6, libx11-6, libxext6, libxrender1, libxtst6, libxi6
Description: LeetMd - local-first LeetCode Markdown submission assistant
 Unofficial helper that turns a Markdown problem list into browser-assisted
 submissions on leetcode.com. No affiliation with LeetCode; credentials are
 never stored by the app (browser profile only).
EOF

cat > "$R/usr/bin/leetmd" <<'EOF'
#!/bin/sh
exec /opt/leetmd/LeetMd/bin/LeetMd "$@"
EOF
chmod 755 "$R/usr/bin/leetmd"

cat > "$R/usr/share/applications/leetmd.desktop" <<'EOF'
[Desktop Entry]
Name=LeetMd
Comment=Local-first LeetCode Markdown submission assistant (unofficial)
Exec=/usr/bin/leetmd
Icon=leetmd
Terminal=false
Type=Application
Categories=Development;
EOF

cp packaging/icons/leetmd-256.png "$R/usr/share/icons/hicolor/256x256/apps/leetmd.png"

dpkg-deb --build --root-owner-group "$R" "target/dist/leetmd_${APP_VERSION}_amd64.deb"
echo "== deb built =="
ls -la target/dist/*.deb
dpkg-deb --info "target/dist/leetmd_${APP_VERSION}_amd64.deb" | head -20
dpkg-deb --contents "target/dist/leetmd_${APP_VERSION}_amd64.deb" | grep -E "bin/leetmd|desktop|leetmd.png|bin/LeetMd$"
