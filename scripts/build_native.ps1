# Build Android native lib via ndk-build (ASCII staging; Chinese project path is unsupported by ndk-build).
# Usage: powershell -ExecutionPolicy Bypass -File scripts\build_native.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$ndk = 'D:\SDK\ndk\28.2.13676358'
$ndkBuild = Join-Path $ndk 'ndk-build.cmd'
if (-not (Test-Path $ndkBuild)) { throw "ndk-build not found: $ndkBuild" }

$staging = Join-Path $env:LOCALAPPDATA 'SlimeFinderBuild\native'
$jni = Join-Path $staging 'jni'
if (Test-Path $jni) { Remove-Item -Recurse -Force $jni }
New-Item -ItemType Directory -Force -Path $jni | Out-Null
Copy-Item -Recurse -Force (Join-Path $root 'app\src\main\cpp\*') $jni

Push-Location $staging
try {
    & $ndkBuild -j8 NDK_PROJECT_PATH=. APP_BUILD_SCRIPT=jni\Android.mk NDK_APPLICATION_MK=jni\Application.mk
    if ($LASTEXITCODE -ne 0) { throw "ndk-build failed (exit $LASTEXITCODE)" }
} finally {
    Pop-Location
}

$libs = Join-Path $staging 'libs'
if (-not (Test-Path $libs)) { throw "native libs not found: $libs" }
$dest = Join-Path $root 'app\src\main\jniLibs'
foreach ($abi in @('arm64-v8a', 'armeabi-v7a', 'x86_64')) {
    $src = Join-Path $libs "$abi\libslimecore.so"
    if (-not (Test-Path $src)) { throw "missing $src" }
    $abiDest = Join-Path $dest $abi
    New-Item -ItemType Directory -Force -Path $abiDest | Out-Null
    Copy-Item -Force $src (Join-Path $abiDest 'libslimecore.so')
    Write-Host "copied: $abi\libslimecore.so"
}
Write-Host "native build OK"
