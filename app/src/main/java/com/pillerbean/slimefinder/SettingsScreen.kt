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

        // 内置缓存（P1 模拟状态）
        val cache = context.card()
        val cacheTitle = context.row()
        cacheTitle.addView(context.tv("内置缓存", 13f, C.INK, bold = true))
        val sp = View(context)
        cacheTitle.addView(sp, LinearLayout.LayoutParams(0, 1, 1f))
        cacheTitle.addView(context.badge("已就绪", C.GREEN, C.GREEN_SOFT))
        cache.addView(cacheTitle)
        val world = RealData.world
        cache.addView(context.tv(
            if (world != null)
                "范围 ±${world.radiusChunks} 区块（内置缓存）· 瓦片 512×512 · zlib · 已加载"
            else
                "内置缓存加载失败：将回退模拟数据",
            10.5f, C.INK2))
        cache.addView(context.tv(
            "JNI: cubiomes-bedrock " + (if (Native.available) "已加载" else "不可用") +
                (if (Native.available) " · " + Native.buildInfo() else ""),
            10.5f, C.INK2).apply { setPadding(0, context.dp(3), 0, 0) })
        val cacheRow = context.row()
        cacheRow.setPadding(0, context.dp(8), 0, 0)
        val recheck = context.outlineButton("重新校验") { host.toast("P1：缓存校验为模拟状态") }
        recheck.layoutParams = LinearLayout.LayoutParams(0, context.dp(34), 1f)
        val backfill = context.outlineButton("查看补算数据") { host.toast("P1：暂无补算数据") }
        backfill.layoutParams = LinearLayout.LayoutParams(0, context.dp(34), 1f).apply { marginStart = context.dp(8) }
        cacheRow.addView(recheck)
        cacheRow.addView(backfill)
        cache.addView(cacheRow)
        cache.addView(context.helper("缓存留在 APK 内，运行期按瓦片解压读取；补算瓦片存于应用内部存储。"))
        col.addView(cache, cardLayoutParams())

        // 关于
        val about = context.card()
        about.addView(context.tv("关于", 13f, C.INK, bold = true))
        about.addView(infoRow("版本", "0.4.0（内置缓存 ±1,024 测试版）"))
        about.addView(infoRow("来源", "SlimeFinder (PillerBean)"))
        about.addView(infoRow("许可证", "PolyForm Noncommercial 1.0.0"))
        about.addView(infoRow("版本支持", "15 个正式版版本号（1.0–26.66）"))
        about.addView(infoRow("机制基线", "v3.16 多层农场（26/10 层）"))
        about.addView(infoRow("仓库", "github.com/PillerBean/SlimeFinder-Android"))
        col.addView(about, cardLayoutParams())

        // 维护
        val maint = context.card()
        maint.addView(context.tv("维护", 13f, C.INK, bold = true))
        val clear = context.outlineButton("清除补算数据") { host.toast("P1：暂无补算数据") }
        clear.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, context.dp(34)).apply { topMargin = context.dp(8) }
        maint.addView(clear)
        col.addView(maint, cardLayoutParams())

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
