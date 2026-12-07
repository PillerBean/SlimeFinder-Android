package com.pillerbean.slimefinder

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity(), Host {

    private lateinit var state: AppState
    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var bottomNav: BottomNav
    private lateinit var topSpacer: View
    private lateinit var bottomSpacer: View
    private var progress: ProgressOverlay? = null
    private var screenKind = SCREEN_SEARCH
    private var currentTab = 0
    private var toastView: View? = null
    private val toastHandler = Handler(Looper.getMainLooper())
    private var backCallback: Any? = null
    private lateinit var cacheManager: CacheManager
    private var cacheGate: View? = null
    private var cacheGateDismissible = false

    companion object {
        const val SCREEN_SEARCH = 0
        const val SCREEN_RESULTS = 1
        const val SCREEN_EDITOR = 2
        const val SCREEN_MAP = 3
        const val SCREEN_SETTINGS = 4
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state = AppState()

        if (Build.VERSION.SDK_INT < 30) {
            window.statusBarColor = C.GREEN_DARK
            window.navigationBarColor = C.GREEN_DARK
        }

        root = FrameLayout(this)
        root.setBackgroundColor(C.GREEN_DARK)

        val column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        column.setBackgroundColor(C.GREEN_DARK)

        topSpacer = View(this)
        topSpacer.setBackgroundColor(C.GREEN_DARK)
        content = FrameLayout(this)
        content.setBackgroundColor(C.BG)
        bottomNav = BottomNav(this) { index -> switchTab(index) }
        bottomSpacer = View(this)
        bottomSpacer.setBackgroundColor(C.GREEN_DARK)

        column.addView(topSpacer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0))
        column.addView(content, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        column.addView(bottomNav, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        column.addView(bottomSpacer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0))
        root.addView(column, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                setSpacerHeight(topSpacer, bars.top)
                setSpacerHeight(bottomSpacer, maxOf(bars.bottom, ime.bottom))
                insets
            }
        }

        setContentView(root)
        cacheManager = CacheManager(applicationContext)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.setSystemBarsAppearance(
                0,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                val cb = android.window.OnBackInvokedCallback { handleBack() }
                onBackInvokedDispatcher.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
                backCallback = cb
            } catch (ignore: Throwable) {
            }
        }
        showCacheGate(false)
    }

    private fun showCacheGate(dismissible: Boolean) {
        if (cacheGate != null) return
        cacheGateDismissible = dismissible
        bottomNav.visibility = View.GONE
        content.removeAllViews()
        val gate = CacheSetupScreen(this, cacheManager, dismissible,
            onReady = { world ->
                val g = cacheGate
                cacheGate = null
                if (g != null) content.removeAllViews()
                RealData.world?.close()
                RealData.world = world
                bottomNav.visibility = View.VISIBLE
                if (dismissible) {
                    showScreen(SCREEN_SETTINGS)
                    toast("缓存已切换：±${world.radiusChunks} 区块")
                } else {
                    showSearch()
                }
            },
            onDismiss = {
                val g = cacheGate
                cacheGate = null
                if (g != null) content.removeAllViews()
                bottomNav.visibility = View.VISIBLE
                if (dismissible) showScreen(SCREEN_SETTINGS) else finishAfterTransition()
            })
        cacheGate = gate
        content.addView(gate, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun openCacheManager() {
        if (cacheGate != null) return
        showCacheGate(true)
    }

    override fun onDestroy() {
        RealData.world?.close()
        RealData.world = null
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                val cb = backCallback
                if (cb is android.window.OnBackInvokedCallback) {
                    onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb)
                }
            } catch (ignore: Throwable) {
            }
        }
        super.onDestroy()
    }

    private fun setSpacerHeight(v: View, h: Int) {
        val lp = v.layoutParams as LinearLayout.LayoutParams
        if (lp.height != h) {
            lp.height = h
            v.layoutParams = lp
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun setScreen(view: View) {
        content.removeAllViews()
        content.addView(view, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // 页面切换过渡：淡入 + 轻微上移（方向统一，保持轻量）
        view.fadeSlideIn(dyPx = dp(10), duration = 200)
    }

    private fun showScreen(kind: Int) {
        screenKind = kind
        bottomNav.visibility = if (kind == SCREEN_EDITOR) View.GONE else View.VISIBLE
        when (kind) {
            SCREEN_SEARCH -> {
                setScreen(SearchScreen(this, state, this))
                currentTab = 0
                bottomNav.setActive(0)
            }
            SCREEN_RESULTS -> {
                setScreen(ResultsScreen(this, state, this))
                currentTab = 0
                bottomNav.setActive(0)
            }
            SCREEN_EDITOR -> {
                setScreen(PatternEditorScreen(this, state, this))
                currentTab = 0
                bottomNav.setActive(0)
            }
            SCREEN_MAP -> {
                setScreen(MapScreen(this, state, this))
                currentTab = 1
                bottomNav.setActive(1)
            }
            SCREEN_SETTINGS -> {
                setScreen(SettingsScreen(this, state, this))
                currentTab = 2
                bottomNav.setActive(2)
            }
        }
    }

    private fun switchTab(index: Int) {
        when (index) {
            0 -> showScreen(SCREEN_SEARCH)
            1 -> showScreen(SCREEN_MAP)
            2 -> showScreen(SCREEN_SETTINGS)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBack()
    }

    private fun handleBack() {
        if (cacheGate != null) {
            if (cacheGateDismissible) {
                val g = cacheGate
                cacheGate = null
                if (g != null) content.removeAllViews()
                bottomNav.visibility = View.VISIBLE
                showScreen(SCREEN_SETTINGS)
            } else {
                finishAfterTransition()
            }
            return
        }
        val p = progress
        if (p != null) {
            p.cancelFromBack()
            return
        }
        when (screenKind) {
            SCREEN_RESULTS, SCREEN_EDITOR -> showSearch()
            SCREEN_MAP, SCREEN_SETTINGS -> showSearch()
            else -> {
                if (currentTab != 0) switchTab(0) else finishAfterTransition()
            }
        }
    }

    // ---------------- Host ----------------

    override fun startSearch() {
        if (progress != null) return
        val world = RealData.world
        val overlay = ProgressOverlay(this)
        val cancelFlag = java.util.concurrent.atomic.AtomicBoolean(false)
        overlay.onCancel = {
            cancelFlag.set(true)
            overlay.dismiss {
                removeProgressView(overlay)
                toast("已取消搜索")
            }
        }
        progress = overlay
        root.addView(overlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (world == null) {
            // 内置缓存不可用：回退模拟数据（便于无 pack 的开发环境）
            overlay.onDone = {
                overlay.dismiss {
                    removeProgressView(overlay)
                    mockGenerate()
                    showResults()
                }
            }
            return
        }
        overlay.setExternal()
        Thread({
            try {
                val cancelled = { cancelFlag.get() || overlay.isCancelledFlag }
                android.util.Log.i("SlimeFinder", "search start: farm=" + state.lastSearchWasFarm +
                    " seed=" + state.seed + " version=" + BEDROCK_VERSIONS[state.versionIndex] +
                    " range=" + state.farmRange + " target=" + state.farmTarget)
                val t0 = System.currentTimeMillis()
                var lastScanned = 0L
                var lastFound = 0
                val onProgress: Progress = { st, sp, f, scanned, detail ->
                    lastScanned = scanned
                    lastFound = f
                    runOnUiThread { overlay.updateProgress(st, sp, f, scanned, detail) }
                }
                if (state.lastSearchWasFarm) {
                    val list = RealSearch.farmSearch(world, state, onProgress, cancelled, this@MainActivity)
                    android.util.Log.i("SlimeFinder", "farm results=" + list.size)
                    runOnUiThread { finishSearch(overlay, list.isEmpty(), list, t0, lastScanned) }
                } else {
                    val list = RealSearch.patternSearch(world, state, onProgress, cancelled)
                    android.util.Log.i("SlimeFinder", "pattern results=" + list.size)
                    runOnUiThread { finishSearch(overlay, list.isEmpty(), list, t0, lastScanned) }
                }
            } catch (t: Throwable) {
                android.util.Log.e("SlimeFinder", "search failed", t)
                runOnUiThread {
                    overlay.dismiss {
                        removeProgressView(overlay)
                        toast("搜索失败：" + (t.message ?: t.javaClass.simpleName))
                    }
                }
            }
        }, "real-search").start()
    }

    private fun finishSearch(overlay: ProgressOverlay, empty: Boolean, list: Any,
                             startMs: Long, scanned: Long) {
        if (overlay.isCancelledFlag) return
        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1)
        state.lastSearchMs = elapsed
        state.lastSearchScanned = scanned
        state.lastSearchSpeed = scanned * 1000.0 / elapsed
        if (state.lastSearchWasFarm) {
            @Suppress("UNCHECKED_CAST")
            state.farmResults = list as List<FarmCandidate>
            state.selectedFarm = 0
        } else {
            @Suppress("UNCHECKED_CAST")
            state.patternResults = list as List<PatternWindow>
            state.selectedPattern = 0
        }
        overlay.dismiss {
            removeProgressView(overlay)
            if (empty) toast("没有找到符合条件的结果")
            showResults()
        }
    }

    private fun mockGenerate() {
        if (state.lastSearchWasFarm) {
            state.farmResults = Mock.farmResults(state)
            state.selectedFarm = 0
        } else {
            state.patternResults = Mock.patternResults(state)
            state.selectedPattern = 0
        }
    }

    private fun removeProgressView(view: View) {
        root.removeView(view)
        if (progress === view) progress = null
    }

    override fun openPatternEditor() = showScreen(SCREEN_EDITOR)

    override fun showResults() {
        if (!state.hasResults) {
            toast("暂无结果，请先搜索")
            return
        }
        showScreen(SCREEN_RESULTS)
    }

    override fun showSearch() = showScreen(SCREEN_SEARCH)

    override fun showMap() = showScreen(SCREEN_MAP)

    override fun showSettings() = showScreen(SCREEN_SETTINGS)

    override fun showFarmOnMap(index: Int) {
        state.selectedFarm = index
        state.lastSearchWasFarm = true
        showScreen(SCREEN_MAP)
    }

    override fun showPatternOnMap(index: Int) {
        state.selectedPattern = index
        state.lastSearchWasFarm = false
        showScreen(SCREEN_MAP)
    }

    override fun toast(message: String) {
        toastHandler.removeCallbacksAndMessages(null)
        toastView?.let { root.removeView(it) }
        val tv = TextView(this)
        tv.text = message
        tv.textSize = 12f
        tv.setTextColor(Color.WHITE)
        tv.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 0f
            setColor(0xF01A241C.toInt())
        }
        tv.setPadding(dp(14), dp(9), dp(14), dp(9))
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        lp.bottomMargin = dp(74)
        root.addView(tv, lp)
        toastView = tv
        tv.alpha = 0f
        tv.translationY = dp(8).toFloat()
        tv.animate().alpha(1f).translationY(0f).setDuration(140)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        toastHandler.postDelayed({
            tv.animate().alpha(0f).translationY(dp(6).toFloat()).setDuration(140)
                .withEndAction {
                    root.removeView(tv)
                    if (toastView === tv) toastView = null
                }.start()
        }, 1700)
    }
}

/** 底部三 tab 导航（直角、深绿）。 */
class BottomNav(context: android.content.Context, private val onSelect: (Int) -> Unit) : LinearLayout(context) {

    private val labels = listOf("搜索", "地图", "设置")
    private val icons = listOf("⌕", "⌖", "≡")
    private val items = ArrayList<LinearLayout>()
    private val bars = ArrayList<View>()
    private val iconViews = ArrayList<TextView>()
    private val labelViews = ArrayList<TextView>()

    init {
        orientation = HORIZONTAL
        setBackgroundColor(C.GREEN_DARK)
        gravity = Gravity.CENTER_VERTICAL
        labels.forEachIndexed { i, label ->
            val item = LinearLayout(context)
            item.orientation = VERTICAL
            item.gravity = Gravity.CENTER
            item.isClickable = true
            item.setOnClickListener { setActive(i); onSelect(i) }
            val bar = View(context)
            bar.setBackgroundColor(0xFF9FD3B0.toInt())
            val icon = context.tv(icons[i], 15f, C.WHITE)
            icon.gravity = Gravity.CENTER
            val text = context.tv(label, 10f, 0xB3FFFFFF.toInt())
            text.gravity = Gravity.CENTER
            item.addView(bar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, context.dp(3)))
            item.addView(icon, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            item.addView(text, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, context.dp(16)))
            items.add(item)
            bars.add(bar)
            iconViews.add(icon)
            labelViews.add(text)
            addView(item, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
        setActive(0)
    }

    fun setActive(index: Int) {
        items.forEachIndexed { i, _ ->
            bars[i].visibility = if (i == index) View.VISIBLE else View.INVISIBLE
            iconViews[i].setTextColor(if (i == index) C.WHITE else 0x9FFFFFFF.toInt())
            labelViews[i].setTextColor(if (i == index) C.WHITE else 0x9FFFFFFF.toInt())
        }
    }
}
