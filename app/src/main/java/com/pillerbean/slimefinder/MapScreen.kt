package com.pillerbean.slimefinder

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** 自绘地图（P1 模拟数据）：群系底色 + 史莱姆区块 + 候选标记 + 激活范围。 */
class SlimeMapView(context: Context) : View(context) {

    var seed: Long = 0L
    var versionIndex: Int = 0
    var simDistance: Int = 8
    var farmMode: Boolean = true
    var farms: List<FarmCandidate> = emptyList()
    var patterns: List<PatternWindow> = emptyList()
    var selected: Int = 0
        set(value) { field = value; invalidate() }
    var world: SlimeWorld? = null
    var biomeTiles: BiomeTileCache? = null
    private val biomeCache = HashMap<Long, Int>()
    var onSelect: ((Int) -> Unit)? = null
    var onCoordinate: ((Int, Int) -> Unit)? = null

    private var scalePxPerBlock = 0.55f
    private var centerX = 0f
    private var centerZ = 0f
    private var initialized = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val biomePaint = Paint()
    private val slimePaint = Paint()
    private val gridPaint = Paint().apply { color = 0x1117251B; strokeWidth = 1f }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.GREEN_DARK }
    private val markerText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.WHITE
        textAlign = Paint.Align.CENTER
        textSize = context.sp(10f)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = C.GREEN_DARK
        strokeWidth = context.dp(1).toFloat()
        pathEffect = DashPathEffect(floatArrayOf(context.dp(4).toFloat(), context.dp(3).toFloat()), 0f)
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = C.INK
        strokeWidth = 1f
    }
    private val path = Path()
    private val rect = RectF()

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            centerX += dx / scalePxPerBlock
            centerZ += dy / scalePxPerBlock
            invalidate()
            return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            scalePxPerBlock = (scalePxPerBlock * 1.6f).coerceIn(0.06f, 6f)
            invalidate()
            return true
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val hit = findMarker(e.x, e.y)
            if (hit >= 0) {
                selected = hit
                invalidate()
                onSelect?.invoke(hit)
            } else {
                onCoordinate?.invoke(blockXAt(e.x), blockZAt(e.y))
            }
            return true
        }
    })
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            scalePxPerBlock = (scalePxPerBlock * detector.scaleFactor).coerceIn(0.06f, 6f)
            invalidate()
            return true
        }
    })

    fun resetView() {
        val c = focusBlock()
        centerX = c.first.toFloat()
        centerZ = c.second.toFloat()
        scalePxPerBlock = 0.55f
        invalidate()
    }

    fun zoomBy(factor: Float) {
        scalePxPerBlock = (scalePxPerBlock * factor).coerceIn(0.06f, 6f)
        invalidate()
    }

    fun focusOn(blockX: Int, blockZ: Int) {
        centerX = blockX.toFloat()
        centerZ = blockZ.toFloat()
        invalidate()
    }

    private fun focusBlock(): Pair<Int, Int> = if (farmMode) {
        val c = farms.getOrNull(selected)
        if (c != null) c.afkX to c.afkZ else 0 to 0
    } else {
        val p = patterns.getOrNull(selected)
        if (p != null) p.centerBlockX to p.centerBlockZ else 0 to 0
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!initialized) {
            val c = focusBlock()
            centerX = c.first.toFloat()
            centerZ = c.second.toFloat()
            initialized = true
        }
    }

    private fun blockXAt(px: Float): Int = (centerX + (px - width / 2f) / scalePxPerBlock).toInt()
    private fun blockZAt(py: Float): Int = (centerZ + (py - height / 2f) / scalePxPerBlock).toInt()
    private fun screenX(bx: Float): Float = width / 2f + (bx - centerX) * scalePxPerBlock
    private fun screenY(bz: Float): Float = height / 2f + (bz - centerZ) * scalePxPerBlock

    private fun biomeColor(gx: Int, gz: Int): Int {
        val key = (gx.toLong() shl 32) xor (gz.toLong() and 0xFFFFFFFFL)
        biomeCache[key]?.let { return BiomeColors.colorFor(it) }
        val w = world
        if (w != null && Native.available) {
            val id = try {
                Native.biomeAt(gx * 128, 63, gz * 128)
            } catch (t: Throwable) {
                -1
            }
            if (id >= 0) {
                if (biomeCache.size > 30000) biomeCache.clear()
                biomeCache[key] = id
                return BiomeColors.colorFor(id)
            }
        }
        return Mock.biomeColor(seed, gx * 128, gz * 128)
    }

    private fun findMarker(px: Float, py: Float): Int {
        val n = if (farmMode) farms.size else patterns.size
        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in 0 until n) {
            val (bx, bz) = if (farmMode) {
                farms[i].afkX.toFloat() to farms[i].afkZ.toFloat()
            } else {
                patterns[i].centerBlockX.toFloat() to patterns[i].centerBlockZ.toFloat()
            }
            val d = sqrt((screenX(bx) - px) * (screenX(bx) - px) + (screenY(bz) - py) * (screenY(bz) - py))
            if (d < bestD) { bestD = d; best = i }
        }
        return if (bestD <= context.dp(28)) best else -1
    }

    override fun onDraw(canvas: Canvas) {
        bgPaint.color = 0xFFE9EEE6.toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val halfW = width / 2f / scalePxPerBlock
        val halfH = height / 2f / scalePxPerBlock
        val minBx = centerX - halfW
        val maxBx = centerX + halfW
        val minBz = centerZ - halfH
        val maxBz = centerZ + halfH

        // 群系底色：真实瓦片（16 方块/格）或回退 Mock 128 方块格
        val tiles = biomeTiles
        if (tiles != null) {
            val tb = BiomeTileCache.TILE_BLOCKS
            val tx0 = Mock.floorDiv(minBx.toInt(), tb) - 1
            val tx1 = Mock.floorDiv(maxBx.toInt(), tb) + 1
            val tz0 = Mock.floorDiv(minBz.toInt(), tb) - 1
            val tz1 = Mock.floorDiv(maxBz.toInt(), tb) + 1
            for (tx in tx0..tx1) {
                for (tz in tz0..tz1) {
                    val bmp = tiles.tile(tx, tz) ?: continue
                    rect.set(
                        screenX((tx * tb).toFloat()), screenY((tz * tb).toFloat()),
                        screenX(((tx + 1) * tb).toFloat()), screenY(((tz + 1) * tb).toFloat()))
                    canvas.drawBitmap(bmp, null, rect, null)
                }
            }
        } else {
            val cell = 128
            val gx0 = Mock.floorDiv(minBx.toInt(), cell) - 1
            val gx1 = Mock.floorDiv(maxBx.toInt(), cell) + 1
            val gz0 = Mock.floorDiv(minBz.toInt(), cell) - 1
            val gz1 = Mock.floorDiv(maxBz.toInt(), cell) + 1
            if ((gx1 - gx0).toLong() * (gz1 - gz0) < 20000) {
                for (gx in gx0..gx1) {
                    for (gz in gz0..gz1) {
                        biomePaint.color = biomeColor(gx, gz)
                        canvas.drawRect(
                            screenX((gx * cell).toFloat()), screenY((gz * cell).toFloat()),
                            screenX(((gx + 1) * cell).toFloat()), screenY(((gz + 1) * cell).toFloat()),
                            biomePaint)
                    }
                }
            }
        }

        // 网格线（128 方块，纯视觉参考）
        gridPaint.color = 0x1417251B
        val gridCell = 128
        val ggx0 = Mock.floorDiv(minBx.toInt(), gridCell) - 1
        val ggx1 = Mock.floorDiv(maxBx.toInt(), gridCell) + 1
        val ggz0 = Mock.floorDiv(minBz.toInt(), gridCell) - 1
        val ggz1 = Mock.floorDiv(maxBz.toInt(), gridCell) + 1
        if ((ggx1 - ggx0).toLong() * (ggz1 - ggz0) < 20000) {
            var gx = ggx0
            while (gx <= ggx1) {
                val x = screenX((gx * gridCell).toFloat())
                canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
                gx++
            }
            var gz = ggz0
            while (gz <= ggz1) {
                val y = screenY((gz * gridCell).toFloat())
                canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
                gz++
            }
        }

        // 史莱姆区块（16 方块；过小则跳过）
        val chunkPx = 16 * scalePxPerBlock
        if (chunkPx >= 2.2f) {
            val cx0 = Mock.floorDiv(minBx.toInt(), 16)
            val cx1 = Mock.floorDiv(maxBx.toInt(), 16)
            val cz0 = Mock.floorDiv(minBz.toInt(), 16)
            val cz1 = Mock.floorDiv(maxBz.toInt(), 16)
            slimePaint.color = Color.argb(215, 62, 122, 78)
            if ((cx1 - cx0).toLong() * (cz1 - cz0) < 60000) {
                for (cx in cx0..cx1) {
                    for (cz in cz0..cz1) {
                        val slime = world?.let { it.contains(cx, cz) && it.isSlime(cx, cz) }
                            ?: Mock.isSlimeChunk(cx, cz)
                        if (!slime) continue
                        canvas.drawRect(
                            screenX((cx * 16).toFloat()), screenY((cz * 16).toFloat()),
                            screenX(((cx + 1) * 16).toFloat()), screenY(((cz + 1) * 16).toFloat()),
                            slimePaint)
                    }
                }
            }
        }

        // 选中候选的激活范围（农场：24..R 圆环；图案：窗口矩形）
        if (farmMode) {
            val f = farms.getOrNull(selected)
            if (f != null) {
                val outer = if (simDistance <= 4) 44 else 128
                val cx = screenX(f.afkX.toFloat())
                val cy = screenY(f.afkZ.toFloat())
                val rOut = outer * scalePxPerBlock
                val rIn = 24 * scalePxPerBlock
                path.reset()
                path.addCircle(cx, cy, rOut, Path.Direction.CW)
                canvas.drawPath(path, ringPaint)
                if (rIn > 3f) {
                    path.reset()
                    path.addCircle(cx, cy, rIn, Path.Direction.CW)
                    canvas.drawPath(path, ringPaint)
                }
            }
        } else {
            val p = patterns.getOrNull(selected)
            if (p != null) {
                rect.set(
                    screenX((p.minChunkX * 16).toFloat()), screenY((p.minChunkZ * 16).toFloat()),
                    screenX(((p.maxChunkX + 1) * 16).toFloat()), screenY(((p.maxChunkZ + 1) * 16).toFloat()))
                canvas.drawRect(rect, ringPaint)
            }
        }

        // 候选标记
        val n = if (farmMode) farms.size else patterns.size
        for (i in 0 until min(n, 60)) {
            val (bx, bz) = if (farmMode) {
                farms[i].afkX.toFloat() to farms[i].afkZ.toFloat()
            } else {
                patterns[i].centerBlockX.toFloat() to patterns[i].centerBlockZ.toFloat()
            }
            val x = screenX(bx)
            val y = screenY(bz)
            if (x < -30 || x > width + 30 || y < -30 || y > height + 30) continue
            val size = if (i == selected) context.dp(22).toFloat() else context.dp(18).toFloat()
            markerPaint.color = if (i == selected) C.GREEN_DARK else C.GREEN
            canvas.drawRect(x - size / 2, y - size / 2, x + size / 2, y + size / 2, markerPaint)
            val label = (i + 1).toString()
            canvas.drawText(label, x, y + markerText.textSize / 3f, markerText)
        }

        // 中心十字准星
        val cx = width / 2f
        val cy = height / 2f
        canvas.drawCircle(cx, cy, context.dp(8).toFloat(), crossPaint)
        canvas.drawLine(cx - context.dp(16), cy, cx - context.dp(10), cy, crossPaint)
        canvas.drawLine(cx + context.dp(10), cy, cx + context.dp(16), cy, crossPaint)
        canvas.drawLine(cx, cy - context.dp(16), cx, cy - context.dp(10), crossPaint)
        canvas.drawLine(cx, cy + context.dp(10), cx, cy + context.dp(16), crossPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestures.onTouchEvent(event)
        if (event.action == MotionEvent.ACTION_DOWN) performClick()
        return true
    }
}

