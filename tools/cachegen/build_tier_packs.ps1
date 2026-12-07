# 生成多档位史莱姆缓存 pack（APK 内置 pack 用）
# 用法：powershell -ExecutionPolicy Bypass -File tools\cachegen\build_tier_packs.ps1
# 需要：先运行 build_cachegen.ps1 生成 tools\cachegen\out\cachegen.exe；Python 带标准库即可。
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$cg = Join-Path $PSScriptRoot 'out\cachegen.exe'
if (-not (Test-Path $cg)) { throw "cachegen.exe 不存在，请先运行 build_cachegen.ps1" }
$py = if (Test-Path 'C:\Users\Administrator\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe') {
    'C:\Users\Administrator\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe'
} else { 'python' }
$tmp = Join-Path $env:TEMP 'slimefinder_cachepacks'
New-Item -ItemType Directory -Force -Path $tmp | Out-Null
$assets = Join-Path $root 'app\src\main\assets'

# radius -> sizeChunks = radius*2；tile=512，所以 radius 必须是 256 的倍数
$tiers = @(
    @{ radius = 1024;  out = 'slimecache.pack' },
    @{ radius = 4096;  out = 'slimecache_4096.pack' },
    @{ radius = 16384; out = 'slimecache_16384.pack' }
)
foreach ($t in $tiers) {
    $r = [int]$t.radius
    $size = $r * 2
    $raw = Join-Path $tmp "raw_$r.bin"
    $pack = Join-Path $tmp $t.out
    Write-Host "生成 ±$r 区块缓存（$size x $size 区块）…"
    & $cg $raw (-$r) (-$r) $size
    & $py (Join-Path $PSScriptRoot 'pack_from_raw.py') --raw $raw --out $pack --min-cx (-$r) --min-cz (-$r) --size $size --level 9
    Copy-Item $pack (Join-Path $assets $t.out) -Force
    Write-Host ("  -> app\src\main\assets\{0} ({1:N1} MB)" -f $t.out, ((Get-Item $pack).Length / 1MB))
    Remove-Item $raw -Force
}
Write-Host '全部档位 pack 已生成。注意：*.pack 在 .gitignore 中，不随源码提交。'
