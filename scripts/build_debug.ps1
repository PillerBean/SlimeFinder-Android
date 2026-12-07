# 构建 debug APK（Windows PowerShell）
# 用法：在仓库根目录执行  powershell -ExecutionPolicy Bypass -File scripts\build_debug.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

if (-not $env:JAVA_HOME) {
    $candidates = @(
        'C:\Program Files\Microsoft\jdk-21.0.11.10-hotspot',
        'C:\Program Files\Java\jdk-21',
        'C:\Program Files\Android\Android Studio\jbr'
    )
    foreach ($c in $candidates) {
        if (Test-Path $c) { $env:JAVA_HOME = $c; break }
    }
}
if (-not $env:JAVA_HOME) { throw '未找到 JDK 21，请设置 JAVA_HOME' }
Write-Host "JAVA_HOME = $env:JAVA_HOME"

$localGradle = 'C:\Users\Administrator\gradle-9.6.0\bin\gradle.bat'
if (Test-Path $localGradle) {
    & $localGradle -p $root assembleDebug --console=plain
} else {
    & (Join-Path $root 'gradlew.bat') -p $root assembleDebug --console=plain
}
if ($LASTEXITCODE -ne 0) { throw "Gradle 构建失败（exit $LASTEXITCODE）" }

$apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
if (-not (Test-Path $apk)) { throw "未找到 APK：$apk" }
Write-Host "APK: $apk"