class MapScreen(
    context: Context,
    private val state: AppState,
    private val host: Host
) : LinearLayout(context) {

    private val map = SlimeMapView(context)
    private val bottomCard = LinearLayout(context)

    init {
        orientation = VERTICAL
        setBackgroundColor(C.BG)
        addView(context.appBar("地图", "种子 ${state.seed.ifBlank { "—" }} · ${BEDROCK_VERSIONS[state.versionIndex]} · 缓存 ±16,384",
            right = context.iconButton("?") { host.toast("P1 模拟地图：拖拽平移 / 双指缩放 / 双击放大；点击标记查看详情") }))

        val frame = FrameLayout(context)
        addView(frame, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        map.farmMode = state.lastSearchWasFarm || state.farmResults.isNotEmpty() && state.patternResults.isEmpty()
        map.seed = state.seed.toLongOrNull() ?: 0L
        map.world = RealData.world
        if (Native.available && state.seed.toLongOrNull() != null) {
            Native.setWorld(state.seed.toLong(), BEDROCK_VERSIONS[state.versionIndex])
            map.biomeTiles = BiomeTileCache(state.seed.toLong(), BEDROCK_VERSIONS[state.versionIndex])
        }
        map.versionIndex = state.versionIndex
        map.simDistance = state.simDistance
        map.farms = state.farmResults
        map.patterns = state.patternResults
        map.selected = if (map.farmMode) state.selectedFarm else state.selectedPattern
        map.onSelect = { i ->
            if (map.farmMode) state.selectedFarm = i else state.selectedPattern = i
            updateBottomCard()
        }
        map.onCoordinate = { x, z -> host.toast("方块坐标：$x, $z") }
        frame.addView(map, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // 顶部悬浮卡：图例 + 缩放
        val top = LinearLayout(context)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = android.view.Gravity.CENTER_VERTICAL
        top.background = cardBg()
        top.setPadding(context.dp(10), context.dp(6), context.dp(10), context.dp(6))
        top.addView(legendItem(context, C.SLIME, "史莱姆"))
        top.addView(legendItem(context, 0xFF8FB27A.toInt(), "群系"))
        val sp = View(context)
        top.addView(sp, LinearLayout.LayoutParams(0, 1, 1f))
        val zoomOut = context.iconButton("−") { map.zoomBy(0.7f) }
        zoomOut.layoutParams = LinearLayout.LayoutParams(context.dp(26), context.dp(26))
        val zoomIn = context.iconButton("+") { map.zoomBy(1.4f) }
        zoomIn.layoutParams = LinearLayout.LayoutParams(context.dp(26), context.dp(26))
        val reset = context.iconButton("⌂") { map.resetView() }
        reset.layoutParams = LinearLayout.LayoutParams(context.dp(26), context.dp(26))
        top.addView(zoomOut)
        top.addView(LinearLayout(context).apply { setPadding(context.dp(3), 0, 0, 0) })
        top.addView(zoomIn)
        top.addView(LinearLayout(context).apply { setPadding(context.dp(3), 0, 0, 0) })
        top.addView(reset)
        val topLp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        topLp.setMargins(context.dp(8), context.dp(8), context.dp(8), 0)
        topLp.gravity = android.view.Gravity.TOP
        frame.addView(top, topLp)

        // 底部悬浮详情卡
        bottomCard.orientation = LinearLayout.VERTICAL
        bottomCard.background = cardBg()
        bottomCard.setPadding(context.dp(10), context.dp(8), context.dp(10), context.dp(8))
        val botLp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        botLp.setMargins(context.dp(8), 0, context.dp(8), context.dp(8))
        botLp.gravity = android.view.Gravity.BOTTOM
        frame.addView(bottomCard, botLp)

        if (map.farmMode && state.farmResults.isEmpty() || !map.farmMode && state.patternResults.isEmpty()) {
            val hint = context.tv("暂无结果：请先在「搜索」页发起一次搜索", 11f, C.INK2)
            hint.background = cardBg()
            hint.setPadding(context.dp(10), context.dp(8), context.dp(10), context.dp(8))
            val lp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
            lp.gravity = android.view.Gravity.CENTER
            frame.addView(hint, lp)
            bottomCard.visibility = View.GONE
        } else {
            updateBottomCard()
        }
        map.alpha = 1f
    }

    private fun cardBg() = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        cornerRadius = 0f
        setColor(C.CARD)
        setStroke(1, C.LINE)
    }

    private fun legendItem(context: Context, color: Int, label: String): LinearLayout {
        val box = LinearLayout(context)
        box.orientation = LinearLayout.HORIZONTAL
        box.gravity = android.view.Gravity.CENTER_VERTICAL
        box.setPadding(0, 0, context.dp(10), 0)
        val dot = View(context)
        dot.setBackgroundColor(color)
        box.addView(dot, LinearLayout.LayoutParams(context.dp(10), context.dp(10)))
        box.addView(context.tv(label, 9.5f, C.INK2).apply { setPadding(context.dp(4), 0, 0, 0) })
        return box
    }

    private fun updateBottomCard() {
        bottomCard.removeAllViews()
        if (map.farmMode) {
            val c = state.farmResults.getOrNull(state.selectedFarm) ?: state.farmResults.firstOrNull()
            if (c == null) { bottomCard.visibility = View.GONE; return }
            bottomCard.visibility = View.VISIBLE
            bottomCard.addView(context.tv("候选 ${state.selectedFarm + 1} 号 · 农场平均效率 ${c.averageEfficiency} · 有效层 ${c.validLayers}/${c.layersTotal} · 硫黄层 ${c.sulfurLayers}",
                11.5f, C.INK, bold = true))
            bottomCard.addView(context.tv("建议挂机坐标 ${c.afkX} / ${c.afkY} / ${c.afkZ} · 农场中心区块 (${c.farmCenterChunkX}, ${c.farmCenterChunkZ}) · 模拟距离 ${state.simDistance}",
                9.5f, C.INK2))
            bottomCard.addView(context.tv("激活范围 24~${if (state.simDistance <= 4) 44 else 128} 格（受区块模拟 mask 限制）",
                9f, C.INK2).apply { setPadding(0, context.dp(3), 0, 0) })
        } else {
            val p = state.patternResults.getOrNull(state.selectedPattern) ?: state.patternResults.firstOrNull()
            if (p == null) { bottomCard.visibility = View.GONE; return }
            bottomCard.visibility = View.VISIBLE
            bottomCard.addView(context.tv("窗口 ${p.minChunkX}..${p.maxChunkX} × ${p.minChunkZ}..${p.maxChunkZ}（区块）",
                11.5f, C.INK, bold = true))
            bottomCard.addView(context.tv("中心区块 (${p.centerBlockX / 16}, ${p.centerBlockZ / 16}) · 距离 ${p.distance} 区块 · 覆盖 ${p.coveragePercent}%",
                9.5f, C.INK2))
        }
        bottomCard.alpha = 0f
        bottomCard.animate().alpha(1f).setDuration(130).start()
    }
}
