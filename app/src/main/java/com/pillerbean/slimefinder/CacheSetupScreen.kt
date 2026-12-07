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
 *  - 玩家选择档位（1024/4096/16384/65536，未内置缓存包的档位灰显）构建/修补缓存；
 *  - 从设置进入（canDismiss=true）时可切换已构建档位。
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
        val badge = context.badge("强制校验", C.GREEN, C.GREEN_SOFT)
        bar.addView(badge)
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
        tierCard.addView(context.helper("首次使用需要先构建缓存；启动时会全量校验 CRC，校验通过前不能使用。构建会复制 APK 内置缓存包到应用内部存储。"))
        manager.tiers().forEach { t ->
            val btn = context.outlineButton("") { if (t.available) selectTier(t.radius) }
            btn.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, context.dp(40)).apply {
                topMargin = context.dp(7)
            }
            btn.text = tierLabel(t)
            btn.isEnabled = t.available
            if (!t.available) {
                btn.alpha = 0.35f
                btn.setOnClickListener {
                    android.widget.Toast.makeText(context,
                        "±${t.radius} 缓存包未内置（约 ${if (t.radius >= 65536) "1 GiB" else "较大"}），该档位暂不可构建",
                        android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            tierButtons[t.radius] = btn
            tierCard.addView(btn)
        }
        tierCard.addView(context.helper("±65536 缓存约 1 GiB，当前版本未内置对应缓存包，档位按钮灰显并拒绝选中。"))
        tierCard.addView(context.helper("同一时间只保留一个档位缓存文件（节省内部存储）；切换档位会重新构建。"))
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

        // 默认选中：已激活档位（若可用），否则第一个可构建档位
        val active = manager.activeTier()
        selectedTier = if (active > 0) active
        else manager.tiers().filter { it.available }.maxByOrNull { it.radius }?.radius ?: 0
        refreshTierButtons()

        checkOnStart()
    }

    private fun tierLabel(t: CacheManager.Tier): String {
        val current = if (t.radius == validActiveTier) " · 当前" else ""
        val state = if (t.available) (if (t.radius == manager.activeTier() &&
                    manager.packFile(t.radius).exists()) " · 已构建" else " · 可构建") else " · 未内置"
        return "${t.label} · ${t.sizeText}$state$current"
    }

    private fun selectTier(radius: Int) {
        if (verifying) return
        selectedTier = radius
        refreshTierButtons()
    }

    private fun refreshTierButtons() {
        val can = !verifying && selectedTier > 0 &&
            manager.tiers().firstOrNull { it.radius == selectedTier }?.available == true
        tierButtons.forEach { (radius, btn) ->
            val t = manager.tier(radius)
            btn.text = tierLabel(t)
            btn.isEnabled = t.available && !verifying
            btn.alpha = when {
                !t.available -> 0.35f
                radius == selectedTier -> 1f
                else -> 0.75f
            }
            btn.background = outlineBg(if (radius == selectedTier) C.GREEN else C.LINE)
            btn.setTextColor(if (radius == selectedTier) C.GREEN else C.INK)
        }
        buildButton.isEnabled = can
        buildButton.alpha = if (can) 1f else 0.45f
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
                        // 启动门禁：校验通过后直接进入
                        onReady(world)
                    }
                } else {
                    validActiveTier = 0
                    progressBar.progress = 0
                    progressText.text = ""
                    val why = if (tier > 0) "当前缓存校验失败（不完整或已损坏），请重新构建/修补。" else
                        "首次使用尚未构建缓存。"
                    setBusy(false, why)
                    refreshTierButtons()
                }
            }
        }.start()
    }

    private fun buildSelected() {
        val radius = selectedTier
        if (radius <= 0) return
        setBusy(true, "正在构建 ±$radius 缓存…")
        progressBar.progress = 0
        progressText.text = "0%"
        Thread {
            val world = manager.build(radius) { p ->
                post {
                    progressBar.progress = p
                    progressText.text = "构建中 $p%"
                }
            }
            post {
                if (world != null) {
                    validActiveTier = radius
                    progressBar.progress = 100
                    progressText.text = "构建完成 · ±$radius 区块"
                    setBusy(false, "缓存构建完成并已启用（CRC 全量校验通过）")
                    refreshTierButtons()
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
