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

/** 模拟搜索进度覆盖层（P1 用假进度，后续接真实原生任务）。 */
class ProgressOverlay(context: Context) : FrameLayout(context) {

    private val handler = Handler(Looper.getMainLooper())
    private var progress = 0
    private var stage = "准备参数"
    private var found = 0
    private var cancelled = false
    private var finished = false
    private var external = false

    var onCancel: (() -> Unit)? = null
    var onDone: (() -> Unit)? = null

    private val bar = LineProgress(context)
    private val pctText = context.tv("0%", 10f, C.INK, mono = true)
    private val etaText = context.tv("", 10f, C.INK2, mono = true)
    private val foundText = context.tv("0", 12f, C.INK, bold = true)
    private val scannedText = context.tv("0", 12f, C.INK, bold = true)
    private val speedText = context.tv("--", 12f, C.INK, bold = true)
    private val stageText = context.tv(stage, 10f, C.INK2)

    private val tick = object : Runnable {
        override fun run() {
            if (cancelled) return
            progress += 3 + (progress % 5)
            if (progress > 100) progress = 100
            stage = when {
                progress < 25 -> "阶段 1/3 · 扫描史莱姆区块"
                progress < 70 -> "阶段 2/3 · 逐层群系与权重"
                else -> "阶段 3/3 · 枚举最佳挂机点"
            }
            stageText.text = stage
            bar.setProgress(progress)
            pctText.text = "$progress%"
            etaText.text = "预计剩余 ${((100 - progress) / 6).coerceAtLeast(1)} 秒"
            found = progress / 9
            foundText.text = found.toString()
            val scannedK = (progress * 137).coerceAtLeast(0)
            scannedText.text = if (scannedK >= 1000) String.format("%.1fk", scannedK / 1000f) else scannedK.toString()
            speedText.text = if (progress <= 0) "--" else "12.4k/s"
            if (external) return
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
        bar.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, context.dp(10))
        val barWrap = LinearLayout(context)
        barWrap.orientation = LinearLayout.VERTICAL
        barWrap.setPadding(0, context.dp(12), 0, 0)
        barWrap.addView(bar)
        modal.addView(barWrap)

        val line = LinearLayout(context)
        line.orientation = LinearLayout.HORIZONTAL
        line.setPadding(0, context.dp(6), 0, 0)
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
        handler.removeCallbacksAndMessages(null)
    }

    /** 真实搜索进度更新（主线程调用）。 */
    fun updateProgress(percent: Int, stageLabel: String, foundCount: Int) {
        if (cancelled) return
        progress = percent.coerceIn(0, 100)
        bar.setProgress(progress)
        pctText.text = "$progress%"
        etaText.text = if (progress >= 100) "" else "处理中…"
        stageText.text = stageLabel
        foundText.text = foundCount.toString()
        val scanned = progress * 137
        scannedText.text = if (scanned >= 1000) String.format("%.1fk", scanned / 1000f) else scanned.toString()
        speedText.text = if (progress <= 0) "--" else "—"
    }

    val isCancelledFlag: Boolean get() = cancelled

    /** 淡出后再执行回调（取消/完成共用）。 */
    fun dismiss(onEnd: () -> Unit) {
        cancelled = true
        handler.removeCallbacksAndMessages(null)
        animate().alpha(0f).setDuration(150).withEndAction { onEnd() }.start()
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
