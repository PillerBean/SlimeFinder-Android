package com.pillerbean.slimefinder

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** 设计 token（固定浅色，所有控件直角）。 */
object C {
    val BG = 0xFFF6F8F3.toInt()
    val CARD = 0xFFFFFFFF.toInt()
    val LINE = 0xFFDCE5DD.toInt()
    val LINE_SOFT = 0xFFE7EEE7.toInt()
    val INK = 0xFF17251B.toInt()
    val INK2 = 0xFF5F6F64.toInt()
    val INK3 = 0xFF9AA89C.toInt()
    val GREEN = 0xFF2F6B45.toInt()
    val GREEN_DARK = 0xFF1F4A32.toInt()
    val GREEN_SOFT = 0xFFE8F1E9.toInt()
    val SLIME = 0xFF4C8F5F.toInt()
    val WARN = 0xFFB7791F.toInt()
    val DANGER = 0xFFB83A3A.toInt()
    val WHITE = Color.WHITE
    val DIM = 0x730C1810
}

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).toInt()
fun Context.sp(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

private fun rect(color: Int, strokeColor: Int? = null): GradientDrawable {
    val d = GradientDrawable()
    d.shape = GradientDrawable.RECTANGLE
    d.cornerRadius = 0f
    d.setColor(color)
    if (strokeColor != null) d.setStroke(1, strokeColor)
    return d
}

fun Context.tv(text: String, sizeSp: Float, color: Int = C.INK, bold: Boolean = false,
               mono: Boolean = false): TextView {
    val t = TextView(this)
    t.text = text
    t.setTextSize(sizeSp)
    t.setTextColor(color)
    if (bold) t.setTypeface(Typeface.DEFAULT_BOLD)
    if (mono) t.typeface = Typeface.MONOSPACE
    t.includeFontPadding = false
    return t
}

fun Context.card(): LinearLayout {
    val l = LinearLayout(this)
    l.orientation = LinearLayout.VERTICAL
    l.background = rect(C.CARD, C.LINE)
    l.setPadding(dp(12), dp(10), dp(12), dp(10))
    return l
}

fun Context.row(): LinearLayout {
    val l = LinearLayout(this)
    l.orientation = LinearLayout.HORIZONTAL
    l.gravity = Gravity.CENTER_VERTICAL
    return l
}

fun Context.divider(): View {
    val v = View(this)
    v.setBackgroundColor(C.LINE_SOFT)
    v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
    return v
}

fun Context.primaryButton(text: String, onClick: () -> Unit): TextView {
    val b = tv(text, 15f, C.WHITE, bold = true)
    b.gravity = Gravity.CENTER
    b.background = rect(C.GREEN)
    b.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44))
    b.isClickable = true
    b.isFocusable = true
    b.setOnClickListener { onClick() }
    return b
}

fun Context.outlineButton(text: String, onClick: () -> Unit): TextView {
    val b = tv(text, 11f, C.GREEN)
    b.gravity = Gravity.CENTER
    b.background = rect(C.WHITE, C.LINE)
    b.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34))
    b.setPadding(dp(12), 0, dp(12), 0)
    b.isClickable = true
    b.setOnClickListener { onClick() }
    return b
}

fun Context.iconButton(text: String, onClick: () -> Unit): TextView {
    val b = tv(text, 12f, C.GREEN)
    b.gravity = Gravity.CENTER
    b.background = rect(C.WHITE, C.LINE)
    b.layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
    b.isClickable = true
    b.setOnClickListener { onClick() }
    return b
}

fun Context.editText(hint: String, value: String = "", numeric: Boolean = false): EditText {
    val e = EditText(this)
    e.hint = hint
    e.setText(value)
    e.setTextSize(12f)
    e.setTextColor(C.INK)
    e.setHintTextColor(C.INK3)
    e.background = rect(0xFFFBFCFA.toInt(), C.LINE)
    e.setPadding(dp(9), 0, dp(9), 0)
    e.isSingleLine = true
    if (numeric) {
        e.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
        // PC 上没有软键盘/硬件键盘输入不可靠：点击弹出应用内数字键盘（鼠标可点）
        e.isFocusable = false
        e.isFocusableInTouchMode = false
        e.isClickable = true
        e.setOnClickListener {
            numericPad(e.hint?.toString() ?: "输入数字", e.text.toString()) { v ->
                e.setText(v)
            }
        }
    }
    e.layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f)
    return e
}

