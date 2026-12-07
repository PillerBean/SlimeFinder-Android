# Build host cachegen (MSVC, AVX2), reusing desktop FastMt.cpp.
# Usage: powershell -ExecutionPolicy Bypass -File tools\cachegen\build_cachegen.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$desktop = 'D:\DeepSeek harness\史莱姆区块查找器\SlimeFinder'
$vcvars = 'D:\Visual Studio\Visual Studio\VC\Auxiliary\Build\vcvars64.bat'
if (-not (Test-Path $vcvars)) { throw "vcvars64.bat not found: $vcvars" }
if (-not (Test-Path (Join-Path $desktop 'src\core\FastMt.cpp'))) { throw "desktop FastMt.cpp not found" }

$outDir = Join-Path $PSScriptRoot 'out'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$cmd = @(
    "call `"$vcvars`" >nul",
    "cl /nologo /utf-8 /O2 /EHsc /std:c++17 /arch:AVX2 /I`"$desktop\src`" `"$PSScriptRoot\cachegen.cpp`" `"$desktop\src\core\FastMt.cpp`" /Fe:`"$outDir\cachegen.exe`" /Fo:`"$outDir\\`""
) -join " && "
cmd /c $cmd
if ($LASTEXITCODE -ne 0) { throw "cachegen build failed (exit $LASTEXITCODE)" }
Write-Host "cachegen: $outDir\cachegen.exe"
