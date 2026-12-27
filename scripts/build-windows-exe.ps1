$ErrorActionPreference = "Stop"
$RootDir = Split-Path -Parent $PSScriptRoot

Write-Host "==> [1/4] Building Vue 3 frontend..."
Push-Location "$RootDir/frontend"
npm ci
npm run build
Pop-Location

$StaticDir = "$RootDir/backend/src/main/resources/static"
if (Test-Path $StaticDir) { Remove-Item -Recurse -Force $StaticDir }
New-Item -ItemType Directory -Force -Path $StaticDir | Out-Null
Copy-Item -Recurse -Force "$RootDir/frontend/dist/*" $StaticDir

Write-Host "==> [2/4] Packaging Spring Boot backend JAR..."
Push-Location "$RootDir/backend"
mvn -B clean package -DskipTests
Pop-Location

$BackendBundle = "$RootDir/desktop/bundle/backend"
if (Test-Path $BackendBundle) { Remove-Item -Recurse -Force $BackendBundle }
New-Item -ItemType Directory -Force -Path $BackendBundle | Out-Null
Copy-Item -Force "$RootDir/backend/target/connectsphere.jar" "$BackendBundle/connectsphere.jar"

Write-Host "==> [3/4] Creating minimal embedded Windows x64 JRE via jlink..."
$JreDir = "$RootDir/desktop/bundle/jre"
if (Test-Path $JreDir) { Remove-Item -Recurse -Force $JreDir }
$Modules = "java.base,java.compiler,java.desktop,java.instrument,java.logging,java.management,java.naming,java.net.http,java.prefs,java.rmi,java.scripting,java.security.jgss,java.security.sasl,java.sql,jdk.crypto.ec,jdk.charsets,jdk.jfr,jdk.unsupported"

& "$env:JAVA_HOME/bin/jlink.exe" `
  --add-modules $Modules `
  --strip-debug `
  --no-man-pages `
  --no-header-files `
  --compress=zip-6 `
  --output $JreDir

Write-Host "==> [4/4] Building portable single-file Windows x64 EXE..."
$env:CSC_IDENTITY_AUTO_DISCOVERY = "false"
Push-Location "$RootDir/desktop"
if (Test-Path "out") { Remove-Item -Recurse -Force "out" }
npm install
npx electron-builder --win portable --x64 --publish never
Pop-Location

if (Test-Path "$RootDir/desktop/out/win-unpacked") {
  Remove-Item -Recurse -Force "$RootDir/desktop/out/win-unpacked"
}
Get-ChildItem -Path "$RootDir/desktop/out" -File | Where-Object { $_.Extension -ne ".exe" } | Remove-Item -Force

$Exe = Get-ChildItem -Path "$RootDir/desktop/out" -Filter "*.exe" -File | Select-Object -First 1
Write-Host ""
Write-Host "Done! Portable single-file EXE:"
Write-Host "  $($Exe.FullName)"
