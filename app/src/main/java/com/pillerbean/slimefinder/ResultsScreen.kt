package com.pillerbean.slimefinder

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

class ResultsScreen(
    context: Context,
    private val state: AppState,
    private val host: Host
) : LinearLayout(context) {

    init {
        buildUi()
    }

    private fun buildUi() {
        removeAllViews()
        orientation = VERTICAL
        setBackgroundColor(C.BG)

        val back = context.iconButton("‹") { host.showSearch() }
        val isFarm = state.lastSearchWasFarm
        val subtitle = if (isFarm) "单人农场" else "图案搜索"
        addView(context.appBar("搜索结果", subtitle, left = back))

        val (scroll, col) = context.scrollColumn()
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val count = if (isFarm) state.farmResults.size else state.patternResults.size
        val farmSorted = if (isFarm && state.farmSortByDistance)
            state.farmResults.withIndex().sortedBy { it.value.distance }
        else state.farmResults.withIndex()
        val summary = context.card()
        val sumRow = context.row()
        sumRow.addView(context.tv(
            if (isFarm) "共 $count 个候选（目标数量 ${state.farmTarget}）· " +
                (if (state.farmSortByDistance) "按距离排序" else "按平均效率排序")
            else "共 $count 个窗口 · 按距离排序",
            11f, C.INK))
        val sp = View(context)
        sumRow.addView(sp, LinearLayout.LayoutParams(0, 1, 1f))
        if (isFarm) {
            val byEff = context.chip("按效率")
            setChipSelected(byEff, !state.farmSortByDistance)
            byEff.setOnClickListener {
                if (state.farmSortByDistance) {
                    state.farmSortByDistance = false
                    buildUi()
                }
            }
            sumRow.addView(byEff)
            val byDist = context.chip("按距离")
            setChipSelected(byDist, state.farmSortByDistance)
            byDist.setOnClickListener {
                if (!state.farmSortByDistance) {
                    state.farmSortByDistance = true
                    buildUi()
                }
            }
            sumRow.addView(byDist)
        }
        summary.addView(sumRow)
        summary.addView(context.helper(
            if (isFarm) "整个农场平均效率 = ${BedrockMechanics.architectureName(state.versionIndex)}（${BedrockMechanics.layersTotal(state.versionIndex)} 层）加权有效面积的平均值；挂机坐标为源码口径 X/Y/Z"
            else "窗口坐标均为区块坐标；“距起点”以搜索页起始点 (${state.startChunkX}, ${state.startChunkZ}) 为参考"))
        if (state.lastSearchMs > 0) {
            val sec = state.lastSearchMs / 1000.0
            val speed = state.lastSearchSpeed
            val speedText = when {
                speed >= 1_000_000 -> String.format("%.2fM/s", speed / 1_000_000)
                speed >= 1000 -> String.format("%.1fk/s", speed / 1000)
                else -> String.format("%.0f/s", speed)
            }
            val scannedText = when {
                state.lastSearchScanned >= 1_000_000 -> String.format("%.2fM", state.lastSearchScanned / 1_000_000.0)
                state.lastSearchScanned >= 1000 -> String.format("%.1fk", state.lastSearchScanned / 1000.0)
                else -> state.lastSearchScanned.toString()
            }
            summary.addView(context.tv(
                "搜索用时 " + String.format("%.2f", sec) + " 秒 · 平均速度 " + speedText +
                    " · 已扫描 " + scannedText,
                9.5f, C.GREEN))
        }
        col.addView(summary, cardLayoutParams())

        val animRows = ArrayList<View>()
        if (count == 0) {
            val empty = context.card()
            empty.addView(context.tv("没有找到结果", 13f, C.INK, bold = true))
            empty.addView(context.helper("可以尝试扩大搜索范围、降低目标数量，或更换版本/模拟距离后重试。"))
            col.addView(empty, cardLayoutParams())
        } else if (isFarm) {
            farmSorted.forEach { item ->
                val row = farmRow(context, item.index, item.value)
                animRows.add(row)
                col.addView(row, cardLayoutParams())
            }
        } else {
            state.patternResults.forEachIndexed { i, p ->
                val row = patternRow(context, i, p)
                animRows.add(row)
                col.addView(row, cardLayoutParams())
            }
        }
        if (animRows.isNotEmpty()) {
            col.post {
                animRows.forEachIndexed { i, v ->
                    if (i < 12) {
                        v.fadeSlideIn(dyPx = context.dp(12), duration = 180, delay = (i * 22).toLong())
                    }
                }
            }
        }
        col.addView(context.helper("老版本提示：1.11.1–1.11.2、1.12–1.16.0 存在史莱姆不刷/异常问题；26.20 为实验版（当前列表不含）。"))
        col.addView(context.endHint())

        if (count > 0) {
            val footer = LinearLayout(context)
            footer.orientation = VERTICAL
            footer.setBackgroundColor(C.BG)
            footer.setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
            val map = context.primaryButton("在地图上查看") {
                if (isFarm) host.showFarmOnMap(0) else host.showPatternOnMap(0)
            }
            footer.addView(map)
            addView(footer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun farmRow(context: Context, index: Int, c: FarmCandidate): LinearLayout {
        val card = context.card()
        card.isClickable = true
        card.setOnClickListener { host.showFarmOnMap(index) }
        val row = context.row()
        val badge = context.tv((index + 1).toString(), 10f, C.GREEN, bold = true)
        badge.gravity = Gravity.CENTER
        badge.background = squareBg(C.GREEN_SOFT, C.GREEN_SOFT)
        badge.layoutParams = LinearLayout.LayoutParams(context.dp(22), context.dp(22))
        row.addView(badge)
        val text = LinearLayout(context)
        text.orientation = VERTICAL
        text.setPadding(context.dp(8), 0, 0, 0)
        text.addView(context.tv("农场平均效率 ${c.averageEfficiency} · 有效层 ${c.validLayers}/${c.layersTotal} · 硫黄层 ${c.sulfurLayers}",
            11.5f, C.INK, bold = true))
        text.addView(context.tv("建议挂机坐标 ${c.afkX} / ${c.afkY} / ${c.afkZ} · 农场中心 (${c.farmCenterChunkX}, ${c.farmCenterChunkZ}) · 距起点 ${c.distance} 区块 · 模拟距离 ${state.simDistance}",
            9.5f, C.INK2))
        row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val go = context.outlineButton("地图") { host.showFarmOnMap(index) }
        go.layoutParams = LinearLayout.LayoutParams(context.dp(48), context.dp(28))
        row.addView(go)
        card.addView(row)
        return card
    }

    private fun patternRow(context: Context, index: Int, p: PatternWindow): LinearLayout {
        val card = context.card()
        card.isClickable = true
        card.setOnClickListener { host.showPatternOnMap(index) }
        val row = context.row()
        val badge = context.tv((index + 1).toString(), 10f, C.GREEN, bold = true)
        badge.gravity = Gravity.CENTER
        badge.background = squareBg(C.GREEN_SOFT, C.GREEN_SOFT)
        badge.layoutParams = LinearLayout.LayoutParams(context.dp(22), context.dp(22))
        row.addView(badge)
        val text = LinearLayout(context)
        text.orientation = VERTICAL
        text.setPadding(context.dp(8), 0, 0, 0)
        text.addView(context.tv("窗口 (${p.minChunkX}, ${p.minChunkZ}) ~ (${p.maxChunkX}, ${p.maxChunkZ})", 11.5f, C.INK, bold = true))
        text.addView(context.tv("距起点 ${p.distance} 区块 · 覆盖 ${p.coveragePercent}% · 中心区块 (${p.centerBlockX / 16}, ${p.centerBlockZ / 16})",
            9.5f, C.INK2))
        row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val go = context.outlineButton("地图") { host.showPatternOnMap(index) }
        go.layoutParams = LinearLayout.LayoutParams(context.dp(48), context.dp(28))
        row.addView(go)
        card.addView(row)
        return card
    }

    private fun squareBg(color: Int, stroke: Int) = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        cornerRadius = 0f
        setColor(color)
        setStroke(1, stroke)
    }
}
