package com.pillerbean.slimefinder

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

class SettingsScreen(
    context: Context,
    private val state: AppState,
    private val host: Host
) : LinearLayout(context) {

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
        about.addView(infoRow("版本", "0.4.0（缓存构建测试版）"))
        about.addView(infoRow("来源", "SlimeFinder (PillerBean)"))
        about.addView(infoRow("许可证", "PolyForm Noncommercial 1.0.0"))
        about.addView(infoRow("版本支持", "15 个正式版版本号（1.0–26.66）"))
        about.addView(infoRow("机制基线", "v3.16 多层农场（26/10 层）"))
        about.addView(infoRow("仓库", "github.com/PillerBean/SlimeFinder-Android"))
        col.addView(about, cardLayoutParams())

        col.addView(context.endHint())
        val footer = context.tv("源码公开 · 非商业使用 · 无导出功能 · 群系数据 cubiomes-bedrock (MIT)", 9f, C.INK3)
        footer.setPadding(0, context.dp(6), 0, context.dp(10))
        col.addView(footer)
    }

    private fun infoRow(key: String, value: String): LinearLayout {
        val row = context.row()
        row.setPadding(0, context.dp(4), 0, 0)
        row.addView(context.tv(key, 10.5f, C.INK2).apply {
            layoutParams = LinearLayout.LayoutParams(context.dp(70), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        row.addView(context.tv(value, 11f, C.INK))
        return row
    }

}
