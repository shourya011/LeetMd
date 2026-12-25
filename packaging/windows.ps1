# LeetMd Windows packaging - DEPLOYMENT 5.1 (P11-1).
# Run on Windows 10/11 with: JDK 17+ (jpackage) as JAVA_HOME, WiX 3.x on PATH, Maven.
# Result: target/dist/LeetMd-<ver>.exe (per-user install, Start-menu shortcut) plus the
# shaded-jar fallback for users who already have a JRE 17+.
# NOT executed in the Linux dev sandbox - run on a Windows machine/VM and record the
# install -> launch -> fixture-run -> uninstall pass in TESTING section 14.
$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")

$xml = [xml](Get-Content pom.xml)
$VERSION = $xml.project.version
$APP_VERSION = ($VERSION -split "-")[0]
Write-Host "project=$VERSION app-version=$APP_VERSION"

mvn -q -B package -DskipTests
if ($LASTEXITCODE -ne 0) { throw "mvn package failed" }

Remove-Item -Recurse -Force target/pkg-input, target/dist -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Path target/pkg-input, target/dist | Out-Null
Copy-Item "target/leetmd-$VERSION-all.jar" target/pkg-input/

$jpackage = Join-Path $env:JAVA_HOME "bin\jpackage.exe"
& $jpackage --name LeetMd --app-version $APP_VERSION `
  --input target/pkg-input --main-jar "leetmd-$VERSION-all.jar" `
  --main-class com.leetmd.app.Main `
  --icon packaging\icons\leetmd.ico `
  --dest target/dist `
  --type exe --win-menu --win-shortcut --win-per-user-install `
  --win-shortcut-display-name "LeetMd" --win-dir-chooser
if ($LASTEXITCODE -ne 0) { throw "jpackage exe failed - is WiX 3.x installed and on PATH?" }

# fallback artifact (DEPLOYMENT section 4): runs with any JRE 17+
Copy-Item "target/leetmd-$VERSION-all.jar" "target/dist/leetmd-$APP_VERSION-all.jar"
Get-ChildItem target/dist
