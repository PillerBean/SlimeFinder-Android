package com.pillerbean.slimefinder

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** 搜索进度覆盖层：三条进度条分别对应搜索的三个阶段，并显示真实速度/扫描量。 */
class ProgressOverlay(context: Context) : FrameLayout(context) {

    private val handler = Handler(Looper.getMainLooper())
    private var progress = 0
    private var stage = "准备参数"
    private var found = 0
    private var cancelled = false
    private var finished = false
    private var external = false
    private var startNs = System.nanoTime()

    var onCancel: (() -> Unit)? = null
    var onDone: (() -> Unit)? = null

    private val bars = arrayOf(LineProgress(context), LineProgress(context), LineProgress(context))
    private val barLabels = arrayOf(
        context.tv("阶段 1/3", 9.5f, C.INK2),
        context.tv("阶段 2/3", 9.5f, C.INK2),
        context.tv("阶段 3/3", 9.5f, C.INK2)
    )
    private val barPcts = arrayOf(
        context.tv("0%", 9f, C.INK3, mono = true),
        context.tv("0%", 9f, C.INK3, mono = true),
        context.tv("0%", 9f, C.INK3, mono = true)
    )
    private val pctText = context.tv("0%", 10f, C.INK, mono = true)
    private val etaText = context.tv("", 10f, C.INK2, mono = true)
    private val foundText = context.tv("0", 12f, C.INK, bold = true)
    private val scannedText = context.tv("0", 12f, C.INK, bold = true)
    private val speedText = context.tv("--", 12f, C.INK, bold = true)
    private val stageText = context.tv(stage, 10f, C.INK2)

    private val tick = object : Runnable {
        override fun run() {
            if (cancelled || external) return
            progress += 3 + (progress % 5)
            if (progress > 100) progress = 100
            stage = when {
                progress < 25 -> "模拟阶段 1/3"
                progress < 70 -> "模拟阶段 2/3"
                else -> "模拟阶段 3/3"
            }
            stageText.text = stage
            bars[0].setProgress(progress.coerceAtMost(100))
            pctText.text = "$progress%"
            if (progress >= 100 && !finished) {
                finished = true
                handler.postDelayed({ if (!cancelled) onDone?.invoke() }, 220)
            } else {
                handler.postDelayed(this, 70)
            }
        }
    }

