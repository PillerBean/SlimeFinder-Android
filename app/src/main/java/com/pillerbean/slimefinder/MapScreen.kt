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
    var tileCache: MapTileCache? = null
    private val biomeCache = HashMap<Long, Int>()
    private val tilePaint = Paint().apply {
        isFilterBitmap = false   // 与桌面 SmoothPixmapTransform=false 一致：像素风保持清晰
        isAntiAlias = false
    }
    private val placeholderPaint = Paint()
    var onSelect: ((Int) -> Unit)? = null
    var onCoordinate: ((Int, Int) -> Unit)? = null

    private var scalePxPerBlock = 1.0f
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
    private val ringMainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.rgb(26, 96, 196)
        strokeWidth = context.dp(2.2f).toFloat()
    }
    private val ringLightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.rgb(150, 200, 255)
        strokeWidth = context.dp(0.8f).toFloat()
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(190, 206, 74, 66)
    }
    private val dotStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(150, 255, 255, 255)
        strokeWidth = context.dp(0.9f).toFloat()
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(84, 255, 255, 255)
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(220, 64, 255, 170)
        strokeWidth = context.dp(1.3f).toFloat()
    }
    private val axisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 255, 255, 255)
        textSize = context.sp(9f)
        setShadowLayer(context.dp(2f).toFloat(), 0f, context.dp(1f).toFloat(), 0x99000000.toInt())
    }
    private val axisTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(180, 255, 255, 255)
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
            scalePxPerBlock = clampScale(scalePxPerBlock * 1.6f)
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
            scalePxPerBlock = clampScale(scalePxPerBlock * detector.scaleFactor)
            invalidate()
            return true
        }
    })

    private fun clampScale(v: Float): Float = v.coerceIn(0.8f, 8f)

    fun resetView() {
        val c = focusBlock()
        centerX = c.first.toFloat()
        centerZ = c.second.toFloat()
        scalePxPerBlock = 1.0f
        invalidate()
    }

    fun zoomBy(factor: Float) {
        scalePxPerBlock = clampScale(scalePxPerBlock * factor)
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

        // 群系底图：双分辨率瓦片（桌面同款：>=4px/方块用 1:1，否则 1:4；最近邻绘制保持清晰）
        val tiles = tileCache
        if (tiles != null) {
            val detail = MapTileCache.detailForScale(scalePxPerBlock)
            val tb = MapTileCache.CELLS * detail
            val tx0 = Mock.floorDiv(minBx.toInt(), tb) - 1
            val tx1 = Mock.floorDiv(maxBx.toInt(), tb) + 1
            val tz0 = Mock.floorDiv(minBz.toInt(), tb) - 1
            val tz1 = Mock.floorDiv(maxBz.toInt(), tb) + 1
            for (tx in tx0..tx1) {
                for (tz in tz0..tz1) {
                    // 对齐到整数像素，相邻瓦片共享同一边界，避免缝隙
                    rect.set(
                        Math.round(screenX((tx * tb).toFloat())).toFloat(),
                        Math.round(screenY((tz * tb).toFloat())).toFloat(),
                        Math.round(screenX(((tx + 1) * tb).toFloat())).toFloat(),
                        Math.round(screenY(((tz + 1) * tb).toFloat())).toFloat())
                    val bmp = tiles.get(detail, tx, tz)
                    if (bmp == null) {
                        placeholderPaint.color = 0xFFE8EEE7.toInt()
                        canvas.drawRect(rect, placeholderPaint)
                    } else {
                        canvas.drawBitmap(bmp, null, rect, tilePaint)
                    }
                }
            }
        } else {
            // 回退：没有种子/原生库时仍显示 Mock 群系（P1 观感）
            val cell = 128
            val gx0 = Mock.floorDiv(minBx.toInt(), cell) - 1
            val gx1 = Mock.floorDiv(maxBx.toInt(), cell) + 1
            val gz0 = Mock.floorDiv(minBz.toInt(), cell) - 1
            val gz1 = Mock.floorDiv(maxBz.toInt(), cell) + 1
            if ((gx1 - gx0).toLong() * (gz1 - gz0) < 20000) {
                for (gx in gx0..gx1) {
                    for (gz in gz0..gz1) {
                        biomePaint.color = Mock.biomeColor(seed, gx * cell, gz * cell)
                        canvas.drawRect(
                            screenX((gx * cell).toFloat()), screenY((gz * cell).toFloat()),
                            screenX(((gx + 1) * cell).toFloat()), screenY(((gz + 1) * cell).toFloat()),
                            biomePaint)
                    }
                }
            }
        }


        // 选中候选：参照桌面视觉（蓝色双层圆环 + 环心红点 + 环带内史莱姆区块高亮）
            if (farmMode) {
                val f = farms.getOrNull(selected)
                if (f != null) {
                    val outerR = if (simDistance <= 4) 44.0 else 128.0
                    val baseY = if (versionIndex <= BEDROCK_VERSIONS.indexOf("1.18")) -64 else 0
                    val h = (f.afkY - baseY).coerceAtLeast(0).toDouble()
                    val I = 24.0
                    val outerGround = Math.sqrt(Math.max(0.0, outerR * outerR - h * h))
                    val innerGround = if (h >= I) 0.0 else Math.sqrt(Math.max(0.0, I * I - h * h))
                    val ctrX = screenX(f.afkX.toFloat())
                    val ctrY = screenY(f.afkZ.toFloat())
                    val outPx = (outerGround * scalePxPerBlock).toFloat()
                    val inPx = (innerGround * scalePxPerBlock).toFloat()
                    if (outPx > 2f && outPx < 20000f) {
                        canvas.drawCircle(ctrX, ctrY, outPx, ringMainPaint)
                        if (outPx > 4f) {
                            canvas.drawCircle(ctrX, ctrY, outPx - context.dp(0.8f), ringLightPaint)
                        }
                    }
                    if (inPx > 2f && inPx < outPx) {
                        canvas.drawCircle(ctrX, ctrY, inPx, ringMainPaint)
                        if (inPx > 4f) {
                            canvas.drawCircle(ctrX, ctrY, inPx - context.dp(0.7f), ringLightPaint)
                        }
                    }
                    // 环带内的史莱姆区块：桌面同款绿色描边高亮
                    val w = world
                    if (outerGround > 0.5 && w != null) {
                        val bound = Math.ceil(outerGround).toInt() + 16
                        val c0x = Math.floorDiv(f.afkX - bound, 16) - 1
                        val c1x = Math.floorDiv(f.afkX + bound, 16) + 1
                        val c0z = Math.floorDiv(f.afkZ - bound, 16) - 1
                        val c1z = Math.floorDiv(f.afkZ + bound, 16) + 1
                        val in2 = innerGround * innerGround
                        val out2 = outerGround * outerGround
                        for (cz in c0z..c1z) {
                            for (cx in c0x..c1x) {
                                if (!w.contains(cx, cz) || !w.isSlime(cx, cz)) continue
                                val bx = cx * 16.0
                                val bz = cz * 16.0
                                val nx = Math.max(bx, Math.min(f.afkX.toDouble(), bx + 16.0))
                                val nz = Math.max(bz, Math.min(f.afkZ.toDouble(), bz + 16.0))
                                val d2min = (nx - f.afkX) * (nx - f.afkX) + (nz - f.afkZ) * (nz - f.afkZ)
                                val fx = if (Math.abs(bx - f.afkX) > Math.abs(bx + 16.0 - f.afkX)) bx else bx + 16.0
                                val fz = if (Math.abs(bz - f.afkZ) > Math.abs(bz + 16.0 - f.afkZ)) bz else bz + 16.0
                                val d2max = (fx - f.afkX) * (fx - f.afkX) + (fz - f.afkZ) * (fz - f.afkZ)
                                if (d2min > out2 || d2max < in2) continue
                                rect.set(
                                    screenX(bx.toFloat()), screenY(bz.toFloat()),
                                    screenX((bx + 16.0).toFloat()), screenY((bz + 16.0).toFloat()))
                                rect.inset(context.dp(1f).toFloat(), context.dp(1f).toFloat())
                                canvas.drawRect(rect, highlightPaint)
                            }
                        }
                    }
                    // 环心：白色柔光 + 红点 + 白描边
                    canvas.drawCircle(ctrX, ctrY, context.dp(8f).toFloat(), glowPaint)
                    canvas.drawCircle(ctrX, ctrY, context.dp(4.6f).toFloat(), dotPaint)
                    canvas.drawCircle(ctrX, ctrY, context.dp(4.6f).toFloat(), dotStrokePaint)
                }
            } else {
                val p = patterns.getOrNull(selected)
                if (p != null) {
                    rect.set(
                        screenX((p.minChunkX * 16).toFloat()), screenY((p.minChunkZ * 16).toFloat()),
                        screenX(((p.maxChunkX + 1) * 16).toFloat()), screenY(((p.maxChunkZ + 1) * 16).toFloat()))
                    canvas.drawRect(rect, ringMainPaint)
                    rect.inset(context.dp(0.8f).toFloat(), context.dp(0.8f).toFloat())
                    canvas.drawRect(rect, ringLightPaint)
                }
            }

            // 其余候选：桌面样式小红点（不画序号/方块，避免遮挡地图）
            val n = if (farmMode) farms.size else patterns.size
            for (i in 0 until min(n, 60)) {
                if (i == selected) continue
                val bx: Float
                val bz: Float
                if (farmMode) {
                    bx = farms[i].afkX.toFloat(); bz = farms[i].afkZ.toFloat()
                } else {
                    bx = patterns[i].centerBlockX.toFloat(); bz = patterns[i].centerBlockZ.toFloat()
                }
                val x = screenX(bx)
                val y = screenY(bz)
                if (x < -20 || x > width + 20 || y < -20 || y > height + 20) continue
                val r = context.dp(3.4f).toFloat()
                canvas.drawCircle(x, y, r, dotPaint)
                canvas.drawCircle(x, y, r, dotStrokePaint)
            }

        drawAxisLabels(canvas, minBx, maxBx, minBz, maxBz)
    }

    /** 地图边缘坐标刻度（桌面 drawAxisLabels 同款：上边 X、左边 Z，步长 1/2/5×10^n）。 */
    private fun drawAxisLabels(canvas: Canvas, minBx: Float, maxBx: Float, minBz: Float, maxBz: Float) {
        val targetPx = context.dp(90).toDouble()
        var step = Math.pow(10.0, Math.floor(Math.log10(Math.max(1.0, targetPx / scalePxPerBlock))))
        for (k in doubleArrayOf(1.0, 2.0, 5.0, 10.0)) {
            if (step * k * scalePxPerBlock >= context.dp(70)) {
                step *= k
                break
            }
        }
        val labelOf = { v: Double ->
            if (step >= 1000.0) {
                var s = String.format(java.util.Locale.US, "%.4g", v / 1000.0)
                if (s.contains('.')) s = s.trimEnd('0').trimEnd('.')
                s + "k"
            } else {
                v.toLong().toString()
            }
        }
        var x = Math.floor(minBx / step) * step
        while (x <= maxBx) {
            val px = screenX(x.toFloat())
            if (px >= 2f && px <= width - 2f) {
                canvas.drawLine(px, 0f, px, context.dp(5f).toFloat(), axisTickPaint)
                canvas.drawText(labelOf(x), px + context.dp(3f), context.dp(14f).toFloat(), axisTextPaint)
            }
            x += step
        }
        var z = Math.floor(minBz / step) * step
        while (z <= maxBz) {
            val py = screenY(z.toFloat())
            if (py >= context.dp(12f) && py <= height - 2f) {
                canvas.drawLine(0f, py, context.dp(5f).toFloat(), py, axisTickPaint)
                canvas.drawText(labelOf(z), context.dp(7f).toFloat(), py - context.dp(2f), axisTextPaint)
            }
            z += step
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestures.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) performClick()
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
        val cacheRadius = RealData.world?.radiusChunks ?: 0
        addView(context.appBar("地图", "种子 ${state.seed.ifBlank { "—" }} · ${BEDROCK_VERSIONS[state.versionIndex]} · 缓存 ±$cacheRadius",
            right = context.iconButton("?") { host.toast("P1 模拟地图：拖拽平移 / 双指缩放 / 双击放大；点击标记查看详情") }))

        val frame = FrameLayout(context)
        addView(frame, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        map.farmMode = state.lastSearchWasFarm || state.farmResults.isNotEmpty() && state.patternResults.isEmpty()
        map.seed = state.seed.toLongOrNull() ?: 0L
        map.world = RealData.world
        if (Native.available && state.seed.toLongOrNull() != null) {
            val cache = MapTileCache(RealData.world, state.seed.toLong(), BEDROCK_VERSIONS[state.versionIndex])
            cache.onTileLoaded = { map.invalidate() }
            map.tileCache = cache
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

        // 顶部悬浮卡：左侧图例、右侧缩放（两块独立，边缘 X 轴刻度可见）
        val legend = LinearLayout(context)
        legend.orientation = LinearLayout.HORIZONTAL
        legend.gravity = android.view.Gravity.CENTER_VERTICAL
        legend.background = cardBg()
        legend.setPadding(context.dp(10), context.dp(6), context.dp(10), context.dp(6))
        legend.addView(legendItem(context, C.SLIME, "史莱姆"))
        legend.addView(legendItem(context, 0xFF8FB27A.toInt(), "群系"))
        val legendLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        legendLp.setMargins(context.dp(8), context.dp(8), 0, 0)
        legendLp.gravity = android.view.Gravity.TOP or android.view.Gravity.START
        frame.addView(legend, legendLp)

        val zoomGroup = LinearLayout(context)
        zoomGroup.orientation = LinearLayout.HORIZONTAL
        zoomGroup.gravity = android.view.Gravity.CENTER_VERTICAL
        zoomGroup.background = cardBg()
        zoomGroup.setPadding(context.dp(6), context.dp(6), context.dp(6), context.dp(6))
        val zoomOut = context.iconButton("−") { map.zoomBy(0.7f) }
        zoomOut.layoutParams = LinearLayout.LayoutParams(context.dp(26), context.dp(26))
        val zoomIn = context.iconButton("+") { map.zoomBy(1.4f) }
        zoomIn.layoutParams = LinearLayout.LayoutParams(context.dp(26), context.dp(26))
        val reset = context.iconButton("⌂") { map.resetView() }
        reset.layoutParams = LinearLayout.LayoutParams(context.dp(26), context.dp(26))
        zoomGroup.addView(zoomOut)
        zoomGroup.addView(LinearLayout(context).apply { setPadding(context.dp(3), 0, 0, 0) })
        zoomGroup.addView(zoomIn)
        zoomGroup.addView(LinearLayout(context).apply { setPadding(context.dp(3), 0, 0, 0) })
        zoomGroup.addView(reset)
        val zoomLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        zoomLp.setMargins(0, context.dp(8), context.dp(8), 0)
        zoomLp.gravity = android.view.Gravity.TOP or android.view.Gravity.END
        frame.addView(zoomGroup, zoomLp)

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

    private fun squareCardBg() = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        cornerRadius = 0f
        setColor(C.WHITE)
        setStroke(1, C.LINE)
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
        val farm = map.farmMode
        val n = if (farm) state.farmResults.size else state.patternResults.size
        if (n == 0) { bottomCard.visibility = View.GONE; return }
        val idx = if (farm) state.selectedFarm.coerceIn(0, n - 1)
        else state.selectedPattern.coerceIn(0, n - 1)
        bottomCard.visibility = View.VISIBLE

        // 候选切换行：‹ 候选 i / N ›（点按切换并自动居中到该候选）
        val switchRow = context.row()
        switchRow.addView(context.tv(
            if (farm) "候选 ${idx + 1} / $n" else "窗口 ${idx + 1} / $n", 10f, C.INK2))
        val spacer = View(context)
        switchRow.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
        val prev = context.tv("‹", 18f, C.GREEN, bold = true)
        prev.gravity = android.view.Gravity.CENTER
        prev.background = squareCardBg()
        prev.isClickable = true
        prev.setOnClickListener { switchCandidate(-1) }
        prev.layoutParams = LinearLayout.LayoutParams(context.dp(44), context.dp(32))
        val next = context.tv("›", 18f, C.GREEN, bold = true)
        next.gravity = android.view.Gravity.CENTER
        next.background = squareCardBg()
        next.isClickable = true
        next.setOnClickListener { switchCandidate(1) }
        next.layoutParams = LinearLayout.LayoutParams(context.dp(44), context.dp(32))
        if (n <= 1) {
            prev.alpha = 0.35f
            next.alpha = 0.35f
        }
        switchRow.addView(prev)
        switchRow.addView(LinearLayout(context).apply { setPadding(context.dp(4), 0, 0, 0) })
        switchRow.addView(next)
        bottomCard.addView(switchRow)

        if (farm) {
            val c = state.farmResults.getOrNull(idx) ?: return
            bottomCard.addView(context.tv(
                "农场平均效率 ${c.averageEfficiency} · 有效层 ${c.validLayers}/${c.layersTotal}（${BedrockMechanics.architectureName(state.versionIndex)}）· 硫黄层 ${c.sulfurLayers}",
                11.5f, C.INK, bold = true).apply { setPadding(0, context.dp(2), 0, 0) })
            bottomCard.addView(context.tv(
                "建议挂机坐标 ${c.afkX} / ${c.afkY} / ${c.afkZ} · 农场中心区块 (${c.farmCenterChunkX}, ${c.farmCenterChunkZ}) · 距起点 ${c.distance} 区块 · 模拟距离 ${state.simDistance}",
                9.5f, C.INK2))
            bottomCard.addView(context.tv(
                "激活范围 24~${if (state.simDistance <= 4) 44 else 128} 格（受区块模拟 mask 限制）",
                9f, C.INK2).apply { setPadding(0, context.dp(3), 0, 0) })
            bottomCard.addView(context.tv(
                if (BedrockMechanics.isModern(state.versionIndex))
                    "棋盘多层式：平台 Y=-64~-4 共 16 层，门 Y=-63~-3，世界 (x+z) 偶数为门"
                else
                    "旧版多层式：平台 Y=0~36 共 10 层，门 Y=1~37",
                9f, C.INK2).apply { setPadding(0, context.dp(3), 0, 0) })
        } else {
            val p = state.patternResults.getOrNull(idx) ?: return
            bottomCard.addView(context.tv(
                "窗口 ${p.minChunkX}..${p.maxChunkX} × ${p.minChunkZ}..${p.maxChunkZ}（区块）",
                11.5f, C.INK, bold = true).apply { setPadding(0, context.dp(2), 0, 0) })
            bottomCard.addView(context.tv(
                "中心区块 (${p.centerBlockX / 16}, ${p.centerBlockZ / 16}) · 距离 ${p.distance} 区块 · 覆盖 ${p.coveragePercent}%",
                9.5f, C.INK2))
        }
        bottomCard.addView(context.tv("点红点或左右按钮切换候选；拖动可移动地图",
            8.5f, C.INK3).apply { setPadding(0, context.dp(3), 0, 0) })
        bottomCard.alpha = 0f
        bottomCard.animate().alpha(1f).setDuration(130).start()
    }

    private fun switchCandidate(delta: Int) {
        val farm = map.farmMode
        val n = if (farm) state.farmResults.size else state.patternResults.size
        if (n <= 1) return
        if (farm) {
            state.selectedFarm = ((state.selectedFarm + delta) % n + n) % n
            map.selected = state.selectedFarm
            val c = state.farmResults[state.selectedFarm]
            map.focusOn(c.afkX, c.afkZ)
        } else {
            state.selectedPattern = ((state.selectedPattern + delta) % n + n) % n
            map.selected = state.selectedPattern
            val p = state.patternResults[state.selectedPattern]
            map.focusOn(p.centerBlockX, p.centerBlockZ)
        }
        updateBottomCard()
        map.invalidate()
    }
}
