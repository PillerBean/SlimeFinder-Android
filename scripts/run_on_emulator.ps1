# 一键：启动模拟器（如未运行）→ 构建 → 安装 → 启动应用
# 用法：powershell -ExecutionPolicy Bypass -File scripts\run_on_emulator.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$adb = 'D:\SDK\platform-tools\adb.exe'
$emulator = 'D:\SDK\emulator\emulator.exe'
$avd = 'api36'

if (-not (Test-Path $adb)) { throw "未找到 adb：$adb" }

& $adb start-server | Out-Null
$running = (& $adb devices) | Select-String 'emulator-\d+\s+device'
if (-not $running) {
    Write-Host "启动模拟器 $avd（窗口会弹出，首次开机约 1-2 分钟）..."
    Start-Process -FilePath $emulator -ArgumentList @(
        '-avd', $avd, '-gpu', 'swiftshader_indirect', '-no-audio', '-no-boot-anim', '-no-snapshot-load'
    )
    $deadline = (Get-Date).AddMinutes(5)
    $boot = ''
    while ((Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 3
        $dev = (& $adb devices) | Select-String 'emulator-\d+\s+device'
        if ($dev) { $boot = (& $adb shell getprop sys.boot_completed 2>$null).Trim() }
        if ($boot -eq '1') { break }
    }
    if ($boot -ne '1') { throw '模拟器启动超时，请手动运行：D:\SDK\emulator\emulator.exe -avd api36' }
}
Write-Host '模拟器已就绪。'

& (Join-Path $PSScriptRoot 'build_debug.ps1')
$apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
& $adb install -r $apk
if ($LASTEXITCODE -ne 0) { throw '安装失败' }
& $adb shell am force-stop com.pillerbean.slimefinder
& $adb shell am start -n com.pillerbean.slimefinder/.MainActivity
Write-Host '已安装并启动：请在模拟器窗口中操作测试。'
