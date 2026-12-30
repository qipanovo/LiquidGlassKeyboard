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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class ClipItem(
    val text: String,
    val pinned: Boolean
)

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
        fun onTogglePinClipboard(index: Int)
        fun onDeleteClipboard(index: Int)
        fun onClearUnpinnedClipboard()
        fun onTranslateClipboardTop()
    }

    private var candidates: List<String> = emptyList()

    fun setCandidates(list: List<String>) {
        candidates = list.take(4)
        rebuildLayout(width, height)
        invalidate()
    }

    companion object {
        private val PREFS_KEYS = setOf(
            "opacity", "height", "corner", "text_size", "theme_mode",
            "vibrate", "sound", "show_border", "show_shadow",
            "long_press_delete", "show_background", "clipboard_limit"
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
        val label: String
    )

    private data class ClipItemRect(
        val index: Int,
        val itemRect: RectF,
        val pinRect: RectF,
        val delRect: RectF,
        val textRect: RectF
    )private val letterRows: List<List<Key>> = listOf(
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
private var keyboardHeightDp = 310
private var cornerDp = 11
private var baseTextSizeSp = 18
private var themeMode = 0
private var vibrateEnabled = true
private var soundEnabled = false
private var showBorder = true
private var showShadow = true
private var longPressDelete = true
private var showBackground = true

private var shiftOn = false
private var symbolMode = false
private var languageZh = true

private var panelMode = 0
private var panelSource = ""
private var panelResult = ""
private var panelStatus = ""
private var translateLang = "en"
private var panelDownAction: String? = null
private val panelButtons = ArrayList<PanelButton>()

private val clipboardItems = ArrayList<ClipItem>()
private val clipItemRects = ArrayList<ClipItemRect>()
private var clipScrollY = 0f
private var clipMaxScrollY = 0f
private var clipDownY = 0f
private var clipDownScrollY = 0f
private var clipScrolling = false
private var clipDownIndex = -1
private var clipDownRegion = ""

private var topBarButtons = ArrayList<Pair<RectF, String>>()
private var candidateRects = ArrayList<Pair<RectF, String>>()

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
private val clipItemPaint = Paint(Paint.ANTI_ALIAS_FLAG)
private val clipItemEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeWidth = dp(1.2f)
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
}fun reloadPrefs() {
    opacity = prefs.getInt("opacity", 82).coerceIn(30, 100)
    keyboardHeightDp = prefs.getInt("height", 310).coerceIn(260, 440)
    cornerDp = prefs.getInt("corner", 11).coerceIn(4, 24)
    baseTextSizeSp = prefs.getInt("text_size", 18).coerceIn(12, 24)
    themeMode = prefs.getInt("theme_mode", 0)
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

fun showClipboard(items: List<ClipItem>) {
    panelMode = 1
    clipboardItems.clear()
    clipboardItems.addAll(items)
    clipScrollY = 0f
    panelStatus = ""
    rebuildLayout(width, height)
    requestLayout()
    invalidate()
}

fun updateClipboard(items: List<ClipItem>) {
    clipboardItems.clear()
    clipboardItems.addAll(items)
    if (panelMode == 1) {
        rebuildLayout(width, height)
        invalidate()
    }
}

fun showTranslate(source: String) {
    panelMode = 2
    panelSource = source.trim()
    panelResult = ""
    translateLang = if (containsChinese(panelSource)) "en" else "zh-CN"
    panelStatus = if (panelSource.isBlank()) "没有可翻译的文字" else ""
    rebuildLayout(width, height)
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
    clipDownIndex = -1
    clipDownRegion = ""
    clipScrolling = false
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
private fun keyAlphaFactor(): Float = (0.35f + 0.65f * alphaFactor()).coerceIn(0.35f, 1f)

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
        clipItemEdgePaint.color = 0x66FFFFFF
    } else {
        bgShader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(
                withAlpha(0xA8E4E9F0.toInt(), f),
                withAlpha(0x7793A9C0.toInt(), f),
                withAlpha(0xA8C7D3E0.toInt(), f)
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
        clipItemEdgePaint.color = 0xAAFFFFFF.toInt()
    }
}private fun rebuildLayout(w: Int, h: Int) {
    keyRects.clear()
    panelButtons.clear()
    clipItemRects.clear()
    topBarButtons.clear()
    candidateRects.clear()
    if (w <= 0 || h <= 0) return

    when (panelMode) {
        1 -> layoutClipboardPanel(w, h)
        2 -> layoutTranslatePanel(w, h)
        else -> layoutKeyRows(w, h)
    }
}

private fun layoutKeyRows(w: Int, h: Int) {
    val pad = dp(8f)
    val topBarH = dp(76f)
    val top = dp(8f) + topBarH
    val bottom = dp(10f)
    val rowGap = dp(8f)
    val keyGap = dp(3f)
    val rowHeight = (h - top - bottom - rowGap * 3f) / 4f
    val availableWidth = w - pad * 2f
    val currentRows = if (symbolMode) symbolRows else letterRows

    // 顶部第一行：工具胶囊
    val tools = listOf(
        Triple("⚙ 设置", "SETTINGS", 1.0f),
        Triple("📋 剪贴板", "CLIPBOARD", 1.1f),
        Triple("译 翻译", "TRANSLATE", 1.0f),
        Triple(if (languageZh) "中/EN" else "EN/中", "LANG", 1.0f)
    )
    val toolPad = dp(8f)
    val toolGap = dp(6f)
    val totalWeight = tools.sumOf { it.third.toDouble() }.toFloat()
    val unit = (w - toolPad * 2f - toolGap * (tools.size - 1)) / totalWeight
    var tx = toolPad
    val ty = dp(6f)
    val th = dp(32f)
    tools.forEach { (label, action, weight) ->
        val tw = unit * weight
        val rect = RectF(tx, ty, tx + tw, ty + th)
        topBarButtons.add(rect to action)
        tx += tw + toolGap
    }

    // 顶部第二行：候选栏
    val cPad = dp(8f)
    val cGap = dp(6f)
    val cY = ty + th + dp(4f)
    val cH = dp(28f)
    val list = if (candidates.isNotEmpty()) candidates else listOf("拼音候选", " ", " ", " ")
    val cw = (w - cPad * 2f - cGap * (list.size - 1)) / list.size
    var cx = cPad
    list.forEach { word ->
        val rect = RectF(cx, cY, cx + cw, cY + cH)
        if (candidates.isNotEmpty() || word != " ") {
            candidateRects.add(rect to word)
        }
        cx += cw + cGap
    }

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

private fun layoutClipboardPanel(w: Int, h: Int) {
    val pad = dp(14f)
    val gap = dp(8f)
    val btnH = dp(40f)
    val btnY = h - pad - btnH
    val bw = (w - pad * 2f - gap * 2f) / 3f

    panelButtons.add(PanelButton(RectF(pad, btnY, pad + bw, btnY    panelButtons.add(PanelButton(RectF(pad, btnY, pad + bw, btnY + btnH), "CLEAR_UNPINNED", "清空未置顶"))
    panelButtons.add(PanelButton(RectF(pad + bw + gap, btnY, pad + bw * 2 + gap * 2, btnY + btnH), "TRANS_CLIP", "翻译首条"))
    panelButtons.add(PanelButton(RectF(pad + bw * 2 + gap * 2, btnY, w - pad, btnY + btnH), "BACK_KB", "返回键盘"))

    val listTop = dp(46f)
    val listBottom = btnY - dp(10f)
    val itemH = dp(54f)
    val itemGap = dp(8f)
    val itemWidth = w - pad * 2f
    val contentHeight = if (clipboardItems.isEmpty()) 0f else clipboardItems.size * itemH + (clipboardItems.size - 1) * itemGap
    val viewHeight = max(0f, listBottom - listTop)
    clipMaxScrollY = max(0f, contentHeight - viewHeight)
    clipScrollY = clipScrollY.coerceIn(0f, clipMaxScrollY)

    clipboardItems.forEachIndexed { index, _ ->
        val top = listTop + index * (itemH + itemGap) - clipScrollY
        val bottom = top + itemH
        val itemRect = RectF(pad, top, pad + itemWidth, bottom)
        val delRect = RectF(itemRect.right - dp(36f), itemRect.centerY() - dp(14f), itemRect.right - dp(8f), itemRect.centerY() + dp(14f))
        val pinRect = RectF(itemRect.right - dp(82f), itemRect.centerY() - dp(16f), itemRect.right - dp(40f), itemRect.centerY() + dp(16f))
        val textRect = RectF(itemRect.left + dp(12f), itemRect.top + dp(6f), pinRect.left - dp(6f), itemRect.bottom - dp(6f))
        clipItemRects.add(ClipItemRect(index, itemRect, pinRect, delRect, textRect))
    }
}

private fun layoutTranslatePanel(w: Int, h: Int) {
    val pad = dp(14f)
    val gap = dp(8f)
    val btnH = dp(40f)
    val btnY = h - pad - btnH
    val bw = (w - pad * 2f - gap * 2f) / 3f

    panelButtons.add(PanelButton(RectF(pad, btnY, pad + bw, btnY + btnH), "DO_TRANS", "翻译"))
    panelButtons.add(PanelButton(RectF(pad + bw + gap, btnY, pad + bw * 2 + gap * 2, btnY + btnH), "PASTE_TRANS", "粘贴结果"))
    panelButton    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val bgRadius = dp((cornerDp + 15).toFloat())
        if (showBackground) {
            bgPaint.shader = bgShader
            canvas.drawRoundRect(0f, 0f, w, h, bgRadius, bgRadius, bgPaint)

            sheenPaint.shader = sheenShader
            canvas.drawRoundRect(dp(2f), dp(2f), w - dp(2f), h * 0.72f, bgRadius - dp(2f), bgRadius - dp(2f), sheenPaint)

            bottomShadePaint.shader = bottomShadeShader
            canvas.drawRoundRect(dp(2f), h * 0.74f, w - dp(2f), h - dp(2f), bgRadius - dp(2f), bgRadius - dp(2f), bottomShadePaint)

            if (showBorder) {
                canvas.drawRoundRect(dp(2f), dp(2f), w - dp(2f), h - dp(2f), bgRadius - dp(1f), bgRadius - dp(1f), boarderPaint)
            }
        }

        if (panelMode != 0) {
            if (panelMode == 1) drawClipboardPanel(canvas, w, h) else drawTranslatePanel(canvas, w, h)
            return
        }

        val dark = isDarkTheme()

        // 顶部工具栏
        topBarButtons.forEach { (rect, action) ->
            buttonPaint.shader = null
            buttonPaint.color = if (dark) 0x33FFFFFF else 0x99FFFFFF.toInt()
            canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, buttonPaint)

            buttonPaint.style = Paint.Style.STROKE
            buttonPaint.strokeWidth = dp(1f)
            buttonPaint.color = if (dark) 0x55FFFFFF else 0xDDDDDDDD.toInt()
            canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, buttonPaint)
            buttonPaint.style = Paint.Style.FILL

            val label = when (action) {
                "SETTINGS" -> "⚙ 设置"
                "CLIPBOARD" -> "📋 剪贴板"
                "TRANSLATE" -> "译 翻译"
                "LANG" -> if (languageZh) "中/EN" else "EN/中"
                else -> action
            }
            buttonTextPaint.textAlign = Paint.Align.CENTER
            buttonTextPaint.textSize = dp(12f)
            buttonTextPaint.color = if (dark) 0xFFF1F5FA.toInt() else 0xFF17212D.toInt()
            val base = rect.centerY() - (buttonTextPaint.descent() + buttonTextPaint.ascent()) / 2f
            canvas.drawText(label, rect.centerX(), base, buttonTextPaint)
        }

        // 候选栏
        candidateRects.forEach { (rect, word) ->
            buttonPaint.shader = null
            buttonPaint.color = if (dark) 0x554A627A else 0xCCFFFFFF.toInt()
            canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, buttonPaint)
            buttonPaint.style = Paint.Style.STROKE
            buttonPaint.strokeWidth = dp(1f)
            buttonPaint.color = if (dark) 0x44FFFFFF else 0xDDDDDDDD.toInt()
            canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, buttonPaint)
            buttonPaint.style = Paint.Style.FILL

            textPaint.textSize = dp(15f)
            textPaint.color = if (dark) Color.WHITE else 0xFF17212D.toInt()
            textPaint.textAlign = Paint.Align.CENTER
            val base = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(word, rect.centerX(), base, textPaint)
        }

        val f = keyAlphaFactor()
        val textScale = baseTextSizeSp / 18f

        keyRects.forEach { kr ->
            val rect = kr.bubble
            val isActive = downRect === kr
            val cx = rect.centerX()
            val cy = rect.centerY()
            val r = max(rect.width(), rect.height()) * 0.68f

            if (showShadow) {
                val sr = RectF(rect).apply { offset(0f, dp(2.5f)) }
                canvas.drawRoundRect(sr, kr.radius, kr.radius, shadowPaint)
            }

            val colors = if (isActive) {
                intArrayOf(
                    0xFFFFFFFF.toInt(),
                    0xDDDCEAF7.toInt(),
                    0xAA9DB4CB.toInt(),
                    0x996C8299.toInt()
                )
            } else {
                intArrayOf(
                    withAlpha(0xEEFFFFFF.toInt(), f),
                    withAlpha(0xCCE9EEF4.toInt(), f),
                    withAlpha(0x99B7C5D4.toInt(), f),
                    withAlpha(0x8895A7BA.toInt(), f)
                )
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
            val hlRadius = min(rect.width(), rect.height()) * 0.30f
            bubbleHighlightPaint.shader = RadialGradient(
                cx - rect.width() * 0.20f,
                cy - rect.height() * 0.22f,
                hlRadius,
                intArrayOf(0xFFFFFFFF.toInt(), 0x88FFFFFF.toInt(), 0x22FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.35f, 0.7f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(
                cx - rect.width() * 0.20f,
                cy - rect.height() * 0.22f,
                hlRadius,
                bubbleHighlightPaint
            )

            // 边缘折射白边
            if (showBorder) {
                bubbleEdgePaint.shader = LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    intArrayOf(0xFFFFFFFF.toInt(), 0xAAFFFFFF.toInt(), 0x66FFFFFF, 0xEEFFFFFF.toInt()),
                    null, Shader.TileMode.CLAMP
                )
                bubbleEdgePaint.strokeWidth = dp(1.2f)
                canvas.drawRoundRect(rect, kr.radius, kr.radius, bubbleEdgePaint)

                bubbleEdgePaint.shader = null
                bubbleEdgePaint.color = 0x55FFFFFF
                val inner = RectF(rect).apply { inset(dp(2f), dp(2f)) }
                val innerRadius = max(0f, kr.radius - dp(2f))
                canvas.drawRoundRect(inner, innerRadius, innerRadius, bubbleEdgePaint)

                val bottom = RectF(rect).apply {
                    top = rect.bottom - rect.height() * 0.18f
                }
                bubbleEdgePaint.color = 0x22000000
                canvas.drawRoundRect(bottom, kr.radius, kr.radius, bubbleEdgePaint)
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

 s.add(PanelButton(RectF(pad + bw * 2 + gap * 2, btnY, w - pad, btnY + btnH), "BACK_KB", "返回键盘"))
}            textPaint.textSize = dp((kr.key.textSizeSp * textScale).coerceAtLeast(8f))
            textPaint.color = 0xFF17212D.toInt()
            val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(label, cx, baseline, textPaint)
        }
    }

    private fun drawClipboardPanel(canvas: Canvas, w: Float, h: Float) {
        val pad = dp(14f)
        val dark = isDarkTheme()
        val limit = prefs.getInt("clipboard_limit", 50).coerceIn(10, 200)
        val unpinnedCount = clipboardItems.count { !it.pinned }
        panelTitlePaint.textAlign = Paint.Align.LEFT
        canvas.drawText("剪贴板（未置顶 $unpinnedCount/$limit）", pad, dp(30f), panelTitlePaint)

        val listTop = dp(46f)
        val listBottom = panelButtons.firstOrNull()?.rect?.top?.minus(dp(10f)) ?: (h - dp(64f))

        if (clipboardItems.isEmpty()) {
            panelTextPaint.textAlign = Paint.Align.LEFT
            panelTextPaint.color = if (dark) 0xFFB8C7D9.toInt() else 0xFF54687C.toInt()
            canvas.drawText("暂无记录，复制文字后会出现在这里", pad, listTop + dp(22f), panelTextPaint)
            panelTextPaint.color = if (dark) 0xFFF1F5FA.toInt() else 0xFF17212D.toInt()
        } else {
            canvas.save()
            canvas.clipRect(0f, listTop, w, listBottom)

            clipItemRects.forEach { cr ->
                val item = clipboardItems.getOrNull(cr.index) ?: return@forEach
                val rect = cr.itemRect

                clipItemPaint.shader = null
                clipItemPaint.color = if (dark) {
                    if (item.pinned) 0x6658728C.toInt() else 0x33FFFFFF
                } else {
                    if (item.pinned) 0x99FFF4D6.toInt() else 0x77FFFFFF
                }
                canvas.drawRoundRect(rect, dp(14f), dp(14f), clipItemPaint)

                clipItemEdgePaint.color = when {
                    item.pinned && dark -> 0xFFFFD36E.toInt()
                    item.pinned -> 0xFFB8860B.toInt()
                    dark -> 0x55FFFFFF
                    else -> 0xAAFFFFFF.toInt()
                }
                canvas.drawRoundRect(rect, dp(14f), dp(14f), clipItemEdgePaint)

                panelTextPaint.textAlign = Paint.Align.LEFT
                panelTextPaint.textSize = dp(14f)
                panelTextPaint.color = if (dark) 0xFFF1F5FA.toInt() else 0xFF17212D.toInt()
                var text = item.text.replace("\n", " ")
                val count = panelTextPaint.breakText(text, true, cr.textRect.width(), null)
                if (count < text.length) text = text.substring(0, max(0, count - 1)) + "…"
                val baseline = cr.textRect.centerY() - (panelTextPaint.descent() + panelTextPaint.ascent()) / 2f
                canvas.drawText(text, cr.textRect.left, baseline, panelTextPaint)

                buttonPaint.shader = null
                buttonPaint.color = if (item.pinned) {
                    if (dark) 0xAAFFD36E.toInt() else 0xCCB8860B.toInt()
                } else {
                    if (dark) 0x44FFFFFF else 0x66000000
                }
                canvas.drawRoundRect(cr.pinRect, dp(8f), dp(8f), buttonPaint)
                buttonTextPaint.textAlign = Paint.Align.CENTER
                buttonTextPaint.textSize = dp(11f)
                buttonTextPaint.color = if (item.pinned) {
                    if (dark) 0xFF1A1F26.toInt() else Color.WHITE
                } else {
                    if (dark) 0xFFF1F5FA.toInt() else 0xFF17212D.toInt()
                }
                val pinBase = cr.pinRect.centerY() - (buttonTextPaint.descent() + buttonTextPaint.ascent()) / 2f
                canvas.drawText(if (item.pinned) "已顶" else "置顶", cr.pinRect.centerX(), pinBase, buttonTextPaint)

                buttonPaint.color = if (dark) 0x44FF6B6B else 0x55B00020
                canvas.drawRoundRect(cr.delRect, dp(8f), dp(8f), buttonPaint)
                buttonTextPaint.textSize = dp(14f)
                buttonTextPaint.color = if (dark) 0xFFFFB3B3.toInt() else 0xFFB00020.toInt()
                val delBase = cr.delRect.centerY() - (buttonTextPaint.descent() + buttonTextPaint.ascent()) / 2f
                canvas.drawText("✕", cr.delRect.centerX(), delBase, buttonTextPaint)
            }
            canvas.restore()
        }

        drawPanelButtons(canvas, dark)
    }

    private fun drawTranslatePanel(canvas: Canvas, w: Float, h: Float) {
        val pad = dp(14f)
        val dark = isDarkTheme()
        panelTitlePaint.textAlign = Paint.Align.LEFT
        canvas.drawText("快捷翻译", pad, dp(30f), panelTitlePaint)

        panelTextPaint.textAlign = Paint.Align.LEFT
        panelTextPaint.textSize = dp(14f)
        panelTextPaint.color = if (dark) 0xFFF1F5FA.toInt() else 0xFF17212D.toInt()

        canvas.drawText("原文：", pad, dp(56f), panelTextPaint)
        var y = drawWrappedText(canvas, panelSource.ifBlank { "（无）" }, pad, dp(76f), w - pad * 2f, dp(14f), 3, panelTextPaint)
        y += dp(10f)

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
            drawWrappedText(canvas, panelResult, pad, y + dp(20f), w - pad * 2f, dp(14f), 3, panelTextPaint)
        } else if (panelStatus.isNotBlank()) {
            val oldColor = panelTextPaint.color
            panelTextPaint.color = if (dark) 0xFFB8C7D9.toInt() else 0xFF54687C.toInt()
            canvas.drawText(panelStatus, pad, y + dp(20f), panelTextPaint)
            panelTextPaint.color = oldColor
        }

        drawPanelButtons(canvas, dark)
    }

    private fun drawPanelButtons(canvas: Canvas, dark: Boolean) {
        panelButtons.forEach { btn ->
            val r = btn.rect
            val activeDown = panelDownAction == btn
