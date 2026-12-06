# SlimeFinder-Android

SlimeFinder 史莱姆区块查找器的 **Minecraft 基岩版 · 安卓版（功能阉割版）**。

> 状态：开发环境决策已完成，**尚未开始应用编码**。当前仓库内容为环境决策文档、可行性验证用的最小工程与缓存规划脚本。

## 与桌面版的关系

- 基于开源桌面程序 [SlimeFinder](https://github.com/PillerBean/SlimeFinder)（C++20 + Qt6，PolyForm Noncommercial 1.0.0）开发；
- 安卓版只做 **基岩版**：判定算法、群系算法、搜索算法、图案搜索、单人农场搜索、地图预览；
- 必须保留版权声明、LICENSE 中的 Required Notice、并注明来源。

## 技术栈（已确定）

| 项 | 决定 |
|---|---|
| 语言/UI | Kotlin + 传统 View/自绘 Canvas（不用 Compose） |
| 系统 | minSdk 21（Android 5.0）/ targetSdk 36 / compileSdk 37 |
| 构建 | JDK 21 + AGP 9.5.3 + Gradle 9.6.0 |
| 原生 | NDK r28c + ndk-build（CMake 本机不可用，见文档）；cubiomes-bedrock 最小集 |
| ABI | arm64-v8a / armeabi-v7a / x86_64 |
| 内置缓存 | 基岩版史莱姆位图 ±65536 区块全量压缩进 APK（原始 2.0GiB，zstd 压缩率 ~0.484 → ~0.97GiB） |
| 发布 | GitHub Releases 分发 APK（单文件上限 2GiB） |

## 文档

- [开发环境决策](docs/开发环境决策.md)（含验证记录、风险、开发阶段规划）\n- [UI 排版规划](docs/UI排版规划.md)（8 张竖屏线框图 + 布局/交互规格）
- [环境探查报告](_env_probe/环境探查报告.md)

## 许可

源码公开、非商业使用。衍生自 SlimeFinder：
- 许可证：[PolyForm Noncommercial 1.0.0](LICENSE)（含 Required Notice 署名要求）
- 来源与第三方组件说明见 [NOTICE](NOTICE)