/** 应用内数字键盘（直角、鼠标可点），用于 PC 模拟器/无输入法环境。 */
fun Context.numericPad(title: String, initial: String, onResult: (String) -> Unit) {
    val root = LinearLayout(this)
    root.orientation = LinearLayout.VERTICAL
    root.background = rect(C.CARD)
    root.setPadding(dp(14), dp(12), dp(14), dp(12))

    root.addView(tv(title, 12f, C.INK2))
    val value = tv(if (initial.isEmpty()) "0" else initial, 20f, C.INK, bold = true, mono = true)
    value.gravity = Gravity.END
    value.setPadding(0, dp(6), 0, dp(8))
    root.addView(value)
    var cur = initial
    fun refresh() { value.text = if (cur.isEmpty()) "0" else cur }

    val grid = LinearLayout(this)
    grid.orientation = LinearLayout.VERTICAL
    val rows = listOf(
        listOf("7", "8", "9"),
        listOf("4", "5", "6"),
        listOf("1", "2", "3"),
        listOf("-", "0", "⌫")
    )
    rows.forEach { keys ->
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        keys.forEach { label ->
            val b = tv(label, 17f, C.INK, bold = label != "⌫", mono = label != "⌫")
            b.gravity = Gravity.CENTER
            b.background = rect(C.WHITE, C.LINE)
            b.isClickable = true
            b.layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                setMargins(dp(2), dp(2), dp(2), dp(2))
            }
            b.setOnClickListener {
                when (label) {
                    "⌫" -> cur = if (cur.isEmpty()) "" else cur.dropLast(1)
                    "-" -> cur = if (cur.startsWith("-")) cur.substring(1)
                    else if (cur.isEmpty()) "-" else "-$cur"
                    else -> if (cur.length < 19) cur += label
                }
                refresh()
            }
            row.addView(b)
        }
        grid.addView(row)
    }
    root.addView(grid)

    val actions = LinearLayout(this)
    actions.orientation = LinearLayout.HORIZONTAL
    fun addAction(text: String, primary: Boolean, onClick: () -> Unit) {
        val b = tv(text, 13f, if (primary) C.WHITE else C.GREEN, bold = primary)
        b.gravity = Gravity.CENTER
        b.background = if (primary) rect(C.GREEN) else rect(C.WHITE, C.LINE)
        b.isClickable = true
        b.layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
            setMargins(dp(2), dp(8), dp(2), 0)
        }
        b.setOnClickListener { onClick() }
        actions.addView(b)
    }
    val dialog = android.app.AlertDialog.Builder(this).setView(root).create()
    addAction("清空", false) { cur = ""; refresh() }
    addAction("取消", false) { dialog.dismiss() }
    addAction("确定", true) { onResult(cur); dialog.dismiss() }
    root.addView(actions)

    dialog.window?.setBackgroundDrawable(rect(C.CARD))
    dialog.show()
    val w = (resources.displayMetrics.widthPixels * 0.86f).toInt()
    dialog.window?.setLayout(w, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
}

fun Context.label(text: String, widthDp: Int = 62): TextView {
    val t = tv(text, 10.5f, C.INK2)
    t.layoutParams = LinearLayout.LayoutParams(dp(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT)
    return t
}

fun Context.helper(text: String): TextView {
    val t = tv(text, 9.5f, C.INK2)
    t.setPadding(0, dp(6), 0, 0)
    return t
}

fun Context.badge(text: String, color: Int = C.INK2, bg: Int = C.WHITE): TextView {
    val t = tv(text, 9f, color)
    t.gravity = Gravity.CENTER
    t.background = rect(bg, color)
    t.setPadding(dp(6), dp(1), dp(6), dp(1))
    return t
}

/** 简单的直角 chip，调用方通过 setChipSelected 切换样式。 */
fun Context.chip(text: String): TextView {
    val t = tv(text, 10.5f, C.GREEN)
    t.gravity = Gravity.CENTER
    t.background = rect(C.WHITE, C.LINE)
    t.setPadding(dp(10), 0, dp(10), 0)
    t.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28))
    t.isClickable = true
    return t
}

