package com.qipanovo.liquidglasskeyboard

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

class GlassKeyboardView(context: Context, private val host: Host) : View(context) {

    interface Host {
        fun onLanguageChanged(chinese: Boolean)
        fun onCandidateSelected(word: String)
        fun onText(text: String)
        fun onBackspace()
        fun onEnter()
        fun onOpenSettings()
        fun onOpenClipboard()
        fun onOpenTranslate()
        fun onTranslate(source: String, lang: String)
        fun onPaste(text: String)
    }

    private var candidates: List<String> = emptyList()
    private var candidateTouch = false

    fun setCandidates(list: List<String>) {
        candidates = list.take(4)
        invalidate()
    }

    companion object {
        private val PREFS_KEYS = setOf(
            "opacity", "height", "corner", "text_size", "theme_mode",
            "vibrate", "sound", "show_border", "show_shadow",
            "long_press_delete", "show_background"
        )
    }

    private data class Key(
        val label: String,
        val action: String,
        val weight: Float = 1f,
        val textSizeSp: Float = 17f
    )

    private data class KeyRect(
        val bubble: RectF,
        val hit: RectF,
        val key: Key,
        val radius: Float,
        val isRound: Boolean
    )

    private data class PanelButton(
        val rect: RectF,
        val action: String,
        val label: String,
        val active: Boolean = false
    )

    private val letterRows: List<List<Key>> = listOf(
        "qwertyuiop".map { Key(it.toString(), it.toString()) },
        "asdfghjkl".map { Key(it.toString(), it.toString()) },
        listOf(
            Key("⇧", "SHIFT", 1f, 17f),
            Key("z", "z"), Key("x", "x"), Key("c", "c"),
            Key("v", "v"), Key("b", "b"), Key("n", "n"), Key("m", "m"),
            Key("⌫", "BACK", 1f, 17f)
        ),
        listOf(
            Key("⚙", "SETTINGS", 0.95f, 16f),
            Key("?123", "SYMBOL", 1.05f, 11f),
            Key("📋", "CLIPBOARD", 0.95f, 15f),
            Key("译", "TRANSLATE", 0.95f, 14f),
            Key("中/EN", "LANG", 1.05f, 10f),
            Key("空格", "SPACE", 1.75f, 12f),
            Key("↵", "ENTER", 1.15f, 17f)
        )
    )

    private val symbolRows: List<List<Key>> = listOf(
        "1234567890".map { Key(it.toString(), it.toString()) },
        listOf("-", "=", "/", ":", ";", "(", ")", "¥", "&", "@").map { Key(it, it) },
        listOf(".", ",", "?", "!", "'", "\"", "#", "%", "*", "+").map { Key(it, it) },
        listOf(
            Key("⚙", "SETTINGS", 0.95f, 16f),
            Key("ABC", "LETTER", 1.05f, 11f),
            Key("📋", "CLIPBOARD", 0.95f, 15f),
            Key("译", "TRANSLATE", 0.95f, 14f),
            Key("空格", "SPACE", 1.6f, 12f),
            Key("⌫", "BACK", 1.15f, 17f)
        )
    )

    private val prefs = context.getSharedPreferences("glass_keyboard", Context.MODE_PRIVATE)

    private var opacity = 82
    private var keyboardHeightDp = 270
    private var cornerDp = 11
    private var baseTextSizeSp = 18
    private var themeMode = 1
    private var vibrateEnabled = true
    private var soundEnabled = false
    private var showBorder = true
    private var showShadow = true
    private var longPressDelete = true
    private var showBackground = true

    private var shiftOn = false
    private var symbolMode = false
    private var languageZh = true

