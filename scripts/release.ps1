# Builds the two signed Android APKs and the Windows installer into release\.
# Usage: powershell -ExecutionPolicy Bypass -File scripts\release.ps1
# The first run creates your signing key. keytool and apksigner ask for the password themselves.
# Keep the key and its password: without them, installed apps cannot be updated any more.
param(
    [string]$Keystore = "$env:USERPROFILE\.android\phone-mirror-release.jks",
    [string[]]$SignerArgs = @(),
    [switch]$SkipWindows
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path $root 'release'
$version = (Get-Content "$root\pc\src-tauri\tauri.conf.json" -Raw | ConvertFrom-Json).version
function Assert-Ok($what) { if ($LASTEXITCODE -ne 0) { throw "$what failed (exit code $LASTEXITCODE)" } }

$sdk = $env:ANDROID_HOME
$props = "$root\android\local.properties"
if (-not $sdk -and (Test-Path $props)) {
    $line = Get-Content $props | Where-Object { $_ -like 'sdk.dir=*' } | Select-Object -First 1
    $sdk = $line.Substring(8).Replace('\:', ':').Replace('\\', '\')
}
$tools = Get-ChildItem "$sdk\build-tools" -Directory | Where-Object { $_.Name -match '^\d+(\.\d+)+$' } | Sort-Object { [version]$_.Name } | Select-Object -Last 1
if (-not $tools) { throw 'Android build-tools not found. Set ANDROID_HOME.' }
New-Item -ItemType Directory -Force $out | Out-Null

if (-not (Test-Path $Keystore)) {
    Write-Host "Creating your signing key: $Keystore"
    New-Item -ItemType Directory -Force (Split-Path $Keystore -Parent) | Out-Null
    & "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -keystore $Keystore -storetype PKCS12 -alias phone-mirror -keyalg RSA -keysize 4096 -validity 10000 -dname 'CN=Phone Mirror'
    Assert-Ok 'keytool'
}

Push-Location "$root\android"
try { & .\gradlew.bat test assembleRelease --console=plain -q; Assert-Ok 'Android build' } finally { Pop-Location }
$editions = @{ standard = "PhoneMirror-$version-android.apk"; privacy = "PhoneMirror-$version-android-private-apps.apk" }
foreach ($edition in $editions.Keys) {
    $dir = "$root\android\app\build\outputs\apk\$edition\release"
    $apk = Join-Path $out $editions[$edition]
    $aligned = "$dir\aligned.apk"
    & "$($tools.FullName)\zipalign.exe" -f -p 4 "$dir\app-$edition-release-unsigned.apk" $aligned; Assert-Ok 'zipalign'
    & "$($tools.FullName)\apksigner.bat" sign --ks $Keystore --ks-key-alias phone-mirror --v4-signing-enabled false @SignerArgs --out $apk $aligned; Assert-Ok 'apksigner'
    & "$($tools.FullName)\apksigner.bat" verify $apk; Assert-Ok 'APK verification'
}

if (-not $SkipWindows) {
    # own target folder, so a running Phone Mirror does not block the build
    $env:CARGO_TARGET_DIR = "$root\pc\src-tauri\target\ship"
    Push-Location "$root\pc"
    try { & npm.cmd ci; Assert-Ok 'npm ci'; & npm.cmd run tauri build; Assert-Ok 'Windows build' } finally { Pop-Location }
    Copy-Item "$env:CARGO_TARGET_DIR\release\bundle\nsis\Phone Mirror_${version}_x64-setup.exe" "$out\PhoneMirror-$version-windows-x64-setup.exe" -Force
}
$sums = Get-ChildItem $out -File | Where-Object { $_.Name -like "PhoneMirror-$version-*" } | ForEach-Object { "$((Get-FileHash $_.FullName).Hash.ToLower())  $($_.Name)" }
[IO.File]::WriteAllText("$out\SHA256SUMS.txt", ($sums -join "`n") + "`n")  # LF, so sha256sum -c works everywhere
Write-Host "Done: $out"
Get-ChildItem $out -File | Select-Object Name, Length | Format-Table