fun setChipSelected(v: TextView, selected: Boolean) {
    v.setTextColor(if (selected) C.GREEN else C.GREEN)
    v.background = if (selected) rect(C.GREEN_SOFT, C.GREEN) else rect(C.WHITE, C.LINE)
    v.setTypeface(if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT)
}

/** 直角双态开关。 */
class SquareSwitch(context: Context) : View(context) {
    var checked: Boolean = false
        set(value) {
            field = value
            invalidate()
        }
    var onChange: ((Boolean) -> Unit)? = null
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        track.color = C.GREEN
        thumb.color = C.WHITE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(context.dp(34), context.dp(20))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        track.color = if (checked) C.GREEN else 0xFFC7D2C8.toInt()
        canvas.drawRect(0f, (h - context.dp(20)) / 2f, w, (h + context.dp(20)) / 2f, track)
        val t = context.dp(14).toFloat()
        val m = context.dp(3).toFloat()
        val x = if (checked) w - t - m else m
        canvas.drawRect(x, (h - t) / 2f, x + t, (h + t) / 2f, thumb)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            checked = !checked
            onChange?.invoke(checked)
        }
        return true
    }
}

/** 直角分段控件。 */
class SegmentedView(context: Context, labels: List<String>, initial: Int,
                    private val onSelect: (Int) -> Unit) : LinearLayout(context) {
    var selected: Int = initial
        set(value) { field = value; refresh() }
    private val cells = ArrayList<TextView>()

    init {
        orientation = HORIZONTAL
        background = rect(C.WHITE, C.LINE)
        labels.forEachIndexed { i, label ->
            val cell = context.tv(label, 11.5f, C.GREEN)
            cell.gravity = Gravity.CENTER
            cell.isClickable = true
            cell.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            cell.setOnClickListener {
                selected = i
                onSelect(i)
            }
            cells.add(cell)
            addView(cell)
        }
        refresh()
    }

    private fun refresh() {
        cells.forEachIndexed { i, cell ->
            val on = i == selected
            cell.setTextColor(if (on) C.WHITE else C.GREEN)
            cell.setTypeface(if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT)
            cell.background = if (on) rect(C.GREEN) else rect(C.WHITE)
        }
    }
}

fun Context.appBar(title: String, subtitle: String = "", right: View? = null,
                   left: View? = null): LinearLayout {
    val bar = LinearLayout(this)
    bar.orientation = LinearLayout.HORIZONTAL
    bar.gravity = Gravity.CENTER_VERTICAL
    bar.background = rect(C.CARD)
    bar.setPadding(dp(12), 0, dp(12), 0)
    bar.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
    if (left != null) bar.addView(left)
    val texts = LinearLayout(this)
    texts.orientation = LinearLayout.HORIZONTAL
    texts.gravity = Gravity.CENTER_VERTICAL
    val t = tv(title, 20f, C.INK, bold = true)
    texts.addView(t)
    if (subtitle.isNotEmpty()) {
        val s = tv(subtitle, 10f, C.INK2)
        s.setPadding(dp(6), 0, 0, 0)
        texts.addView(s)
    }
    bar.addView(texts)
    val spacer = View(this)
    bar.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
    if (right != null) bar.addView(right)
    val bottom = View(this)
    // app bar 底部 1dp 分隔
    val wrap = LinearLayout(this)
    wrap.orientation = LinearLayout.VERTICAL
    wrap.addView(bar)
    bottom.setBackgroundColor(C.LINE)
    wrap.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
    wrap.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    return wrap
}

fun Context.toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