    private var panelMode = 0 // 0 键盘, 1 剪贴板, 2 翻译
    private var panelSource = ""
    private var panelResult = ""
    private var panelStatus = ""
    private var translateLang = "en"
    private var panelDownAction: String? = null
    private val panelButtons = ArrayList<PanelButton>()

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bottomShadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }
    private val boarderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.8f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x44000000
    }
    private val panelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(14f)
    }
    private val panelTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(18f)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val buttonTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = dp(14f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private var bgShader: Shader? = null
    private var sheenShader: Shader? = null
    private var bottomShadeShader: Shader? = null

    private val keyRects = ArrayList<KeyRect>()
    private var downAction: String? = null
    private var downRect: KeyRect? = null
    private var backRepeated = false

    private val handler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null

    private val prefListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in PREFS_KEYS) reloadPrefs()
        }

    init {
        setBackgroundColor(Color.TRANSPARENT)
        isClickable = true
        reloadPrefs()
    }

    fun reloadPrefs() {
        opacity = prefs.getInt("opacity", 82).coerceIn(30, 100)
        keyboardHeightDp = prefs.getInt("height", 270).coerceIn(220, 420)
        cornerDp = prefs.getInt("corner", 11).coerceIn(4, 24)
        baseTextSizeSp = prefs.getInt("text_size", 18).coerceIn(12, 24)
        themeMode = prefs.getInt("theme_mode", 1)
        vibrateEnabled = prefs.getBoolean("vibrate", true)
        soundEnabled = prefs.getBoolean("sound", false)
        showBorder = prefs.getBoolean("show_border", true)
        showShadow = prefs.getBoolean("show_shadow", true)
        longPressDelete = prefs.getBoolean("long_press_delete", true)
        showBackground = prefs.getBoolean("show_background", true)

        if (width > 0 && height > 0) {
            rebuildShaders(width, height)
            rebuildLayout(width, height)
        }
        requestLayout()
        invalidate()
    }

    fun showClipboard(text: String) {
        panelMode = 1
        panelSource = text
        panelResult = ""
        panelStatus = if (text.isBlank()) "剪贴板为空" else ""
        requestLayout()
        invalidate()
    }

    fun showTranslate(source: String) {
        panelMode = 2
        panelSource = source.trim()
        panelResult = ""
        translateLang = if (containsChinese(panelSource)) "en" else "zh-CN"
        panelStatus = if (panelSource.isBlank()) "没有可翻译的文字" else ""
        requestLayout()
        invalidate()
    }

    fun setTranslateLoading() {
        panelStatus = "翻译中…"
        invalidate()
    }

    fun showTranslateResult(result: String) {
        panelResult = result
        panelStatus = ""
        invalidate()
    }

    fun showTranslateError(msg: String) {
        panelStatus = msg
        invalidate()
    }

    fun closePanel() {
        panelMode = 0
        panelSource = ""
        panelResult = ""
        panelStatus = ""
        downAction = null
        downRect = null
        panelDownAction = null
        if (width > 0 && height > 0) rebuildLayout(width, height)
        requestLayout()
        invalidate()
    }

    private fun containsChinese(s: String): Boolean {
        for (c in s) {
            if (c in '\u4e00'..'\u9fff') return true
        }
        return false
    }

    private fun isDarkTheme(): Boolean {
        return when (themeMode) {
            0 -> false
            1 -> true
            else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).let {
            if (it > 0) it else resources.displayMetrics.widthPixels
        }
        val desiredHeight = dp(keyboardHeightDp.toFloat()).toInt()
        val height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY &&
            MeasureSpec.getSize(heightMeasureSpec) > desiredHeight
        ) {
            desiredHeight
        } else {
            resolveSize(desiredHeight, heightMeasureSpec)
        }
        setMeasuredDimension(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShaders(w, h)
        rebuildLayout(w, h)
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        reloadPrefs()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        reloadPrefs()
    }

    override fun onDetachedFromWindow() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        stopRepeatDelete()
        super.onDetachedFromWindow()
    }

    private fun alphaFactor(): Float = opacity / 100f
    private fun keyAlphaFactor(): Float = (0.42f + 0.58f * alphaFactor()).coerceIn(0.42f, 1f)

    private fun withAlpha(color: Int, factor: Float): Int {
        val a = (Color.alpha(color) * factor).toInt().coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun rebuildShaders(w: Int, h: Int) {
        val f = alphaFactor()
        val dark = isDarkTheme()

        if (dark) {
            bgShader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(
                    withAlpha(0x80303B49.toInt(), f),
                    withAlpha(0x66242D38.toInt(), f),
                    withAlpha(0x80374252.toInt(), f)
                ),
                null, Shader.TileMode.CLAMP
            )
            sheenShader = LinearGradient(
                0f, 0f, w.toFloat(), h * 0.65f,
                intArrayOf(0x66FFFFFF, 0x18FFFFFF, 0x00FFFFFF),
                null, Shader.TileMode.CLAMP
            )
            bottomShadeShader = LinearGradient(
                0f, h * 0.74f, 0f, h.toFloat(),
                intArrayOf(0x00000000, 0x44000000),
                null, Shader.TileMode.CLAMP
            )
            boarderPaint.color = 0x99FFFFFF.toInt()
            textPaint.color = Color.WHITE
            textPaint.clearShadowLayer()
            shadowPaint.color = 0x55000000
            panelTextPaint.color = 0xFFF1F5FA.toInt()
            panelTitlePaint.color = 0xFFFFFFFF.toInt()
            buttonTextPaint.color = 0xFFFFFFFF.toInt()
        } else {
            bgShader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(
                    withAlpha(0xB8D8E0EA.toInt(), f),
                    withAlpha(0x8893A9C0.toInt(), f),
                    withAlpha(0xB8C7D3E0.toInt(), f)
                ),
                null, Shader.TileMode.CLAMP
            )
            sheenShader = LinearGradient(
                0f, 0f, w.toFloat(), h * 0.65f,
                intArrayOf(0x88FFFFFF.toInt(), 0x26FFFFFF, 0x00FFFFFF),
                null, Shader.TileMode.CLAMP
            )
            bottomShadeShader = LinearGradient(
                0f, h * 0.74f, 0f, h.toFloat(),
                intArrayOf(0x00000000, 0x33000000),
                null, Shader.TileMode.CLAMP
            )
            boarderPaint.color = 0xCCFFFFFF.toInt()
            textPaint.color = 0xFF17212D.toInt()
            textPaint.setShadowLayer(dp(1f), 0f, dp(0.5f), 0x66FFFFFF.toInt())
            shadowPaint.color = 0x33000000
            panelTextPaint.color = 0xFF17212D.toInt()
            panelTitlePaint.color = 0xFF0F1822.toInt()
            buttonTextPaint.color = 0xFF0F1822.toInt()
        }
    }

    private fun rebuildLayout(w: Int, h: Int) {
        keyRects.clear()
        panelButtons.clear()
        if (w <= 0 || h <= 0) return

        if (panelMode != 0) {
            layoutPanel(w, h)
            return
        }

        val pad = dp(8f)
        val top = dp(42f)
        val bottom = dp(10f)
        val rowGap = dp(8f)
        val keyGap = dp(3f)
        val rowHeight = (h - top - bottom - rowGap * 3f) / 4f
        val availableWidth = w - pad * 2f
        val currentRows = if (symbolMode) symbolRows else letterRows

        currentRows.forEachIndexed { rowIndex, row ->
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val unit = (availableWidth - keyGap * (row.size - 1)) / totalWeight
            var x = pad
            val y = top + rowIndex * (rowHeight + rowGap)

            row.forEach { key ->
                val cellW = unit * key.weight
                val cx = x + cellW / 2f
                val cy = y + rowHeight / 2f
                val singleChar = key.label.length == 1 && key.action != "SPACE"

                val bubbleW: Float
                val bubbleH: Float
                val isRound: Boolean

                if (singleChar) {
                    val d = min(cellW * 0.92f, rowHeight * 0.72f)
                    bubbleW = d
                    bubbleH = d
                    isRound = true
                } else {
                    val bh = rowHeight * 0.62f
                    val bw = min(cellW * 0.92f, max(bh * 1.2f, bh * key.weight * 1.15f))
                    bubbleW = bw
                    bubbleH = bh
                    isRound = false
                }

                val bubble = RectF(
                    cx - bubbleW / 2f, cy - bubbleH / 2f,
                    cx + bubbleW / 2f, cy + bubbleH / 2f
                )
                val hit = RectF(bubble).apply { inset(-dp(3f), -dp(3f)) }
                val radius = min(bubbleW, bubbleH) / 2f
                keyRects.add(KeyRect(bubble, hit, key, radius, isRound))
                x += cellW + keyGap
            }
        }
    }

    private fun layoutPanel(w: Int, h: Int) {
        val pad = dp(14f)
        val gap = dp(8f)
        val btnH = dp(40f)
        val btnY = h - pad - btnH

        if (panelMode == 1) {
            val bw = (w - pad * 2f - gap * 2f) / 3f
            panelButtons.add(PanelButton(RectF(pad, btnY, pad + bw, btnY + btnH), "PASTE_CLIP", "粘贴"))
            panelButtons.add(
                PanelButton(
                    RectF(pad + bw + gap, btnY, pad + bw * 2 + gap * 2, btnY + btnH),
                    "CLIP_TRANS", "翻译"
                )
            )
            panelButtons.add(
                PanelButton(
                    RectF(pad + bw * 2 + gap * 2, btnY, w - pad, btnY + btnH),
                    "BACK_KB", "返回键盘"
                )
            )
        } else if (panelMode == 2) {
            val bw = (w - pad * 2f - gap * 2f) / 3f
            panelButtons.add(
                PanelButton(
                    RectF(pad, btnY, pad + bw, btnY + btnH),
                    "DO_TRANS", "翻译"
                )
            )
            panelButtons.add(
                PanelButton(
                    RectF(pad + bw + gap, btnY, pad + bw * 2 + gap * 2, btnY + btnH),
                    "PASTE_TRANS", "粘贴结果"
                )
            )
            panelButtons.add(
                PanelButton(
                    RectF(pad + bw * 2 + gap * 2, btnY, w - pad, btnY + btnH),
                    "BACK_KB", "返回键盘"
                )
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val bgRadius = dp((cornerDp + 15).toFloat())
        if (showBackground) {
            bgPaint.shader = bgShader
            canvas.drawRoundRect(0f, 0f, w, h, bgRadius, bgRadius, bgPaint)

            sheenPaint.shader = sheenShader
            canvas.drawRoundRect(
                dp(2f), dp(2f), w - dp(2f), h * 0.72f,
                bgRadius - dp(2f), bgRadius - dp(2f), sheenPaint
            )

            bottomShadePaint.shader = bottomShadeShader
            canvas.drawRoundRect(
                dp(2f), h * 0.74f, w - dp(2f), h - dp(2f),
                bgRadius - dp(2f), bgRadius - dp(2f), bottomShadePaint
            )

            if (showBorder) {
                canvas.drawRoundRect(
                    dp(2f), dp(2f), w - dp(2f), h - dp(2f),
                    bgRadius - dp(1f), bgRadius - dp(1f), boarderPaint
                )
            }
        }

        if (panelMode != 0) {
            drawPanel(canvas, w, h)
            return
        }

        val dark = isDarkTheme()
        val f = keyAlphaFactor()
        val textScale = baseTextSizeSp / 18f
        if (candidates.isNotEmpty()) {
            textPaint.textSize = dp(16f)
            textPaint.color = if (dark) Color.WHITE else Color.BLACK
            textPaint.textAlign = Paint.Align.CENTER
            candidates.forEachIndexed { index, word ->
                canvas.drawText(word, w * (index + 0.5f) / 4f, dp(27f), textPaint)
            }
        }

        keyRects.forEach { kr ->
            val rect = kr.bubble
            val isActive = downRect === kr
            val cx = rect.centerX()
            val cy = rect.centerY()
            val r = max(rect.width(), rect.height()) * 0.62f

            if (showShadow) {
                val sr = RectF(rect).apply { offset(0f, dp(2.5f)) }
                canvas.drawRoundRect(
                    sr, kr.radius, kr.radius, shadowPaint
                )
            }

            val colors = if (dark) {
                if (isActive) {
                    intArrayOf(
                        0xDDD9F4FF.toInt(),
                        0x995C82A5.toInt(),
                        0xCC294055.toInt(),
                        0xEE16202B.toInt()
                    )
                } else {
                    intArrayOf(
                        withAlpha(0xBBFFFFFF.toInt(), f),
                        withAlpha(0x55CBE4FF.toInt(), f),
                        withAlpha(0x554C6680.toInt(), f),
                        withAlpha(0x7718232F.toInt(), f)
                    )
                }
            } else {
                if (isActive) {
                    intArrayOf(
                        0xFFFFFFFF.toInt(),
                        0xCCD6E8F8.toInt(),
                        0x997D9AB6.toInt(),
                        0xBB40556B.toInt()
                    )
                } else {
                    intArrayOf(
                        withAlpha(0xEEFFFFFF.toInt(), f),
                        withAlpha(0x77DCECFA.toInt(), f),
                        withAlpha(0x556E8BA8.toInt(), f),
                        withAlpha(0x77394E65.toInt(), f)
                    )
                }
            }

            bubbleFillPaint.shader = RadialGradient(
                cx - rect.width() * 0.22f,
                cy - rect.height() * 0.26f,
                r,
                colors,
                floatArrayOf(0f, 0.34f, 0.76f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, kr.radius, kr.radius, bubbleFillPaint)

            // 左上水珠高光
            val hlRadius = min(rect.width(), rect.height()) * 0.26f
            bubbleHighlightPaint.shader = RadialGradient(
                cx - rect.width() * 0.2f,
                cy - rect.height() * 0.22f,
                hlRadius,
                intArrayOf(0xEEFFFFFF.toInt(), 0x44FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(
                cx - rect.width() * 0.2f,
                cy - rect.height() * 0.22f,
                hlRadius,
                bubbleHighlightPaint
            )

            // 边缘液态折射描边
            if (showBorder) {
                bubbleEdgePaint.shader = LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    intArrayOf(
                        0xEEFFFFFF.toInt(),
                        0x44FFFFFF,
                        0x33C4EEFF.toInt(),
                        0x88FFFFFF.toInt()
                    ),
                    null, Shader.TileMode.CLAMP
                )
                bubbleEdgePaint.strokeWidth = dp(1.4f)
                canvas.drawRoundRect(rect, kr.radius, kr.radius, bubbleEdgePaint)

                // 底部内侧折射光
                bubbleEdgePaint.shader = null
                bubbleEdgePaint.color = 0x33FFFFFF
                val inner = RectF(rect).apply { inset(dp(2f), dp(2f)) }
                val innerRadius = max(0f, kr.radius - dp(2f))
                canvas.drawRoundRect(inner, innerRadius, innerRadius, bubbleEdgePaint)
            }

            val label = when (kr.key.action) {
                "SHIFT" -> "⇧"
                "SPACE" -> "空格"
                "ENTER" -> "↵"
                "SETTINGS" -> "⚙"
                "SYMBOL" -> "?123"
                "LETTER" -> "ABC"
                "LANG" -> if (languageZh) "中/EN" else "EN/中"
                "CLIPBOARD" -> "📋"
                "TRANSLATE" -> "译"
                else -> if (!symbolMode && shiftOn && kr.key.label.length == 1 &&
                    kr.key.label[0] in 'a'..'z'
                ) kr.key.label.uppercase() else kr.key.label
            }

            textPaint.textSize = dp((kr.key.textSizeSp * textScale).coerceAtLeast(8f))
            val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(label, cx, baseline, textPaint)
        }
    }

    private fun drawPanel(canvas: Canvas, w: Float, h: Float) {
        val pad = dp(14f)
        val dark = isDarkTheme()
        val title = if (panelMode == 1) "剪贴板" else "快捷翻译"
        panelTitlePaint.textAlign = Paint.Align.LEFT
        canvas.drawText(title, pad, dp(30f), panelTitlePaint)

        if (panelMode == 1) {
            drawWrappedText(
                canvas, panelSource.ifBlank { "（空）" },
                pad, dp(52f), w - pad * 2f, dp(14f), 5, panelTextPaint
            )
            if (panelStatus.isNotEmpty()) {
                panelTextPaint.color = if (dark) 0xFFB8C7D9.toInt() else 0xFF54687C.toInt()
                canvas.drawText(panelStatus, pad, dp(52f) + dp(20f), panelTextPaint)
                panelTextPaint.color = if (dark) 0xFFF1F5FA.toInt() else 0xFF17212D.toInt()
            }
        } else {
            panelTextPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("原文：", pad, dp(56f), panelTextPaint)
            var y = drawWrappedText(
                canvas, panelSource.ifBlank { "（无）" },
                pad, dp(76f), w - pad * 2f, dp(14f), 3, panelTextPaint
            )
            y += dp(10f)

            // 语言选择胶囊
            val langs = listOf("zh-CN" to "中文", "en" to "英文", "ja" to "日语", "ko" to "韩语")
            val lw = dp(54f)
            val lh = dp(28f)
            var lx = pad
            langs.forEach { (code, label) ->
                val rect = RectF(lx, y, lx + lw, y + lh)
                val active = translateLang == code
                buttonPaint.shader = null
                buttonPaint.color = if (active) {
                    if (dark) 0xAA80CFFF.toInt() else 0xAA3B82C4.toInt()
                } else {
                    if (dark) 0x33FFFFFF else 0x44FFFFFF
                }
                canvas.drawRoundRect(rect, lh / 2f, lh / 2f, buttonPaint)
                buttonTextPaint.textAlign = Paint.Align.CENTER
                buttonTextPaint.textSize = dp(12f)
                buttonTextPaint.color = if (active) Color.WHITE else {
                    if (dark) 0xFFEAF2FA.toInt() else 0xFF17212D.toInt()
                }
                val baseline = rect.centerY() - (buttonTextPaint.descent() + buttonTextPaint.ascent()) / 2f
                canvas.drawText(label, rect.centerX(), baseline, buttonTextPaint)
                lx += lw + dp(6f)
            }
            y += lh + dp(12f)

            panelTextPaint.textAlign = Paint.Align.LEFT
            panelTextPaint.textSize = dp(14f)
            panelTextPaint.color = if (dark) 0xFFF1F5FA.toInt() else 0xFF17212D.toInt()
            canvas.drawText("译文：", pad, y, panelTextPaint)
            if (panelResult.isNotBlank()) {
                drawWrappedText(
                    canvas, panelResult, pad, y + dp(20f),
                    w - pad * 2f, dp(14f), 3, panelTextPaint
                )
            } else if (panelStatus.isNotBlank()) {
                val oldColor = panelTextPaint.color
                panelTextPaint.color = if (dark) 0xFFB8C7D9.toInt() else 0xFF54687C.toInt()
                canvas.drawText(panelStatus, pad, y + dp(20f), panelTextPaint)
                panelTextPaint.color = oldColor
            }
        }

        // 底部按钮
        panelButtons.forEach { btn ->
            val r = btn.rect
            val activeDown = panelDownAction == btn.action
            buttonPaint.shader = null
            buttonPaint.color = if (activeDown) {
                if (dark) 0xAA80CFFF.toInt() else 0xAA3B82C4.toInt()
            } else {
                if (dark) 0x664A627A.toInt() else 0x99FFFFFF.toInt()
            }
            canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, buttonPaint)

            buttonPaint.style = Paint.Style.STROKE
            buttonPaint.strokeWidth = dp(1.2f)
            buttonPaint.color = 0x99FFFFFF.toInt()
            canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, buttonPaint)
            buttonPaint.style = Paint.Style.FILL

            buttonTextPaint.textAlign = Paint.Align.CENTER
            buttonTextPaint.textSize = dp(14f)
            buttonTextPaint.color = if (activeDown) Color.WHITE else {
                if (dark) 0xFFFFFFFF.toInt() else 0xFF17212D.toInt()
            }
            val baseline = r.centerY() - (buttonTextPaint.descent() + buttonTextPaint.ascent()) / 2f
            canvas.drawText(btn.label, r.centerX(), baseline, buttonTextPaint)
        }
    }

    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        x: Float,
        startY: Float,
        maxWidth: Float,
        textSize: Float,
        maxLines: Int,
        paint: Paint
    ): Float {
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = textSize
        val lineHeight = textSize * 1.35f
        var y = startY
        var line = 0
        val paragraphs = text.split("\n")
        for (p in paragraphs) {
            var remaining = p
            while (remaining.isNotEmpty() && line < maxLines) {
                var count = paint.breakText(remaining, true, maxWidth, null)
                if (count <= 0) count = 1
                if (count < remaining.length && line == maxLines - 1) {
                    count = max(0, count - 1)
                }
                val part = remaining.substring(0, count) +
                        if (count < remaining.length) "…" else ""
                canvas.drawText(part, x, y, paint)
                remaining = remaining.substring(count)
                y += lineHeight
                line++
                if (part.endsWith("…")) break
            }
            if (line >= maxLines) break
        }
        return y
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (panelMode != 0) {
            return handlePanelTouch(event)
        }

        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.y < dp(40f)) {
            candidateTouch = candidates.isNotEmpty()
        }
        if (candidateTouch) {
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val index = (event.x / (width / 4f)).toInt()
                if (event.y < dp(40f)) candidates.getOrNull(index)?.let {
                    host.onCandidateSelected(it)
                }
                candidateTouch = false
            } else if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                candidateTouch = false
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = findKey(event.x, event.y)
                downAction = hit?.key?.action
                downRect = hit
                backRepeated = false
                if (hit != null) {
                    if (vibrateEnabled) {
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    }
                    if (hit.key.action == "BACK" && longPressDelete) startRepeatDelete()
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val hit = findKey(event.x, event.y)
                if (hit?.key?.action != downAction) {
                    downAction = hit?.key?.action
                    downRect = hit
                    stopRepeatDelete()
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                val hit = findKey(event.x, event.y)
                val action = hit?.key?.action
                stopRepeatDelete()
                if (action != null && action == downAction) {
                    if (action != "BACK" || !backRepeated) triggerKey(action)
                }
                downAction = null
                downRect = null
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                stopRepeatDelete()
                downAction = null
                downRect = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handlePanelTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                panelDownAction = panelButtons.firstOrNull {
                    it.rect.contains(event.x, event.y)
                }?.action
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP -> {
                val hit = panelButtons.firstOrNull {
                    it.rect.contains(event.x, event.y)
                }?.action
                val down = panelDownAction
                panelDownAction = null
                if (hit != null && hit == down) {
                    triggerPanelAction(hit)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                panelDownAction = null
                invalidate()
                return true
            }
        }
        return true
    }

    private fun triggerPanelAction(action: String) {
        when {
            action == "BACK_KB" -> closePanel()
            action == "PASTE_CLIP" -> {
                if (panelSource.isNotBlank()) {
                    host.onPaste(panelSource)
                    closePanel()
                }
            }
            action == "CLIP_TRANS" -> {
                showTranslate(panelSource)
            }
            action == "DO_TRANS" -> {
                if (panelSource.isNotBlank()) {
                    host.onTranslate(panelSource, translateLang)
                }
            }
            action == "PASTE_TRANS" -> {
                if (panelResult.isNotBlank()) {
                    host.onPaste(panelResult)
                    closePanel()
                }
            }
            action.startsWith("LANG_") -> {
                translateLang = action.removePrefix("LANG_")
                invalidate()
            }
        }
    }

    private fun findKey(x: Float, y: Float): KeyRect? {
        for (i in keyRects.indices.reversed()) {
            if (keyRects[i].hit.contains(x, y)) return keyRects[i]
        }
        return null
    }

    private fun triggerKey(action: String) {
        when (action) {
            "SHIFT" -> {
                shiftOn = !shiftOn
                invalidate()
            }
            "SYMBOL" -> {
                host.onLanguageChanged(false)
                symbolMode = true
                shiftOn = false
                rebuildLayout(width, height)
                invalidate()
            }
            "LETTER" -> {
                symbolMode = false
                host.onLanguageChanged(languageZh)
                rebuildLayout(width, height)
                invalidate()
            }
            "LANG" -> {
                languageZh = !languageZh
                host.onLanguageChanged(languageZh && !symbolMode)
                invalidate()
            }
            "CLIPBOARD" -> {
                playKeySound()
                host.onOpenClipboard()
            }
            "TRANSLATE" -> {
                playKeySound()
                host.onOpenTranslate()
            }
            "SETTINGS" -> {
                host.onOpenSettings()
            }
            "BACK" -> {
                playKeySound()
                host.onBackspace()
            }
            "SPACE" -> {
                playKeySound()
                host.onText(" ")
            }
            "ENTER" -> {
                playKeySound()
                host.onEnter()
            }
            else -> {
                playKeySound()
                if (!symbolMode && action.length == 1 &&
                    action[0] in 'a'..'z' && shiftOn
                ) {
                    host.onText(action.uppercase())
                    shiftOn = false
                    invalidate()
                } else {
                    host.onText(action)
                }
            }
        }
    }

    private fun playKeySound() {
        if (!soundEnabled) return
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.playSoundEffect(AudioManager.FX_KEY_CLICK)
        } catch (_: Exception) {
        }
    }

    private fun startRepeatDelete() {
        stopRepeatDelete()
        val runnable = object : Runnable {
            override fun run() {
                backRepeated = true
                host.onBackspace()
                handler.postDelayed(this, 80)
            }
        }
        repeatRunnable = runnable
        handler.postDelayed(runnable, 400)
    }

    private fun stopRepeatDelete() {
        repeatRunnable?.let { handler.removeCallbacks(it) }
        repeatRunnable = null
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
