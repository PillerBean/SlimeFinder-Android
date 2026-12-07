package com.pillerbean.slimefinder

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * 启动缓存门禁 / 缓存管理页：
 *  - 启动时强制校验内部缓存，校验通过前不进入主界面；
 *  - 玩家可在启动时直接选择档位：1024/4096 为内置包（即时），
 *    16384/65536 由设备端 MT19937 本地生成（耗时/存储随档位增大，存储不足则灰显）；
 *  - 构建更大的缓存会提升可选搜索档位。
 */
class CacheSetupScreen(
    context: Context,
    private val manager: CacheManager,
    private val canDismiss: Boolean,
    private val onReady: (SlimeWorld) -> Unit,
    private val onDismiss: () -> Unit
) : LinearLayout(context) {

    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var progressText: TextView
    private lateinit var buildButton: TextView
    private val tierButtons = LinkedHashMap<Int, TextView>()
    private var selectedTier = 0
    private var verifying = false
    private var validActiveTier = 0

    init {
        orientation = VERTICAL
        setBackgroundColor(C.BG)

        // 顶栏
        val bar = LinearLayout(context)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
        bar.setBackgroundColor(C.BG)
        if (canDismiss) {
            val back = context.iconButton("‹") { onDismiss() }
            bar.addView(back)
        }
        val title = context.tv("缓存准备", 18f, C.INK, bold = true)
        if (canDismiss) title.setPadding(context.dp(8), 0, 0, 0)
        bar.addView(title)
        val sp = View(context)
        bar.addView(sp, LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(context.badge("强制校验", C.GREEN, C.GREEN_SOFT))
        addView(bar)

        val (scroll, col) = context.scrollColumn()
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val statusCard = context.card()
        statusCard.addView(context.tv("缓存状态", 13f, C.INK, bold = true))
        statusText = context.tv("正在检查缓存…", 10.5f, C.INK2)
        statusText.setPadding(0, context.dp(6), 0, 0)
        statusCard.addView(statusText)
        progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal)
        progressBar.max = 100
        progressBar.progress = 0
        progressBar.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, context.dp(6)).apply {
            topMargin = context.dp(8)
        }
        statusCard.addView(progressBar)
        progressText = context.tv("", 9.5f, C.INK3)
        progressText.setPadding(0, context.dp(4), 0, 0)
        statusCard.addView(progressText)
        col.addView(statusCard, cardLayoutParams())

        val tierCard = context.card()
        tierCard.addView(context.tv("选择缓存档位", 13f, C.INK, bold = true))
        tierCard.addView(context.helper(
            "启动时先校验缓存才能使用。±1024/±4096 由 APK 内置包即时构建；" +
                "±16384/±65536 由设备本地生成（耗时和存储随档位增大），构建成功后会解锁对应搜索档位。"))
        manager.tiers().forEach { t ->
            val btn = context.outlineButton("") { }
            btn.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, context.dp(42)).apply {
                topMargin = context.dp(7)
            }
            btn.text = tierLabel(t)
            val can = manager.canBuild(t.radius)
            btn.isEnabled = can && !verifying
            if (!can) btn.alpha = 0.35f
            btn.setOnClickListener {
                if (verifying) return@setOnClickListener
                if (!manager.canBuild(t.radius)) {
                    android.widget.Toast.makeText(context,
                        "内部存储不足，无法生成 ±${t.radius} 缓存（约需 ${t.estimatedBytes / 1048576} MB）",
                        android.widget.Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                selectTier(t.radius)
            }
            tierButtons[t.radius] = btn
            tierCard.addView(btn)
        }
        val freeMb = try { manager.cacheDir.usableSpace / 1048576 } catch (t: Throwable) { 0 }
        tierCard.addView(context.helper("内部存储可用约 $freeMb MB。±16384 约需 5–10 分钟 / 70 MB；±65536 约 1.1 GB / 1.5–2.5 小时（耗时随设备差异较大），建议仅在存储充足时选择。"))
        tierCard.addView(context.helper("同一时间只保留一个档位缓存文件；切换档位会重新构建。"))
        col.addView(tierCard, cardLayoutParams())

        buildButton = context.primaryButton("构建并启用所选档位") { buildSelected() }
        buildButton.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, context.dp(46)).apply {
            topMargin = context.dp(10)
        }
        buildButton.isEnabled = false
        buildButton.alpha = 0.5f
        col.addView(buildButton)
        col.addView(context.endHint())

        // 默认：已激活档位；否则推荐 ±4096（内置、速度快）
        val active = manager.activeTier()
        selectedTier = if (active > 0 && manager.canBuild(active)) active
        else if (manager.canBuild(CacheManager.TIER_4096)) CacheManager.TIER_4096
        else manager.tiers().firstOrNull { manager.canBuild(it.radius) }?.radius ?: 0
        refreshTierButtons()
        checkOnStart()
    }

    private fun tierLabel(t: CacheManager.Tier): String {
        val built = manager.packFile(t.radius).exists() && t.radius == validActiveTier
        val current = if (built) " · 当前" else if (manager.packFile(t.radius).exists()) " · 已构建" else ""
        return "${t.label} · ${t.sizeText} · ${t.note}$current"
    }

    private fun selectTier(radius: Int) {
        if (verifying) return
        selectedTier = radius
        refreshTierButtons()
    }

    private fun refreshTierButtons() {
        tierButtons.forEach { (radius, btn) ->
            val t = manager.tier(radius)
            btn.text = tierLabel(t)
            val can = manager.canBuild(radius)
            btn.isEnabled = can && !verifying
            btn.alpha = when {
                !can -> 0.3f
                radius == selectedTier -> 1f
                else -> 0.72f
            }
            btn.background = if (radius == selectedTier) outlineBg(C.GREEN) else outlineBg(C.LINE)
            btn.setTextColor(if (radius == selectedTier) C.GREEN else C.INK)
        }
        val sel = manager.tiers().firstOrNull { it.radius == selectedTier }
        val can = sel != null && !verifying && manager.canBuild(selectedTier)
        buildButton.isEnabled = can
        buildButton.alpha = if (can) 1f else 0.45f
        buildButton.text = when {
            sel == null -> "构建并启用所选档位"
            sel.hasAsset -> "构建并启用 ${sel.label} 缓存"
            else -> "生成并启用 ${sel.label} 缓存（${sel.note}）"
        }
    }

    private fun outlineBg(color: Int) = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        cornerRadius = 0f
        setColor(C.WHITE)
        setStroke(1, color)
    }

    private fun setBusy(busy: Boolean, text: String) {
        verifying = busy
        progressBar.visibility = if (busy) View.VISIBLE else View.INVISIBLE
        refreshTierButtons()
        statusText.text = text
    }

    private fun checkOnStart() {
        setBusy(true, "正在校验已构建缓存…")
        Thread {
            val tier = manager.activeTier()
            var ok = false
            if (tier > 0 && manager.packFile(tier).isFile) {
                ok = manager.verify(manager.packFile(tier)) { p ->
                    post {
                        progressBar.progress = p
                        progressText.text = "校验中 $p%"
                    }
                }
            }
            var world: SlimeWorld? = null
            if (ok) world = manager.openActive()
            post {
                progressBar.progress = 100
                if (ok && world != null) {
                    validActiveTier = tier
                    progressText.text = "校验通过 · ±$tier 区块"
                    setBusy(false, "当前缓存 ±$tier 区块已就绪（CRC 全量校验通过）")
                    refreshTierButtons()
                    if (!canDismiss) {
                        onReady(world)
                    }
                } else {
                    validActiveTier = 0
                    progressBar.progress = 0
                    progressText.text = ""
                    val why = if (tier > 0) "当前缓存校验失败（不完整或已损坏），请重新构建/修补。" else
                        "首次使用尚未构建缓存：请选择档位并构建。"
                    setBusy(false, why)
                }
            }
        }.start()
    }

    private fun buildSelected() {
        val radius = selectedTier
        if (radius <= 0) return
        val t = manager.tier(radius)
        if (!t.hasAsset) {
            val freeMb = try { manager.cacheDir.usableSpace / 1048576 } catch (e: Throwable) { 0 }
            android.app.AlertDialog.Builder(context)
                .setTitle("生成 ±${t.radius} 缓存？")
                .setMessage("该档位需要设备本地生成：预计耗时 ${t.note}，占用约 ${t.estimatedBytes / 1048576} MB，生成期间请保持屏幕开启并不要退出应用。\n\n当前内部存储可用约 $freeMb MB。")
                .setPositiveButton("开始生成") { _, _ -> startBuild(radius) }
                .setNegativeButton("取消", null)
                .show()
            return
        }
        startBuild(radius)
    }

    private fun startBuild(radius: Int) {
        val t = manager.tier(radius)
        if (!t.hasAsset) {
            try {
                (context as? android.app.Activity)?.window?.addFlags(
                    android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } catch (ignore: Throwable) {
            }
        }
        setBusy(true, if (t.hasAsset) "正在构建 ±$radius 缓存…" else "正在生成 ±$radius 缓存（预计 ${t.note}）…")
        progressBar.progress = 0
        progressText.text = "0%"
        Thread {
            val world = manager.build(radius) { p ->
                post {
                    progressBar.progress = p
                    progressText.text = (if (t.hasAsset) "构建中 " else "生成中 ") + "$p%"
                }
            }
            post {
                try {
                    (context as? android.app.Activity)?.window?.clearFlags(
                        android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } catch (ignore: Throwable) {
                }
                if (world != null) {
                    validActiveTier = radius
                    progressBar.progress = 100
                    progressText.text = "完成 · ±$radius 区块"
                    setBusy(false, "缓存构建完成并已启用（CRC 全量校验通过）")
                    onReady(world)
                } else {
                    progressBar.progress = 0
                    progressText.text = ""
                    setBusy(false, "构建失败：" + (manager.lastError.ifBlank { "未知错误" }))
                }
            }
        }.start()
    }

    private fun cardLayoutParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = context.dp(10) }
}
