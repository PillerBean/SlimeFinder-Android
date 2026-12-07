package com.pillerbean.slimefinder

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.min

/** 三态图案编辑网格：0=忽略，1=非史莱姆，2=史莱姆。 */
class PatternGridView(context: Context) : View(context) {
    var rows: Int = 7
    var cols: Int = 7
    var cells: Array<IntArray> = Array(rows) { IntArray(cols) { 0 } }
        set(value) { field = value; rows = value.size; cols = value[0].size; invalidate() }
    var onChange: (() -> Unit)? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = C.WHITE
        textSize = context.sp(10f)
    }

    init {
        bgPaint.color = C.CARD
        linePaint.color = C.LINE
        linePaint.strokeWidth = 1f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val avail = (w - paddingLeft - paddingRight).toFloat()
        val cell = avail / cols
        setMeasuredDimension(w, (cell * rows + paddingTop + paddingBottom).toInt() + 2)
    }

    override fun onDraw(canvas: Canvas) {
        val cellW = (width - paddingLeft - paddingRight) / cols.toFloat()
        val cellH = (height - paddingTop - paddingBottom) / rows.toFloat()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val left = paddingLeft + c * cellW
                val top = paddingTop + r * cellH
                cellPaint.color = when (cells[r][c]) {
                    2 -> C.SLIME
                    1 -> C.WHITE
                    else -> 0xFFC9D3C9.toInt()
                }
                canvas.drawRect(left + 1, top + 1, left + cellW - 1, top + cellH - 1, cellPaint)
                if (cells[r][c] == 2) {
                    val tx = left + cellW / 2
                    val ty = top + cellH / 2 - (textPaint.descent() + textPaint.ascent()) / 2
                    canvas.drawText("绿", tx, ty, textPaint)
                }
            }
        }
        linePaint.color = C.LINE
        for (r in 0..rows) {
            val y = paddingTop + r * cellH
            canvas.drawLine(0f, y, width.toFloat(), y, linePaint)
        }
        for (c in 0..cols) {
            val x = paddingLeft + c * cellW
            canvas.drawLine(x, 0f, x, height.toFloat(), linePaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            val cellW = (width - paddingLeft - paddingRight) / cols.toFloat()
            val cellH = (height - paddingTop - paddingBottom) / rows.toFloat()
            val c = ((event.x - paddingLeft) / cellW).toInt()
            val r = ((event.y - paddingTop) / cellH).toInt()
            if (r in 0 until rows && c in 0 until cols) {
                cells[r][c] = (cells[r][c] + 1) % 3
                invalidate()
                onChange?.invoke()
            }
            return true
        }
        return true
    }
}

