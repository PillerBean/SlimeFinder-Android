# SlimeFinder-Android 史莱姆区块查找器（安卓版）

[![release](https://img.shields.io/github/v/release/PillerBean/SlimeFinder-Android?include_prereleases&label=release&color=blue)](https://github.com/PillerBean/SlimeFinder-Android/releases)
[![downloads](https://img.shields.io/github/downloads/PillerBean/SlimeFinder-Android/total?label=downloads)](https://github.com/PillerBean/SlimeFinder-Android/releases)
[![license](https://img.shields.io/github/license/PillerBean/SlimeFinder-Android?label=license)](LICENSE)
[![platform](https://img.shields.io/badge/platform-Android%205.0%20%E2%80%93%2016-informational)](https://github.com/PillerBean/SlimeFinder-Android/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.x-7F52FF)](https://github.com/PillerBean/SlimeFinder-Android)
[![native](https://img.shields.io/badge/native-C%2B%2B%20%2F%20cubiomes--bedrock-00599C)](https://github.com/FragrantResult186/cubiomes-bedrock)

**在手机上查基岩版史莱姆区块、匹配图案、规划单人农场、看群系与史莱姆地图。**  
SlimeFinder 桌面版的 **Minecraft 基岩版 · 安卓移植版**（仅基岩版，功能相对桌面版精简），
与桌面版 v3.18.3/v3.19 的基岩刷怪机制对齐：**棋盘多层式 16/10 层农场、逐层三维群系、模拟距离 mask、硫方怪竞争、平均效率排序**。

[下载](#下载) · [功能](#功能) · [系统要求](#系统要求) · [常见问题](#常见问题) · [问题反馈](https://github.com/PillerBean/SlimeFinder-Android/issues)

| 搜索 | 结果 | 地图 |
|---|---|---|
| ![搜索页](docs/dev/p1/01_search_pattern.png) | ![农场结果](docs/dev/p1/05_results_farm.png) | ![农场地图](docs/dev/p1/06_map_farm.png) |

## 为什么选择 SlimeFinder-Android

- **🧱 只做基岩版，机制对齐桌面 v3.18.3/v3.19**  
  不多套 Java 版逻辑；16/10 层棋盘多层式农场、三维群系过滤器、模拟距离 mask 与硫方怪权重都按基岩版正式版机制实现。
- **⚡ 手机上也能跑大范围**  
  史莱姆判定用预计算位图缓存（与种子/版本无关，全版本通用），图案/农场搜索在后台线程执行；缓存可按档位构建到本地。
- **🗺️ 结果直接能看**  
  结果列表 + 群系/史莱姆地图预览、候选切换、双层激活环、挂机点坐标，不用再开别的工具。
- **🛡️ 启动强制校验**  
  每次启动全量校验缓存 CRC32，未通过前不能使用；缓存可重建/修补，避免“看起来能搜但数据是坏的”。
- **📦 缓存档位可选**  
  ±1024/±4096 内置即时构建；±16384/±65536 设备本地生成，构建后解锁更大搜索范围。
- **🔄 仅 GitHub 更新**  
  只从本仓库 GitHub Releases 检查更新，下载 APK 后 SHA256 校验并覆盖安装。

## 基岩版机制基线（v3.18.3 棋盘多层式）

- **棋盘多层式农场（1.18+）**：平台层 Y=-64~-4 共 **16 层**（4 格层高/3 格空气）；传送门在平台上方 1 格（Y=-63~-3），世界 `(x+z)` 偶数处铺单格门、奇数为刷怪面；最高门 Y=-3（≤Y0，避免 Y>0 的门随机刷僵尸猪灵）；
- **旧版多层农场（1.18 前）**：保留 10 层（Y 0~36，门 Y 1~37）；
- **最佳挂机点**：固定农场 footprint 下枚举 AFK 点，计算内半径 24 格禁刷球、外半径 44/128 格刷怪球壳与**模拟区块 taxicab mask** 的交集；
- **逐层三维群系**：`river` / 蘑菇岛 / 深暗等不可刷层排除，`frozen_river` 按正式版数据保留；
- **硫黄洞穴竞争**：正式版 26.30+ 按史莱姆/硫方怪权重折算（P=0.4）；
- **平均效率排序**：使用全部 16/10 层加权有效面积的平均值，而非单层最佳高度；AFK 点按最终层集重新搜索。

## 功能

### 查找与验证

- **基岩版史莱姆区块判定**：位图缓存，判定结果与参考实现逐坐标一致；
- **图案搜索**：三色图案（必须史莱姆/必须非史莱姆/任意），支持旋转匹配与方向锁定；引擎含旋转变体去重、64 位字级并行匹配、锚点行并行与有界 Top-N（Host 对拍：`gradle patternEngineHostTest`）；
- **河流/不可刷群系过滤**：结果窗口中心在 Y=38 按 Bedrock 群系权重剔除 river 与 0 权重群系（frozen_river 保留）；
- **搜索范围档位**：1024 / 4096 / 16384 / 65536 / 自定义（区块半径），起始点 X/Z 仅作结果“距起点”参考；
- **进度与速度**：三阶段进度条 + 已扫描/实时速度/已找到/用时，结果页保留平均速度统计。

### 单人农场

- **桌面质量档复现**：方形窗口预筛（15×15、覆盖率≥20%、最多 4000 种子）→ 逐区块 1 格内核精修 → 前 8 名 3×3 区块抛光 → 分层平均效率；候选并行分析（结果不变，±16384 基准约 4.5s）；
- **棋盘多层式模型**：固定 footprint 逐区块 8×8 采样实际环带面积、逐层群系/权重、AFK 粗细搜索（1.18+ 16 层、旧版 10 层）；
- **候选生成**：AfkPlanner 风格区块级卷积粗扫 + 1 格局部精修；大范围自动退化为有界内存网格粗扫；
- **可调参数**：目标数量、模拟距离；
- **结果**：整个农场平均效率、有效层/硫黄层、绝对挂机坐标 X/Y/Z；支持按效率 / 按距离排序。

### 地图、缓存与体验

- 群系 + 史莱姆区块地图，双分辨率瓦片（1:1 / 1:4），候选切换、双层激活环、环带内史莱姆高亮；
- 地图边缘 X/Z 坐标刻度，缩放 0.8–8 px/方块，拖动/点击交互；
- 启动缓存门禁与缓存管理，支持 ±1024/±4096 内置包与 ±16384/±65536 本地生成；
- “关于”内 GitHub 链接、应用内检查更新；
- 仅浅色主题、全直角 UI、简体中文；无导出/分享（按产品约束）。

## 下载

| 渠道 | 说明 |
|---|---|
| **最新测试版（Latest）** | <https://github.com/PillerBean/SlimeFinder-Android/releases/latest> |
| **全部版本 / 历史版本** | <https://github.com/PillerBean/SlimeFinder-Android/releases>（带 `Pre-release` 标记的是测试版） |

- 当前版本：**v0.5.4**（测试版，`versionCode 10`）；
- 文件：`SlimeFinder-Android-0.5.4-preview4096.apk`，约 **6.9 MB**；
- SHA256：`e18db25a3c5ecc834aec2f44a09af98c89753280c58ba12b28fa38f38d12d488`（同页 `SHA256SUMS-v0.5.4-preview4096.txt` 可校验）；
- 分发方式：仅 GitHub Releases，无 Google Play/其他商店版本。

## 快速开始

1. 从 Releases 下载 APK 并安装（首次需允许“安装未知应用”）；
2. 首次启动进入“缓存准备”页：选择缓存档位并构建（推荐 **±4096**，内置包，秒级完成；也可选 ±16384/±65536 本地生成）；
3. 进入查找页：输入/随机 64 位种子、选择游戏版本、搜索范围与起始点，选择“图案搜索”或“单人农场”；
4. 点“开始搜索”，查看三阶段进度、已扫描量与实时速度；
5. 在结果页切换按效率/按距离排序，点某行或“地图”查看群系/史莱姆地图与候选环；
6. 设置 → 关于可打开 GitHub 链接或“检查版本”。

## 系统要求

### 安卓系统支持范围

| 项目 | 支持范围 |
|---|---|
| **Android 版本** | **Android 5.0（API 21）～ Android 16（API 36）** |
| **minSdk / targetSdk / compileSdk** | **21 / 36 / 37** |
| **实际验证** | **API 36 模拟器（x86_64）**；API 21/24 可安装但未做完整回归测试 |
| **建议系统** | **Android 8.0（API 26）及以上**（性能/存储与未知来源安装流程更完整） |
| **CPU ABI** | **arm64-v8a、armeabi-v7a、x86_64**（不包含 32 位 x86） |
| **屏幕** | 竖屏手机/平板 |
| **存储** | APK ≈6.9 MB；构建 ±1024/±4096 缓存约 0.3/4.5 MB；本地生成 ±16384 约 70 MB、±65536 约 1.1 GB |
| **内存** | 建议 2 GB 及以上（生成 ±65536 需较长时间与更大存储） |
| **网络** | **仅“检查版本/下载更新”时访问 GitHub**；其余功能完全离线 |

> 说明：Android 16（API 36）为当前 targetSdk 的验证基线；更高版本（API >36）未测试，但通常可安装运行。
> API 21–25 的 UI 与安装器行为未完整回归，若遇到问题请在 Issues 反馈设备与系统版本。

## 缓存与存储

- **启动强制校验**：每次进入应用前全量校验内部缓存 pack（魔数/版本/索引/逐瓦片 CRC32），失败则停留在缓存准备页；
- **内置缓存包**：±1024、±4096（APK assets，复制到内部存储后校验启用）；
- **本地生成**：±16384（约 5–10 分钟 / 70 MB）、±65536（约 1.5–2.5 小时 / 1.1 GB），生成前确认并保持屏幕常亮；
- **单档位存储**：同一时间只保留一个档位缓存；切换档位需重新构建；
- 设备端生成使用 native MT19937 位图生成器，输出 pack 与宿主生成器格式一致。

## 更新方式

- 仅检查 **GitHub Releases**（不访问第三方更新源）；
- 有新版本时显示版本号并下载 APK，按 Release 提供的 `SHA256SUMS` 校验；
- 安装为**同签名覆盖安装**（原地升级，保留缓存/设置）；首次需允许“安装未知应用”。

## 隐私与网络

- 默认离线；不登录、不含广告、不做匿名统计；
- 仅“检查版本”访问 GitHub API、下载更新时访问 GitHub Releases；
- 需要的权限：`INTERNET`（检查/下载更新）、`REQUEST_INSTALL_PACKAGES`（安装更新）。

## 常见问题

- **为什么启动先让我构建缓存？** 缓存必须完整才能保证判定正确；首次构建后以后启动只做 CRC 校验。
- **±16384/±65536 为什么灰/要等很久？** 这两个档位不在 APK 内，由设备本地生成；耗时为模拟器实测，真机可能不同；存储不足会灰显。
- **搜索范围档位灰了？** 当前缓存覆盖不足；先在启动缓存页或设置 → 缓存管理构建对应档位。
- **安装更新失败？** 确认允许“安装未知应用”，且下载完成后 SHA256 校验通过；签名一致才能覆盖安装。
- **检查版本失败？** 需要网络访问 GitHub；可稍后重试或手动从 Releases 下载。
- **老版本史莱姆不刷？** 1.11.1–1.11.2、1.12–1.16.0 存在史莱姆不刷/异常问题，应用内版本列表有提示。

## 已知限制

- 仅支持 **Minecraft 基岩版**；Java 版、多人农场、GPU/OpenCL、缓存导入导出等不包含；
- 图案搜索在 16384/65536 超大范围仍为逐区块扫描，速度较慢（后续位并行优化）；
- 单人农场已移植桌面质量档：方形预筛种子表 → 逐区块 1 格内核精修 → 前 8 名 3×3 抛光；Bedrock 分层目标下按源码跳过 k3 上界复核（桌面同款）；
- 地图群系为批量采样近似，缩放极高时精度受采样格限制；
- 旧版群系由 cubiomes-bedrock 生成，可能与正式游戏存在版本差异；
- 仅浅色主题、简体中文、全直角 UI；无导出/分享功能。

## 从源码构建

环境：Windows、JDK 21、Android SDK（compileSdk 37）、NDK r28c、Gradle 9.6.0；仓库已带 Gradle wrapper。

```powershell
# 1) 生成 APK 内置缓存包（可选；release 默认只打包 assets 中的 ±1024/±4096，
#    build_tier_packs.ps1 会同时生成 ±16384，若不需要请在打包前移除对应 assets）
powershell -ExecutionPolicy Bypass -File tools\cachegen\build_cachegen.ps1
powershell -ExecutionPolicy Bypass -File tools\cachegen\build_tier_packs.ps1

# 2) 编译 native（ndk-build，ASCII 暂存路径）
powershell -ExecutionPolicy Bypass -File scripts\build_native.ps1

# 3) 调试构建 / 安装到模拟器
powershell -ExecutionPolicy Bypass -File scripts\build_debug.ps1
powershell -ExecutionPolicy Bypass -File scripts\run_on_emulator.ps1

# 4) Release 签名构建（需要 keystore.properties，未包含在仓库）
$env:JAVA_HOME = 'C:\Program Files\Microsoft\jdk-21.0.11.10-hotspot'
gradle assembleRelease
```

更多开发说明：[开发环境决策](docs/开发环境决策.md)、[UI 排版规划](docs/UI排版规划.md)、[P2 真实数据接入](docs/dev/P2_真实数据接入.md)。

## 版本与发布规则

- 版本号以 `app/build.gradle` 的 `versionName` / `versionCode` 为唯一来源（当前 `0.5.4` / `10`）；
- 发布使用 GitHub Releases，素材为 `SlimeFinder-Android-<version>.apk` + `SHA256SUMS-<version>.txt`；
- 测试版 tag 形如 `v0.5.4-preview4096`；正式版由发布者手动控制 Latest；
- 每次发版同步更新 [release notes](docs/release_notes/) 与本 README 下载信息。

## 许可与来源

本项目**源码公开、非商业使用**：

- 许可证：[PolyForm Noncommercial 1.0.0](LICENSE)（含 Required Notice 署名要求）；
- 任何复制、再分发或修改版必须保留版权声明与 Required Notice，并注明来源：
  **SlimeFinder — <https://github.com/PillerBean/SlimeFinder>**；
- 商业使用（含付费产品或服务、商业运营）需作者另行书面授权；
- 上游桌面版：[SlimeFinder](https://github.com/PillerBean/SlimeFinder)（C++20 + Qt6，PolyForm Noncommercial 1.0.0）；
- 第三方组件：cubiomes / cubiomes-bedrock（MIT）；详见 [NOTICE](NOTICE)；
- 本项目不包含 Minecraft 游戏素材；相关算法用于实现互操作性。

## 文档

- [P2 真实数据接入（算法/缓存/进度）](docs/dev/P2_真实数据接入.md)
- [UI 排版规划](docs/UI排版规划.md)
- [开发环境决策](docs/开发环境决策.md)
- [历史 Release Notes](docs/release_notes/)
- [基岩版机制研究笔记（桌面仓库）](https://github.com/PillerBean/SlimeFinder/blob/main/docs/research/bedrock_slime_mechanism_history.md)

## 作者与反馈

- 作者：PillerBean
- 项目主页：<https://github.com/PillerBean/SlimeFinder-Android>
- 问题反馈 / 功能建议：<https://github.com/PillerBean/SlimeFinder-Android/issues>
- B 站主页：<https://space.bilibili.com/1413251461>