/** 通用竖直滚动容器（内容区底色）。 */
fun Context.scrollColumn(): Pair<ScrollView, LinearLayout> {
    val scroll = BounceScrollView(this)
    scroll.isFillViewport = false
    scroll.setBackgroundColor(C.BG)
    val col = LinearLayout(this)
    col.orientation = LinearLayout.VERTICAL
    col.setPadding(dp(12), dp(10), dp(12), dp(10))
    scroll.addView(col, android.widget.FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    return scroll to col
}

fun cardLayoutParams(): LinearLayout.LayoutParams {
    val p = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    p.topMargin = 0
    p.bottomMargin = 8
    return p
}
/** 轻量入场动画：淡入 + 轻微位移（直角 UI 的过渡，不做缩放/圆角）。 */
fun View.fadeSlideIn(dyPx: Int = 0, dxPx: Int = 0, duration: Long = 200, delay: Long = 0) {
    alpha = 0f
    translationY = dyPx.toFloat()
    translationX = dxPx.toFloat()
    animate().alpha(1f).translationY(0f).translationX(0f)
        .setDuration(duration).setStartDelay(delay)
        .setInterpolator(android.view.animation.DecelerateInterpolator())
        .start()
}

/** 高度展开/收起动画（用于版本折叠列表、参数区等）。 */
fun animateExpand(view: View, show: Boolean, duration: Long = 180, onEnd: (() -> Unit)? = null) {
    val parent = view.parent as? View
    val width = parent?.width ?: view.width
    if (show) {
        view.visibility = View.VISIBLE
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val target = view.measuredHeight
        val lp = view.layoutParams
        lp.height = 0
        view.layoutParams = lp
        view.alpha = 0f
        val anim = android.animation.ValueAnimator.ofInt(0, target)
        anim.duration = duration
        anim.interpolator = android.view.animation.DecelerateInterpolator()
        anim.addUpdateListener {
            lp.height = it.animatedValue as Int
            view.layoutParams = lp
            view.alpha = (lp.height.toFloat() / target).coerceIn(0f, 1f)
        }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                view.layoutParams = lp
                view.alpha = 1f
                onEnd?.invoke()
            }
        })
        anim.start()
    } else {
        val start = view.height
        if (start <= 0) { view.visibility = View.GONE; onEnd?.invoke(); return }
        val lp = view.layoutParams
        val anim = android.animation.ValueAnimator.ofInt(start, 0)
        anim.duration = duration
        anim.interpolator = android.view.animation.DecelerateInterpolator()
        anim.addUpdateListener {
            lp.height = it.animatedValue as Int
            view.layoutParams = lp
            view.alpha = (lp.height.toFloat() / start).coerceIn(0f, 1f)
        }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                view.visibility = View.GONE
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                view.layoutParams = lp
                view.alpha = 1f
                onEnd?.invoke()
            }
        })
        anim.start()
    }
}
/**
 * 页面滚动容器：
 *  - 关闭系统 overscroll（Android 12+ 拉伸效果在过度拉伸时会跳变）；
 *  - 改为有上限的自绘回弹（最多 52dp，松手平滑回位），保留“到底了”的反馈；
 *  - 不做无上限拉伸，因此不会出现拉伸过量后画面突变。
 */
class BounceScrollView(context: Context) : ScrollView(context) {
    private var overscroll = 0f
    private var lastY = 0f
    private val maxStretch = context.dp(52).toFloat()

    init {
        overScrollMode = View.OVER_SCROLL_NEVER
    }

    private fun content(): View? = if (childCount > 0) getChildAt(0) else null

    private fun springBack() {
        overscroll = 0f
        content()?.animate()?.translationY(0f)?.setDuration(160)
            ?.setInterpolator(android.view.animation.DecelerateInterpolator())?.start()
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastY = ev.y
                overscroll = 0f
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.y - lastY
                lastY = ev.y
                val atBottom = !canScrollVertically(1)
                val atTop = !canScrollVertically(-1)
                if (overscroll != 0f) {
                    // 回弹过程中继续跟随手指，反向拖动会自然收回
                    overscroll = (overscroll + dy * 0.45f).coerceIn(-maxStretch, maxStretch)
                    content()?.translationY = overscroll
                    return true
                }
                val pullingPastBottom = dy < 0 && atBottom
                val pullingPastTop = dy > 0 && atTop
                if (pullingPastBottom || pullingPastTop) {
                    overscroll = (dy * 0.45f).coerceIn(-maxStretch, maxStretch)
                    content()?.translationY = overscroll
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (overscroll != 0f) springBack()
            }
        }
        return super.onTouchEvent(ev)
    }
}
/** 内容尾部提示（配合 BounceScrollView：到达底部时明确提示，不再依赖系统拉伸）。 */
fun Context.endHint(text: String = "— 已经到底 —"): TextView {
    val t = tv(text, 9f, C.INK3)
    t.gravity = Gravity.CENTER
    t.setPadding(0, dp(10), 0, dp(8))
    return t
}