    init {
        setBackgroundColor(C.DIM)
        isClickable = true // 吞掉下层点击

        val modal = LinearLayout(context)
        modal.orientation = LinearLayout.VERTICAL
        modal.background = squareCard()
        modal.setPadding(context.dp(14), context.dp(14), context.dp(14), context.dp(14))

        val title = context.tv("正在搜索", 15f, C.INK, bold = true)
        modal.addView(title)
        modal.addView(stageText)

        // 三条阶段进度条
        bars.forEachIndexed { i, bar ->
            val row = LinearLayout(context)
            row.orientation = LinearLayout.VERTICAL
            row.setPadding(0, context.dp(8), 0, 0)
            val line = LinearLayout(context)
            line.orientation = LinearLayout.HORIZONTAL
            line.addView(barLabels[i], LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            line.addView(barPcts[i])
            row.addView(line)
            bar.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, context.dp(8)).apply {
                topMargin = context.dp(3)
            }
            row.addView(bar)
            modal.addView(row)
        }

        val line = LinearLayout(context)
        line.orientation = LinearLayout.HORIZONTAL
        line.setPadding(0, context.dp(8), 0, 0)
        line.addView(pctText)
        val sp = View(context)
        line.addView(sp, LinearLayout.LayoutParams(0, 1, 1f))
        line.addView(etaText)
        modal.addView(line)

        val stats = LinearLayout(context)
        stats.orientation = LinearLayout.HORIZONTAL
        stats.setPadding(0, context.dp(12), 0, 0)
        val scannedBox = statBox(context, "已扫描", scannedText)
        val speedBox = statBox(context, "速度", speedText)
        val foundBox = statBox(context, "已找到", foundText)
        stats.addView(scannedBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = context.dp(8) })
        stats.addView(speedBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = context.dp(8) })
        stats.addView(foundBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        modal.addView(stats)

        val cancel = context.outlineButton("取消搜索") { cancelSearch() }
        cancel.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, context.dp(38))
        val cancelWrap = LinearLayout(context)
        cancelWrap.setPadding(0, context.dp(12), 0, 0)
        cancelWrap.addView(cancel)
        modal.addView(cancelWrap)

        val lp = LayoutParams(context.dp(0), LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.width = context.resources.displayMetrics.widthPixels - context.dp(28)
        lp.gravity = Gravity.CENTER
        addView(modal, lp)

        // 入场：遮罩淡入 + 卡片轻微上移
        alpha = 0f
        animate().alpha(1f).setDuration(150).start()
        modal.alpha = 0f
        modal.translationY = context.dp(18).toFloat()
        modal.animate().alpha(1f).translationY(0f).setDuration(210)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        start()
    }

    /** 切到外部进度模式：停止内置假进度，由真实搜索线程回调 updateProgress。 */
    fun setExternal() {
        external = true
        startNs = System.nanoTime()
        handler.removeCallbacksAndMessages(null)
        stageText.text = "准备搜索…"
    }

    /** 真实搜索进度更新（主线程调用）。stage=0..2，stagePercent=当前阶段百分比。 */
    fun updateProgress(stageIdx: Int, stagePercent: Int, foundCount: Int, scanned: Long, detail: String) {
        if (cancelled) return
        val s = stageIdx.coerceIn(0, 2)
        val sp = stagePercent.coerceIn(0, 100)
        for (i in 0..2) {
            val v = when {
                i < s -> 100
                i == s -> sp
                else -> 0
            }
            bars[i].setProgress(v)
            barPcts[i].text = "$v%"
        }
        stageText.text = "阶段 ${s + 1}/3 · $detail"
        val overall = ((s * 100 + sp) / 3)
        progress = overall
        pctText.text = "$overall%"
        val elapsed = (System.nanoTime() - startNs) / 1e9
        etaText.text = "已用 " + String.format("%.1fs", elapsed)
        val speed = if (elapsed > 0.2) scanned / elapsed else 0.0
        scannedText.text = formatCount(scanned)
        speedText.text = if (scanned <= 0) "--" else formatSpeed(speed)
        foundText.text = foundCount.toString()
    }

    val isCancelledFlag: Boolean get() = cancelled

    /** 淡出后再执行回调（取消/完成共用）。 */
    fun dismiss(onEnd: () -> Unit) {
        cancelled = true
        handler.removeCallbacksAndMessages(null)
        animate().alpha(0f).setDuration(150).withEndAction { onEnd() }.start()
    }

    private fun formatCount(v: Long): String = when {
        v >= 1_000_000L -> String.format("%.2fM", v / 1_000_000.0)
        v >= 1000L -> String.format("%.1fk", v / 1000.0)
        else -> v.toString()
    }

    private fun formatSpeed(v: Double): String = when {
        v >= 1_000_000.0 -> String.format("%.2fM/s", v / 1_000_000.0)
        v >= 1000.0 -> String.format("%.1fk/s", v / 1000.0)
        else -> String.format("%.0f/s", v)
    }

    private fun squareCard() = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        cornerRadius = 0f
        setColor(C.CARD)
        setStroke(1, C.LINE)
    }

    private fun statBox(context: Context, label: String, value: TextView): LinearLayout {
        val box = LinearLayout(context)
        box.orientation = LinearLayout.VERTICAL
        box.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = 0f
            setColor(C.BG)
            setStroke(1, C.LINE_SOFT)
        }
        box.setPadding(context.dp(8), context.dp(6), context.dp(8), context.dp(6))
        box.addView(context.tv(label, 9f, C.INK2))
        box.addView(value)
        return box
    }

    private fun start() {
        handler.postDelayed(tick, 250)
    }

    private fun cancelSearch() {
        cancelled = true
        handler.removeCallbacksAndMessages(null)
        onCancel?.invoke()
    }

    /** 返回键取消（与点击取消按钮同一路径）。 */
    fun cancelFromBack() {
        if (!cancelled) cancelSearch()
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }
}

/** 直角进度条。 */
class LineProgress(context: Context) : View(context) {
    private var p = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setProgress(value: Int) {
        p = value.coerceIn(0, 100)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        paint.color = C.LINE_SOFT
        canvas.drawRect(0f, 0f, width.toFloat(), h, paint)
        paint.color = C.SLIME
        canvas.drawRect(0f, 0f, width.toFloat() * p / 100f, h, paint)
    }
}
