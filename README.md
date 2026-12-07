# SlimeFinder-Android

SlimeFinder 史莱姆区块查找器的 **Minecraft 基岩版 · 安卓版（功能阉割版）**。
应用名：**SlimeFinder**；图标：史莱姆方块（mipmap 48–192px，v0.3.1 发布后提交）。

> 状态：**P1 UI 已完成，P2 真实数据接入进行中**；已发布测试安装包 **v0.4.0 preview（内置缓存 ±1,024 区块，核心算法实装）** → [Releases](https://github.com/PillerBean/SlimeFinder-Android/releases/tag/v0.4.0-preview1024)。

## 与桌面版的关系

- 基于开源桌面程序 [SlimeFinder](https://github.com/PillerBean/SlimeFinder)（C++20 + Qt6，PolyForm Noncommercial 1.0.0）开发；
- 基线为桌面版 **v3.16.0.0-beta**（基岩刷怪机制大修：版本化 profile、Y<40 多层农场、模拟距离 mask、硫方怪权重、逐层三维群系）；
- 安卓版只做 **基岩版**：判定算法、群系算法、搜索算法、图案搜索、单人农场搜索、地图预览；
- 必须保留版权声明、LICENSE 中的 Required Notice、并注明来源。

## 技术栈（已确定）

| 项 | 决定 |
|---|---|
| 语言/UI | Kotlin + 传统 View/自绘 Canvas（不用 Compose）；仅浅色、全直角、无导出 |
| 系统 | minSdk 21（Android 5.0）/ targetSdk 36 / compileSdk 37 |
| 构建 | JDK 21 + AGP 9.5.3 + Gradle 9.6.0 |
| 原生 | NDK r28c + ndk-build（CMake 本机不可用，见文档）；cubiomes-bedrock 最小集 |
| ABI | arm64-v8a / armeabi-v7a / x86_64 |
| 内置缓存 | 基岩版史莱姆位图 ±65536 区块全量压缩进 APK（原始 2.0GiB，zstd 压缩率 ~0.484 → ~0.97GiB）；**区块判定与版本/种子无关，全版本通用** |
| 版本支持 | **15 个正式版版本号**（1.0 … 26.60-26.66，不含 26.20 实验版）；UI 为**无分类折叠列表**（展开即全部、仅版本号） |
| 单人农场 | v3.16 多层模型：26 层（1.18+）/ 10 层（旧版）、逐层群系过滤（旧版也过滤）、硫方怪折算、模拟距离 mask、AFK 点枚举；**可调参数：目标数量 + 模拟距离**；显示**整个农场平均效率**（权重）并按其排序；挂机点为绝对坐标 X/Y/Z |
| 发布 | GitHub Releases 分发 APK（单文件上限 2GiB） |

## 预览版下载（v0.4.0-preview1024）

- Release：<https://github.com/PillerBean/SlimeFinder-Android/releases/tag/v0.4.0-preview1024>
- APK：`SlimeFinder-Android-0.4.0-preview1024.apk`（2.37 MB，minSdk 21）
- SHA256：`a5004b8f133fb52f9629e563446af3bae41036f9704e17a55a261c7887848bd6`（同页有 `SHA256SUMS-v0.4.0-preview1024.txt`）
- 应用名 **SlimeFinder** + 史莱姆方块图标；实装农场精确 footprint/AFK 搜索、候选局部精修、图案河流/群系过滤；地图支持候选切换/边缘坐标刻度/0.8–8 缩放。
- 内置史莱姆缓存 **±1,024 区块**；全量 ±65,536 缓存包后续发布。
- 详情与已知限制见 [release notes](docs/release_notes/v0.4.0-preview1024.md)。

## 缓存启动校验（开发中，未发布）

- 启动时强制全量校验内部缓存（CRC32），未通过不能进入应用；
- 缓存档位 ±1024 / ±4096 / ±16384 可由内置 pack 构建，±65536（约 1 GiB）暂未内置、按钮灰显；
- 搜索范围档位 1024 / 4096 / 16384 / 65536，超过缓存覆盖的档位灰显并拒绝选中；
- 农场结果保留「按效率 / 按距离」两种排序。

## 开发进度与本地运行

- **P1 已完成**：Kotlin + 传统 View/自绘 Canvas 核心 UI（查找、版本折叠列表、图案编辑、进度、结果、地图、设置）；见 [P1 说明](docs/dev/P1_模拟界面.md)；
- **P2 进行中（真实数据）**：真实史莱姆位图 pack、真实图案搜索、真实单人农场多层模型（cubiomes-bedrock 群系/权重）、真实群系+史莱姆地图；开发缓存暂为 **±16,384 区块**；详见 [P2 说明](docs/dev/P2_真实数据接入.md)；
- 完整构建（生成 pack → 编译 JNI → 安装）：

```powershell
# 1) 宿主位图生成器（MSVC，复用桌面 FastMt AVX2）
powershell -ExecutionPolicy Bypass -File tools\cachegen\build_cachegen.ps1
tools\cachegen\out\cachegen.exe _env_probe\gen\bitmap_32768.raw -16384 -16384 32768
# 2) raw -> assets/slimecache.pack
python tools\cachegen\pack_from_raw.py --raw _env_probe\gen\bitmap_32768.raw --out app\src\main\assets\slimecache.pack --min-cx -16384 --min-cz -16384 --size 32768
# 3) JNI（ndk-build，ASCII 暂存）
powershell -ExecutionPolicy Bypass -File scripts\build_native.ps1
# 4) 一键启动模拟器 + 构建 + 安装
powershell -ExecutionPolicy Bypass -File scripts\run_on_emulator.ps1
```

- 仅构建 App（pack/JNI 已就绪）：`scripts\build_debug.ps1`；APK：`app/build/outputs/apk/debug/app-debug.apk`；
- 环境：JDK 21 + Gradle 9.6.0（或 `gradlew.bat`）+ Android SDK 37 / NDK r28c / AVD api36；
- **PC 输入**：所有数字输入框（种子/目标数量/范围/图案行列）点按弹出应用内数字键盘，无需模拟器输入法。

## 文档

- [开发环境决策](docs/开发环境决策.md)（含 v3.16 机制大修影响、验证记录、风险、开发阶段规划）
- [UI 排版规划](docs/UI排版规划.md)（9 张竖屏线框图 + 布局/交互规格）
- [P1 模拟界面说明](docs/dev/P1_模拟界面.md)（交互清单 + 截图 + 测试路径）
- [P2 真实数据接入](docs/dev/P2_真实数据接入.md)（已接入功能 / 构建流程 / 与桌面差异 / 待办）
- [环境探查报告](_env_probe/环境探查报告.md)

## 许可

源码公开、非商业使用。衍生自 SlimeFinder：
- 许可证：[PolyForm Noncommercial 1.0.0](LICENSE)（含 Required Notice 署名要求）
- 来源与第三方组件说明见 [NOTICE](NOTICE)
