package com.pillerbean.slimefinder

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min

/** 图案缩略预览（4x4）。 */
class PatternMiniView(context: Context) : View(context) {
    var cells: Array<IntArray> = Array(4) { IntArray(4) { 0 } }
        set(value) { field = value; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.LINE; strokeWidth = 1f }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(context.dp(64), context.dp(64))
    }

    override fun onDraw(canvas: Canvas) {
        val n = 4
        val cw = width / n.toFloat()
        val ch = height / n.toFloat()
        for (r in 0 until n) for (c in 0 until n) {
            val v = if (r < cells.size && c < cells[r].size) cells[r][c] else 0
            paint.color = when (v) {
                2 -> C.SLIME
                1 -> C.WHITE
                else -> 0xFFC9D3C9.toInt()
            }
            canvas.drawRect(c * cw, r * ch, (c + 1) * cw, (r + 1) * ch, paint)
        }
        for (i in 0..n) {
            canvas.drawLine(0f, i * ch, width.toFloat(), i * ch, line)
            canvas.drawLine(i * cw, 0f, i * cw, height.toFloat(), line)
        }
    }
}

class SearchScreen(
    context: Context,
    private val state: AppState,
    private val host: Host
) : LinearLayout(context) {

    private lateinit var seedInput: EditText
    private lateinit var versionValue: TextView
    private lateinit var versionList: LinearLayout
    private lateinit var versionNote: TextView
    private var versionExpanded = false
    private var modeParamsContainer: LinearLayout

    private lateinit var patternContainer: LinearLayout
    private lateinit var farmContainer: LinearLayout
    private lateinit var preview: PatternMiniView
    private lateinit var patternTargetInput: EditText
    private lateinit var farmTargetInput: EditText
    private lateinit var startXInput: EditText
    private lateinit var startZInput: EditText
    private var simDistance = state.simDistance
    private var rangeRadius = state.patternRange

    init {
        orientation = VERTICAL
        setBackgroundColor(C.BG)

        addView(context.appBar("查找", "基岩版",
            right = context.iconButton("?") { host.toast("P1 模拟界面：真实算法接入后此处为帮助") }))

        val (scroll, col) = context.scrollColumn()
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // 世界种子
        val seedCard = context.card()
        val titleRow = context.row()
        titleRow.addView(context.tv("世界种子", 13f, C.INK, bold = true))
        val sp = View(context)
        titleRow.addView(sp, LinearLayout.LayoutParams(0, 1, 1f))
        titleRow.addView(context.badge("64 位整数", C.INK2))
        seedCard.addView(titleRow)
        val seedRow = context.row()
        seedRow.setPadding(0, context.dp(7), 0, 0)
        seedInput = context.editText("输入基岩版世界种子", state.seed, numeric = true)
        seedRow.addView(seedInput)
        val randomBtn = context.outlineButton("随机") {
            // 使用安全随机数：每次点击产生独立 64 位种子（避免原来按秒变化、连续点重复）
            val v = java.security.SecureRandom().nextLong() and Long.MAX_VALUE
            seedInput.setText(v.toString())
        }
        randomBtn.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, context.dp(34)).apply { marginStart = context.dp(8) }
        seedRow.addView(randomBtn)
        seedCard.addView(seedRow)
        col.addView(seedCard, cardLayoutParams())

        // 版本（折叠列表）
        val versionCard = context.card()
        val versionRow = context.row()
        versionRow.addView(context.label("游戏版本"))
        versionValue = context.tv(BEDROCK_VERSIONS[state.versionIndex], 12f, C.INK)
        versionValue.background = squareInputBg()
        versionValue.setPadding(context.dp(9), 0, context.dp(9), 0)
        versionValue.gravity = Gravity.CENTER_VERTICAL
        versionValue.isClickable = true
        versionValue.layoutParams = LinearLayout.LayoutParams(0, context.dp(34), 1f)
        versionRow.addView(versionValue)
        val arrow = context.tv("▾", 11f, C.GREEN)
        arrow.setPadding(context.dp(8), 0, 0, 0)
        arrow.isClickable = true
        arrow.setOnClickListener { toggleVersionList() }
        versionRow.addView(arrow)
        versionValue.setOnClickListener { toggleVersionList() }
        versionCard.addView(versionRow)

        versionNote = context.tv("", 9.5f, C.INK2)
        versionNote.setPadding(0, context.dp(6), 0, 0)
        versionCard.addView(versionNote)

        versionList = LinearLayout(context)
        versionList.orientation = VERTICAL
        versionList.visibility = View.GONE
        versionCard.addView(versionList)
        col.addView(versionCard, cardLayoutParams())

        // 模式分段
        val segmented = SegmentedView(context, listOf("图案搜索", "单人农场"), state.mode) { index ->
            state.mode = index
            rebuildModeParams(animate = true)
        }
        segmented.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, context.dp(34)).apply { bottomMargin = context.dp(8) }
        col.addView(segmented)

        // 模式参数容器
        patternContainer = LinearLayout(context)
        patternContainer.orientation = VERTICAL
        farmContainer = LinearLayout(context)
        farmContainer.orientation = VERTICAL
        modeParamsContainer = LinearLayout(context)
        modeParamsContainer.orientation = VERTICAL
        modeParamsContainer.addView(patternContainer)
        modeParamsContainer.addView(farmContainer)
        col.addView(modeParamsContainer, cardLayoutParams())

        buildPatternParams()
        buildFarmParams()
        updateVersionNote()
        rebuildModeParams()

        // 搜索范围
        val rangeCard = context.card()
        val rangeTitle = context.row()
        rangeTitle.addView(context.tv("搜索范围", 13f, C.INK, bold = true))
        val sp2 = View(context)
        rangeTitle.addView(sp2, LinearLayout.LayoutParams(0, 1, 1f))
        rangeTitle.addView(context.tv("内置覆盖 ±${RealData.world?.radiusChunks ?: 0} 区块", 9.5f, C.INK2))
        rangeCard.addView(rangeTitle)
        val cacheRadius = RealData.world?.radiusChunks ?: 0
        val chips = context.row()
        chips.setPadding(0, context.dp(7), 0, 0)
        val chipValues = listOf(1024, 4096, 16384, 65536)
        val chipViews = ArrayList<TextView>()
        var customInput: EditText? = null
        fun select(r: Int) {
            rangeRadius = r
            state.patternRange = r
            state.farmRange = r
            chipViews.forEachIndexed { i, v -> setChipSelected(v, chipValues[i] == r) }
        }
        chipValues.forEach { v ->
            val chip = context.chip(v.toString())
            chip.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, context.dp(28)).apply { marginEnd = context.dp(6) }
            if (v <= cacheRadius) {
                chip.setOnClickListener { select(v) }
            } else {
                // 缓存不足以覆盖该档位：灰显且拒绝选中
                chip.alpha = 0.35f
                chip.setOnClickListener {
                    host.toast("缓存不足：当前仅覆盖 ±$cacheRadius 区块，请先在“设置 → 缓存管理”构建 ±$v 缓存")
                }
            }
            chipViews.add(chip)
            chips.addView(chip)
        }
        val custom = context.chip("自定义")
        custom.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, context.dp(28))
        chips.addView(custom)
        rangeCard.addView(chips)
        val enabledValues = chipValues.filter { it <= cacheRadius }
        val defaultRange = if (state.patternRange in enabledValues) state.patternRange
        else enabledValues.lastOrNull() ?: 0
        select(defaultRange)

        val customRow = context.row()
        customRow.setPadding(0, context.dp(8), 0, 0)
        customInput = context.editText("例如 8192", if (defaultRange > 0) defaultRange.toString() else "1024", numeric = true)
        customInput.layoutParams = LinearLayout.LayoutParams(0, context.dp(34), 1f)
        customRow.addView(customInput)
        customRow.addView(context.tv(" 半径（区块）", 9.5f, C.INK2))
        customRow.visibility = View.GONE
        rangeCard.addView(customRow)
        custom.setOnClickListener {
            if (cacheRadius <= 0) {
                host.toast("缓存未就绪，请先构建缓存")
                return@setOnClickListener
            }
            customRow.visibility = if (customRow.visibility == View.GONE) View.VISIBLE else View.GONE
        }
        customInput!!.setOnFocusChangeListener { _, focused ->
            if (!focused) {
                val v = customInput!!.text.toString().toIntOrNull() ?: return@setOnFocusChangeListener
                val maxByCache = minOf(65536, cacheRadius).coerceAtLeast(16)
                if (v > maxByCache) {
                    host.toast("当前缓存仅覆盖 ±$cacheRadius 区块，自定义上限已限制为 $maxByCache")
                }
                rangeRadius = v.coerceIn(16, maxByCache)
                customInput!!.setText(rangeRadius.toString())
                state.patternRange = rangeRadius
                state.farmRange = rangeRadius
                chipViews.forEach { setChipSelected(it, false) }
                setChipSelected(custom, true)
            }
        }
        rangeCard.addView(context.helper(
            "不会搜索超过距原点 65536 区块的正方形区域（即使起始点不在原点）；灰显档位表示当前缓存不足，需先在设置 → 缓存管理构建对应缓存。"))

        // 查询起始点（区块坐标）：只用于结果距离参考，不改变搜索范围
        val startRow = context.row()
        startRow.setPadding(0, context.dp(9), 0, 0)
        startRow.addView(context.label("起始点"))
        startXInput = context.editText("X", state.startChunkX.toString(), numeric = true)
        startXInput.layoutParams = LinearLayout.LayoutParams(context.dp(72), context.dp(34))
        startZInput = context.editText("Z", state.startChunkZ.toString(), numeric = true)
        startZInput.layoutParams = LinearLayout.LayoutParams(context.dp(72), context.dp(34))
        startRow.addView(startXInput)
        startRow.addView(context.tv(" / ", 10.5f, C.INK2))
        startRow.addView(startZInput)
        startRow.addView(context.tv(" 区块", 9.5f, C.INK2))
        rangeCard.addView(startRow)
        rangeCard.addView(context.helper("起始点仅作为结果的“距起点”距离参考，不影响搜索范围。"))
        col.addView(rangeCard, cardLayoutParams())
        col.addView(context.endHint())

        // 底部操作
        val footer = LinearLayout(context)
        footer.orientation = VERTICAL
        footer.background = android.graphics.drawable.ColorDrawable(C.BG)
        footer.setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
        if (state.hasResults) {
            val again = context.outlineButton("查看上次结果") { host.showResults() }
            again.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, context.dp(38)).apply { bottomMargin = context.dp(8) }
            footer.addView(again)
        }
        val start = context.primaryButton("开始搜索") { startSearch() }
        footer.addView(start)
        addView(footer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun squareInputBg() = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        cornerRadius = 0f
        setColor(0xFFFBFCFA.toInt())
        setStroke(1, C.LINE)
    }

    private var versionAnimating = false

    private fun toggleVersionList() {
        if (versionAnimating) return
        if (!versionExpanded) {
            buildVersionRows()
            versionExpanded = true
            versionAnimating = true
            animateExpand(versionList, true) { versionAnimating = false }
        } else {
            versionExpanded = false
            versionAnimating = true
            animateExpand(versionList, false) { versionAnimating = false }
        }
    }

    private fun collapseVersionList() {
        if (!versionExpanded || versionAnimating) return
        versionExpanded = false
        versionAnimating = true
        animateExpand(versionList, false) { versionAnimating = false }
    }

    /** 版本列表：平铺在页面内（页面整体滚动），不再嵌套 ScrollView，鼠标滚轮/触屏都能滑。 */
    private fun buildVersionRows() {
        versionList.removeAllViews()
        BEDROCK_VERSIONS.forEachIndexed { i, label ->
            val row = context.tv(label, 12f,
                if (i == state.versionIndex) C.GREEN else C.INK)
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(context.dp(10), 0, context.dp(10), 0)
            row.background = if (i == state.versionIndex) squareInputBg() else null
            row.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, context.dp(44))
            row.isClickable = true
            row.setOnClickListener {
                state.versionIndex = i
                versionValue.text = label
                updateVersionNote()
                collapseVersionList()
            }
            versionList.addView(row)
            if (i != BEDROCK_VERSIONS.lastIndex) {
                val div = View(context)
                div.setBackgroundColor(C.LINE_SOFT)
                versionList.addView(div, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, context.dp(1)))
            }
        }
        val close = context.tv("收起列表", 10.5f, C.GREEN)
        close.gravity = Gravity.CENTER
        close.setPadding(0, context.dp(10), 0, context.dp(4))
        close.isClickable = true
        close.setOnClickListener { collapseVersionList() }
        versionList.addView(close, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun updateVersionNote() {
        val i = state.versionIndex
        val label = BEDROCK_VERSIONS[i]
        val modern = i <= BEDROCK_VERSIONS.indexOf("1.18")
        val sulfur = i <= BEDROCK_VERSIONS.indexOf("26.30")
        val old = i >= BEDROCK_VERSIONS.indexOf("1.16-1.17.30")
        val sb = StringBuilder()
        sb.append(if (modern) "机制：棋盘多层式 16 层（平台 Y -64~-4，门 Y -63~-3）· 三维群系" else "机制：旧版多层式 10 层（Y 0~36）· 2D 群系（仍按群系过滤）")
        if (sulfur) sb.append(" · 硫方怪竞争 P=0.4")
        if (old) sb.append("\n注意：$label 属于旧版本，1.11.1–1.11.2、1.12–1.16.0 存在史莱姆不刷/异常问题；实际表现以对应版本为准。")
        versionNote.text = sb.toString()
        versionNote.setTextColor(if (old) C.WARN else C.INK2)
    }

    private fun buildPatternParams() {
        patternContainer.removeAllViews()
        val card = context.card()
        val title = context.row()
        title.addView(context.tv("目标图案", 13f, C.INK, bold = true))
        val sp = View(context)
        title.addView(sp, LinearLayout.LayoutParams(0, 1, 1f))
        title.addView(context.tv("三色格", 9.5f, C.INK2))
        card.addView(title)

        val row = context.row()
        row.setPadding(0, context.dp(7), 0, 0)
        preview = PatternMiniView(context)
        preview.cells = previewCells(state.pattern)
        row.addView(preview, LinearLayout.LayoutParams(context.dp(64), context.dp(64)))

        val fields = LinearLayout(context)
        fields.orientation = VERTICAL
        fields.setPadding(context.dp(10), 0, 0, 0)
        val countRow = context.row()
        countRow.addView(context.label("目标数量", 52).apply { layoutParams = LinearLayout.LayoutParams(context.dp(52), ViewGroup.LayoutParams.WRAP_CONTENT) })
        patternTargetInput = context.editText("100", state.patternTarget.toString(), numeric = true)
        patternTargetInput.layoutParams = LinearLayout.LayoutParams(context.dp(84), context.dp(34))
        countRow.addView(patternTargetInput)
        fields.addView(countRow)
        val lockRow = context.row()
        lockRow.setPadding(0, context.dp(7), 0, 0)
        lockRow.addView(context.label("方向锁定", 52))
        val sw = SquareSwitch(context)
        sw.checked = state.directionLocked
        sw.onChange = { state.directionLocked = it }
        lockRow.addView(sw)
        fields.addView(lockRow)
        val edit = context.outlineButton("编辑图案（${state.patternRows}×${state.patternCols}）") { host.openPatternEditor() }
        edit.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, context.dp(34)).apply { topMargin = context.dp(8) }
        fields.addView(edit)
        row.addView(fields, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(row)
        patternContainer.addView(card, cardLayoutParams())
    }

    private fun previewCells(pattern: Array<IntArray>): Array<IntArray> {
        val out = Array(4) { IntArray(4) { 0 } }
        for (r in 0 until min(4, pattern.size)) for (c in 0 until min(4, pattern[r].size)) out[r][c] = pattern[r][c]
        return out
    }

    private fun buildFarmParams() {
        farmContainer.removeAllViews()
        val card = context.card()
        val title = context.row()
        title.addView(context.tv("农场参数", 13f, C.INK, bold = true))
        val sp = View(context)
        title.addView(sp, LinearLayout.LayoutParams(0, 1, 1f))
        title.addView(context.tv("可调整 2 项", 9.5f, C.INK2))
        card.addView(title)

        val targetRow = context.row()
        targetRow.setPadding(0, context.dp(7), 0, 0)
        targetRow.addView(context.label("目标数量"))
        farmTargetInput = context.editText("10", state.farmTarget.toString(), numeric = true)
        farmTargetInput.layoutParams = LinearLayout.LayoutParams(context.dp(84), context.dp(34))
        targetRow.addView(farmTargetInput)
        targetRow.addView(context.tv(" 个（1–50）", 9.5f, C.INK2))
        card.addView(targetRow)

        val simRow = context.row()
        simRow.setPadding(0, context.dp(7), 0, 0)
        simRow.addView(context.label("模拟距离"))
        val chipBox = context.row()
        val simValues = listOf(4, 6, 8, 10, 12)
        val simChips = ArrayList<TextView>()
        simValues.forEach { v ->
            val chip = context.chip(v.toString())
            chip.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, context.dp(28)).apply { marginEnd = context.dp(6) }
            chip.setOnClickListener {
                simDistance = v
                state.simDistance = v
                simChips.forEachIndexed { i, c -> setChipSelected(c, simValues[i] == v) }
                updateFarmNote()
            }
            simChips.add(chip)
            chipBox.addView(chip)
        }
        simChips.forEachIndexed { i, c -> setChipSelected(c, simValues[i] == simDistance) }
        simRow.addView(chipBox)
        card.addView(simRow)

        val note = context.tv("", 9.5f, C.INK2)
        note.setPadding(0, context.dp(6), 0, 0)
        note.tag = "farmNote"
        card.addView(note)
        card.tag = "farmCard"
        farmContainer.addView(card, cardLayoutParams())
        updateFarmNote()
    }

    private fun updateFarmNote() {
        val card = farmContainer.getChildAt(0) as? LinearLayout ?: return
        val note = card.findViewWithTag<TextView>("farmNote") ?: return
        val outer = if (simDistance <= 4) 44 else 128
        note.text = "模拟距离 $simDistance 区块：刷怪球壳 [24, $outer] 格（另受区块模拟 mask 限制）；" +
            if (BedrockMechanics.isModern(state.versionIndex))
                "棋盘多层式：平台层 Y=-64~-4 共 16 层（4 格层高/3 格空气）；门在平台上方 1 格（Y=-63~-3），按世界 (x+z) 偶数铺单格门，奇数格为刷怪面；最高门 Y=-3（≤Y0）"
            else
                "旧版多层式：农场层 Y=0~36 共 10 层（每层 3 格空气、4 格层高）"
    }

    private fun rebuildModeParams(animate: Boolean = false) {
        val showPattern = state.mode == 0
        patternContainer.visibility = if (showPattern) View.VISIBLE else View.GONE
        farmContainer.visibility = if (!showPattern) View.VISIBLE else View.GONE
        if (showPattern) {
            preview.cells = previewCells(state.pattern)
        }
        if (animate) {
            val shown = if (showPattern) patternContainer else farmContainer
            shown.fadeSlideIn(dyPx = context.dp(6), duration = 160)
        }
    }

    private fun startSearch() {
        val seed = seedInput.text.toString().trim()
        if (seed.isEmpty()) {
            host.toast("请输入世界种子")
            return
        }
        if (seed.toLongOrNull() == null) {
            host.toast("种子须为 64 位整数")
            return
        }
        val target = if (state.mode == 0) {
            (patternTargetInput.text.toString().toIntOrNull() ?: state.patternTarget).coerceIn(1, 200)
        } else {
            (farmTargetInput.text.toString().toIntOrNull() ?: state.farmTarget).coerceIn(1, 50)
        }
        val sx = startXInput.text.toString().toIntOrNull() ?: 0
        val sz = startZInput.text.toString().toIntOrNull() ?: 0
        state.startChunkX = sx.coerceIn(-30000000, 30000000)
        state.startChunkZ = sz.coerceIn(-30000000, 30000000)
        state.seed = seed
        state.farmTarget = if (state.mode == 1) target else state.farmTarget
        state.patternTarget = if (state.mode == 0) target else state.patternTarget
        state.lastSearchWasFarm = state.mode == 1
        host.startSearch()
    }
}
