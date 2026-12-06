# _env_probe（环境验证工程，未含应用代码）

本目录是开发环境决策期的验证产物，**不是正式应用工程**，可在正式开发后删除。

| 目录/文件 | 用途 |
|---|---|
| `android-smoke/` | 最小 Java/Kotlin Android 工程：验证 AGP 9.5.3 + Gradle 9.6.0 + minSdk 21 + Kotlin 构建与模拟器运行 |
| `native-smoke/` | 原生 JNI 冒烟工程：cubiomes-bedrock 最小集 + 基岩版史莱姆判定；验证 NDK ndk-build 编译、16KB 对齐、API21/24/36 运行、与桌面参考对拍 |
| `cache_probe/slime_bitmap_probe.py` | numpy 版基岩版史莱姆位图生成/对拍/压缩率测试脚本（得出 zstd-19 压缩率 ~0.484） |
| `api21_screen.png` | Android 5.0.2 模拟器运行原生冒烟 APK 的截图 |
| `环境探查报告.md` | 初始环境探查报告 |

## 重新构建 native-smoke

原生库不入库（`.gitignore` 排除 `jniLibs/**/*.so`），需要先编译：

```powershell
# 1) 复制 cpp 到 ASCII 暂存目录（ndk-build 不能处理中文路径）
$stage = "$env:LOCALAPPDATA\SlimeFinderBuild\native"
Remove-Item $stage -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "$stage\jni" | Out-Null
Copy-Item "app/src/main/cpp/*" "$stage\jni\" -Recurse -Force

# 2) ndk-build（Application.mk 指定 3 ABI）
& "D:\SDK\ndk\28.2.13676358\ndk-build.cmd" -C "$stage\jni" -j 8

# 3) 复制 .so 到 jniLibs
Copy-Item "$stage\libs" "app/src/main/jniLibs" -Recurse -Force
```

然后 `gradle :app:assembleDebug`（Gradle 9.6.0）。本机 CMake 配置阶段会崩溃（见主文档 §4.4），因此原生构建统一走 ndk-build。

## 构建 android-smoke

`gradle -p android-smoke :app:assembleDebug`（需 local.properties 指向 `D:\SDK`，已在仓库中注释说明）。
