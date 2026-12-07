# SlimeFinder-Android

SlimeFinder 史莱姆区块查找器的 **Minecraft 基岩版 · 安卓版（功能阉割版）**。

> 状态：开发环境决策已完成，**尚未开始应用编码**。当前仓库内容为环境决策文档、UI 排版规划、可行性验证用的最小工程与缓存规划脚本。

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

## 开发进度与本地运行

- **P1 已完成（模拟数据）**：Kotlin + 传统 View/自绘 Canvas 的核心 UI 与交互（查找、版本折叠列表、图案编辑、搜索进度、结果列表、地图、设置），全部搜索结果/地图内容为 Mock 数据，可在电脑模拟器上操作测试；
- 截图与测试说明：[docs/dev/P1_模拟界面.md](docs/dev/P1_模拟界面.md)；
- 一键（自动启动 AVD `api36` → 构建 → 安装 → 启动）：

```powershell
powershell -ExecutionPolicy Bypass -File scripts\run_on_emulator.ps1
```

- 仅构建：`powershell -ExecutionPolicy Bypass -File scripts\build_debug.ps1`；APK：`app/build/outputs/apk/debug/app-debug.apk`；
- 环境：JDK 21 + Gradle 9.6.0（或 `gradlew.bat`，distributionUrl 指向华为云镜像）+ Android SDK 37 / AVD api36。

## 文档

- [开发环境决策](docs/开发环境决策.md)（含 v3.16 机制大修影响、验证记录、风险、开发阶段规划）
- [UI 排版规划](docs/UI排版规划.md)（9 张竖屏线框图 + 布局/交互规格）
- [P1 模拟界面说明](docs/dev/P1_模拟界面.md)（已完成交互清单 + 截图 + 测试路径）
- [环境探查报告](_env_probe/环境探查报告.md)

## 许可

源码公开、非商业使用。衍生自 SlimeFinder：
- 许可证：[PolyForm Noncommercial 1.0.0](LICENSE)（含 Required Notice 署名要求）
- 来源与第三方组件说明见 [NOTICE](NOTICE)
