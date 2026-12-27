package com.pillerbean.slimefinder

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

class SettingsScreen(
    context: Context,
    private val state: AppState,
    private val host: Host
) : LinearLayout(context) {

    private lateinit var updateStatus: TextView
    private lateinit var updateAction: TextView
    private var updateBusy = false
    private var latestRelease: UpdateChecker.Release? = null

    companion object {
        private const val REPO_URL = "https://github.com/PillerBean/SlimeFinder-Android"
        private const val RELEASES_URL = "https://github.com/PillerBean/SlimeFinder-Android/releases"
        private const val LICENSE_URL = "https://github.com/PillerBean/SlimeFinder-Android/blob/main/LICENSE"
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(C.BG)
        addView(context.appBar("设置"))

        val (scroll, col) = context.scrollColumn()
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // 缓存（启动强制校验；可构建档位）
        val cache = context.card()
        val cacheTitle = context.row()
        cacheTitle.addView(context.tv("史莱姆缓存", 13f, C.INK, bold = true))
        val sp = View(context)
        cacheTitle.addView(sp, LinearLayout.LayoutParams(0, 1, 1f))
        val world = RealData.world
        if (world != null) {
            cacheTitle.addView(context.badge("已校验", C.GREEN, C.GREEN_SOFT))
        } else {
            cacheTitle.addView(context.badge("未就绪", 0xFFB3261E.toInt(), 0xFFF6DEDC.toInt()))
        }
        cache.addView(cacheTitle)
        cache.addView(context.tv(
            if (world != null)
                "当前档位 ±${world.radiusChunks} 区块 · 启动时做全量 CRC 校验 · 同一时间只保留一个档位缓存"
            else
                "缓存未就绪：请返回启动缓存页构建/修补后再使用",
            10.5f, C.INK2))
        cache.addView(context.tv(
            "JNI: cubiomes-bedrock " + (if (Native.available) "已加载" else "不可用") +
                (if (Native.available) " · " + Native.buildInfo() else ""),
            10.5f, C.INK2).apply { setPadding(0, context.dp(3), 0, 0) })
        val cacheRow = context.row()
        cacheRow.setPadding(0, context.dp(8), 0, 0)
        val manage = context.outlineButton("缓存管理 / 构建档位") { host.openCacheManager() }
        manage.layoutParams = LinearLayout.LayoutParams(0, context.dp(36), 1f)
        cacheRow.addView(manage)
        cache.addView(cacheRow)
        cache.addView(context.helper("可在缓存管理中构建 ±1024 / ±4096 / ±16384 档位；±65536 缓存包约 1 GiB，当前版本未内置（灰显）。"))
        col.addView(cache, cardLayoutParams())

        // 关于
        val about = context.card()
        about.addView(context.tv("关于", 13f, C.INK, bold = true))
        val currentVersion = UpdateChecker.currentVersion(context)
        about.addView(infoRow("版本", "v$currentVersion（缓存构建测试版）"))

        val updateRow = context.row()
        updateRow.setPadding(0, context.dp(7), 0, 0)
        updateStatus = context.tv("仅从 GitHub Releases 检查更新", 9f, C.INK3)
        updateStatus.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        updateRow.addView(updateStatus)
        updateAction = context.outlineButton("检查版本") { onCheckUpdateClicked() }
        updateAction.layoutParams = LinearLayout.LayoutParams(context.dp(96), context.dp(32))
        updateRow.addView(updateAction)
        about.addView(updateRow)
        about.addView(context.helper("下载安装会覆盖当前版本（同一签名原地升级，保留本地缓存与设置）；只访问 GitHub 源。"))

        about.addView(infoRow("来源", "SlimeFinder (PillerBean) ↗", REPO_URL))
        about.addView(infoRow("许可证", "PolyForm Noncommercial 1.0.0 ↗", LICENSE_URL))
        about.addView(infoRow("版本支持", "15 个正式版版本号（1.0–26.66）", RELEASES_URL))
        about.addView(infoRow("机制基线", "v3.18.3 棋盘多层式（16/10 层）", REPO_URL + "/blob/main/docs/dev/P2_真实数据接入.md"))
        about.addView(infoRow("仓库", "github.com/PillerBean/SlimeFinder-Android ↗", REPO_URL))
        about.addView(infoRow("Releases", "GitHub 发布页 ↗", RELEASES_URL))
        col.addView(about, cardLayoutParams())

        col.addView(context.endHint())
        val footer = context.tv("源码公开 · 非商业使用 · 无导出功能 · 群系数据 cubiomes-bedrock (MIT)", 9f, C.INK3)
        footer.setPadding(0, context.dp(6), 0, context.dp(10))
        col.addView(footer)
    }

    private fun infoRow(key: String, value: String, url: String? = null): LinearLayout {
        val row = context.row()
        row.setPadding(0, context.dp(4), 0, 0)
        row.addView(context.tv(key, 10.5f, C.INK2).apply {
            layoutParams = LinearLayout.LayoutParams(context.dp(70), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        row.addView(context.tv(value, 11f, if (url != null) C.GREEN else C.INK))
        if (url != null) {
            row.isClickable = true
            row.setOnClickListener { openUrl(url) }
        }
        return row
    }

    private fun openUrl(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (t: Throwable) {
            host.toast("无法打开链接（未安装浏览器）")
        }
    }

    private fun onCheckUpdateClicked() {
        if (updateBusy) return
        val newer = latestRelease?.let {
            UpdateChecker.compareVersions(it.version, UpdateChecker.currentVersion(context)) > 0
        } == true
        if (newer) {
            downloadAndInstall()
            return
        }
        updateBusy = true
        updateAction.isEnabled = false
        updateAction.alpha = 0.5f
        updateAction.text = "检查中…"
        updateStatus.text = "正在连接 GitHub Releases…"
        Thread {
            val res = UpdateChecker.check()
            post {
                updateBusy = false
                updateAction.isEnabled = true
                updateAction.alpha = 1f
                if (!res.ok || res.release == null) {
                    latestRelease = null
                    updateStatus.text = "检查失败：" + res.error + "（仅 GitHub 源）"
                    updateAction.text = "重试"
                    return@post
                }
                val rel = res.release
                latestRelease = rel
                val cur = UpdateChecker.currentVersion(context)
                if (UpdateChecker.compareVersions(rel.version, cur) > 0) {
                    updateStatus.text = "发现新版本 v${rel.version}（当前 v$cur）"
                    updateAction.text = "下载并安装"
                } else {
                    updateStatus.text = "已是最新版本（GitHub 最新 v${rel.version}，当前 v$cur）"
                    updateAction.text = "重新检查"
                }
            }
        }.start()
    }

    private fun downloadAndInstall() {
        val rel = latestRelease ?: return
        if (updateBusy) return
        updateBusy = true
        updateAction.isEnabled = false
        updateAction.alpha = 0.5f
        updateAction.text = "下载中…"
        updateStatus.text = "正在下载 ${rel.apkName}…"
        Thread {
            val result = UpdateChecker.download(context, rel) { p ->
                post { updateStatus.text = "下载中 $p% · ${rel.apkName}" }
            }
            val err = result.exceptionOrNull()
            post {
                updateBusy = false
                updateAction.isEnabled = true
                updateAction.alpha = 1f
                if (err != null) {
                    updateStatus.text = "下载失败：" + (err.message ?: "未知错误")
                    updateAction.text = "重试下载"
                    return@post
                }
                updateStatus.text = "下载完成" + (if (rel.sha256 != null) "（SHA256 校验通过）" else "") +
                    "，正在打开安装器…"
                updateAction.text = "重新检查"
                if (!UpdateChecker.install(context)) {
                    updateStatus.text = "请允许本应用安装未知来源应用后，再次点击下载并安装"
                }
            }
        }.start()
    }

}