class PatternEditorScreen(
    context: Context,
    private val state: AppState,
    private val host: Host
) : LinearLayout(context) {

    private val grid = PatternGridView(context)
    private var rows: Int = state.patternRows
    private var cols: Int = state.patternCols
    private var cells: Array<IntArray> = clonePattern(state.pattern, rows, cols)

    init {
        orientation = VERTICAL
        background = android.graphics.drawable.ColorDrawable(C.BG)

        val back = context.iconButton("‹") { host.showSearch() }
        val reset = context.outlineButton("重置") {
            rows = state.patternRows
            cols = state.patternCols
            cells = AppState.defaultPattern(rows, cols)
            grid.rows = rows
            grid.cols = cols
            grid.cells = cells
            host.toast("已重置为默认图案")
        }
        addView(context.appBar("图案编辑", right = reset, left = back))

        val (scroll, col) = context.scrollColumn()
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // 行列设置
        val sizeCard = context.card()
        val sizeRow = context.row()
        sizeRow.addView(context.label("行 / 列"))
        val rowInput = context.editText("7", rows.toString(), numeric = true)
        rowInput.layoutParams = LinearLayout.LayoutParams(context.dp(64), context.dp(34))
        val colInput = context.editText("7", cols.toString(), numeric = true)
        colInput.layoutParams = LinearLayout.LayoutParams(context.dp(64), context.dp(34))
        val apply = context.outlineButton("应用") {
            val r = rowInput.text.toString().toIntOrNull() ?: rows
            val c = colInput.text.toString().toIntOrNull() ?: cols
            val nr = r.coerceIn(1, 9)
            val nc = c.coerceIn(1, 9)
            if (nr != r || nc != c) host.toast("行列范围 1–9")
            rows = nr
            cols = nc
            cells = resizePattern(cells, rows, cols)
            grid.rows = rows
            grid.cols = cols
            grid.cells = cells
        }
        sizeRow.addView(rowInput)
        sizeRow.addView(context.tv("×", 11f, C.INK2))
        sizeRow.addView(colInput)
        sizeRow.addView(apply)
        sizeCard.addView(sizeRow)
        sizeCard.addView(context.helper("点击格子循环切换：忽略 → 非史莱姆 → 史莱姆；至少 1 个绿格才能保存"))
        col.addView(sizeCard, cardLayoutParams())

        // 编辑网格
        val gridCard = context.card()
        grid.setPadding(context.dp(2), context.dp(2), context.dp(2), context.dp(2))
        grid.cells = cells
        grid.rows = rows
        grid.cols = cols
        gridCard.addView(grid, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(gridCard, cardLayoutParams())

        // 图例
        val legendCard = context.card()
        val legend = context.row()
        legend.addView(legendDot(0xFFC9D3C9.toInt(), "忽略"))
        legend.addView(legendDot(C.WHITE, "非史莱姆"))
        legend.addView(legendDot(C.SLIME, "史莱姆"))
        val tip = context.tv("点击循环切换", 9.5f, C.INK2)
        val sp = View(context)
        legend.addView(sp, LinearLayout.LayoutParams(0, 1, 1f))
        legend.addView(tip)
        legendCard.addView(legend)
        col.addView(legendCard, cardLayoutParams())

        // 底部操作
        val footer = LinearLayout(context)
        footer.orientation = HORIZONTAL
        footer.background = android.graphics.drawable.ColorDrawable(C.BG)
        footer.setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
        val cancel = context.outlineButton("取消") { host.showSearch() }
        cancel.layoutParams = LinearLayout.LayoutParams(0, context.dp(44), 1f)
        val save = context.primaryButton("保存图案") { save() }
        save.layoutParams = LinearLayout.LayoutParams(0, context.dp(44), 2f).apply { marginStart = context.dp(8) }
        footer.addView(cancel)
        footer.addView(save)
        addView(footer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun legendDot(color: Int, label: String): LinearLayout {
        val box = LinearLayout(context)
        box.orientation = HORIZONTAL
        box.gravity = Gravity.CENTER_VERTICAL
        box.setPadding(0, 0, context.dp(10), 0)
        val dot = View(context)
        dot.setBackgroundColor(color)
        box.addView(dot, LinearLayout.LayoutParams(context.dp(10), context.dp(10)))
        box.addView(context.tv(label, 9.5f, C.INK2).apply { setPadding(context.dp(4), 0, 0, 0) })
        return box
    }

    private fun save() {
        var green = 0
        for (r in 0 until rows) for (c in 0 until cols) if (cells[r][c] == 2) green++
        if (green == 0) {
            host.toast("图案至少需要 1 个史莱姆格")
            return
        }
        state.patternRows = rows
        state.patternCols = cols
        state.pattern = cells
        host.toast("图案已保存（$green 个绿格）")
        host.showSearch()
    }

    private fun clonePattern(src: Array<IntArray>, rows: Int, cols: Int): Array<IntArray> {
        val out = Array(rows) { IntArray(cols) { 0 } }
        for (r in 0 until min(src.size, rows)) for (c in 0 until min(src[r].size, cols)) out[r][c] = src[r][c]
        return out
    }

    private fun resizePattern(src: Array<IntArray>, rows: Int, cols: Int): Array<IntArray> {
        val out = Array(rows) { IntArray(cols) { 0 } }
        for (r in 0 until min(src.size, rows)) for (c in 0 until min(src[r].size, cols)) out[r][c] = src[r][c]
        return out
    }
}
