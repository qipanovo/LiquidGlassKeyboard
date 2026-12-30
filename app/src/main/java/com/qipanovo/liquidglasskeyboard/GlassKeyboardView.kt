
package com.qipanovo.liquidglasskeyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.view.*
import kotlin.math.max
import kotlin.math.min

data class ClipItem(val text: String, val pinned: Boolean)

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

    private data class Key(val label: String, val action: String, val weight: Float = 1f)
    private data class Hit(val rect: RectF, val action: String, val label: String = action)

    private val prefs = context.getSharedPreferences("glass_keyboard", Context.MODE_PRIVATE)
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isDither = true
    }

    private val hits = mutableListOf<Hit>()

    private var candidates = emptyList<String>()
    private var clips = emptyList<ClipItem>()

    private var panel = 0
    private var source = ""
    private var result = ""
    private var status = ""
    private var lang = "en"

    private var zh = true
    private var symbols = false
    private var shift = false
    private var down: Hit? = null
    private var scroll = 0f
    private var startY = 0f
    private var scrolling = false

    private val letters = listOf(
        "qwertyuiop".map { Key(it.toString(), it.toString()) },
        "asdfghjkl".map { Key(it.toString(), it.toString()) },
        listOf(Key("⇧", "SHIFT")) +
            "zxcvbnm".map { Key(it.toString(), it.toString()) } +
            Key("⌫", "BACK"),
        listOf(
            Key("⚙", "SETTINGS"),
            Key("?123", "SYMBOL"),
            Key("📋", "CLIPBOARD"),
            Key("译", "TRANSLATE"),
            Key("中/EN", "LANG"),
            Key("空格", "SPACE", 1.8f),
            Key("↵", "ENTER")
        )
    )

    private val syms = listOf(
        "1234567890".map { Key(it.toString(), it.toString()) },
        listOf("-", "=", "/", ":", ";", "(", ")", "¥", "&", "@")
            .map { Key(it, it) },
        listOf(".", ",", "?", "!", "'", "\"", "#", "%", "*", "+")
            .map { Key(it, it) },
        listOf(
            Key("⚙", "SETTINGS"),
            Key("ABC", "LETTER"),
            Key("📋", "CLIPBOARD"),
            Key("译", "TRANSLATE"),
            Key("空格", "SPACE", 1.8f),
            Key("⌫", "BACK")
        )
    )

    fun setCandidates(list: List<String>) {
        candidates = list.take(4)
        invalidate()
    }

    fun reloadPrefs() {
        requestLayout()
        invalidate()
    }

    fun showClipboard(items: List<ClipItem>) {
        clips = items
        panel = 1
        scroll = 0f
        invalidate()
    }

    fun updateClipboard(items: List<ClipItem>) {
        clips = items
        invalidate()
    }

    fun showTranslate(s: String) {
        source = s
        result = ""
        status = ""
        lang = if (s.any { it in '\u4e00'..'\u9fff' }) "en" else "zh-CN"
        panel = 2
        invalidate()
    }

    fun setTranslateLoading() {
        status = "翻译中…"
        invalidate()
    }

    fun showTranslateResult(s: String) {
        result = s
        status = ""
        invalidate()
    }

    fun showTranslateError(s: String) {
        status = s
        invalidate()
    }

    fun closePanel() {
        panel = 0
        invalidate()
    }

    private fun isDarkTheme(): Boolean {
        return when (prefs.getInt("theme_mode", 0)) {
            0 -> false
            1 -> true
            else -> resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredHeight = dp(
            prefs.getInt("height", 310).toFloat()
        ).toInt()

        val wSize = MeasureSpec.getSize(widthMeasureSpec)
        val hSize = MeasureSpec.getSize(heightMeasureSpec)
        val wMode = MeasureSpec.getMode(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)

        val measuredW = when (wMode) {
            MeasureSpec.EXACTLY, MeasureSpec.AT_MOST -> wSize
            else -> wSize
        }

        val measuredH = when (hMode) {
            MeasureSpec.EXACTLY -> hSize
            MeasureSpec.AT_MOST -> min(desiredHeight, hSize)
            MeasureSpec.UNSPECIFIED -> desiredHeight
            else -> desiredHeight
        }

        setMeasuredDimension(measuredW, measuredH)
    }

    private fun box(
        c: Canvas,
        r: RectF,
        label: String,
        action: String,
        active: Boolean = false
    ) {
        val dark = isDarkTheme()
        val radius = dp(
            prefs.getInt("corner", 11).toFloat()
        ).coerceAtMost(r.height() / 2)

        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            r.left, r.top, r.right, r.bottom,
            intArrayOf(
                if (active) Color.WHITE else 0xDDFFFFFF.toInt(),
                0xAAE4EDF7.toInt(),
                0x7795B0CA
            ),
            null,
            Shader.TileMode.CLAMP
        )

        c.drawRoundRect(r, radius, radius, paint)
        paint.shader = null

        if (prefs.getBoolean("show_border", true)) {
            paint.style = Paint.Style.STROKE
            paint.color = Color.WHITE
            paint.strokeWidth = dp(1f)
            c.drawRoundRect(r, radius, radius, paint)
            paint.style = Paint.Style.FILL
        }

        paint.color = if (dark && action.isEmpty()) {
            Color.WHITE
        } else {
            0xFF17212D.toInt()
        }

        paint.textAlign = Paint.Align.CENTER
        paint.textSize = dp(
            if (label.length > 5) 12f
            else prefs.getInt("text_size", 18).toFloat()
        )
        paint.typeface = Typeface.DEFAULT

        if (label.isNotEmpty()) {
            val textY = r.centerY() -
                (paint.ascent() + paint.descent()) / 2
            c.drawText(label, r.centerX(), textY, paint)
        }

        if (action.isNotEmpty()) {
            hits.add(Hit(r, action, label))
        }
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        hits.clear()

        val w = width.toFloat()
        val h = height.toFloat()

        if (w <= 0f || h <= 0f) {
            paint.shader = null
            return
        }

        if (prefs.getBoolean("show_background", true)) {
            paint.shader = LinearGradient(
                0f, 0f, w, h,
                0xAACAD8E8.toInt(),
                0x885B7897.toInt(),
                Shader.TileMode.CLAMP
            )
            c.drawRoundRect(0f, 0f, w, h, dp(24f), dp(24f), paint)
            paint.shader = null
        }

        val pad = dp(8f)
        val gap = dp(4f)

        fun row(keys: List<Key>, y: Float, rh: Float) {
            if (keys.isEmpty()) return

            val totalWeight = keys.fold(0f) { total, key ->
                total + key.weight
            }

            if (totalWeight <= 0f) return

            val unit = (w - pad * 2 - gap * (keys.size - 1)) /
                totalWeight

            var x = pad

            keys.forEach { k ->
                val kw = unit * k.weight
                var label = k.label

                when (k.action) {
                    "LANG" -> label = if (zh) "中/EN" else "EN/中"
                    else -> {
                        if (!symbols && shift && k.label.length == 1) {
                            label = k.label.uppercase()
                        }
                    }
                }

                box(
                    c,
                    RectF(x, y, x + kw, y + rh),
                    label,
                    k.action,
                    down?.action == k.action
                )

                x += kw + gap
            }
        }

        if (panel == 0) {
            row(
                listOf(
                    Key("⚙ 设置", "SETTINGS"),
                    Key("📋 剪贴板", "CLIPBOARD"),
                    Key("译 翻译", "TRANSLATE"),
                    Key("中/EN", "LANG")
                ),
                dp(6f),
                dp(32f)
            )

            val cs = if (candidates.isEmpty()) {
                emptyList()
            } else {
                candidates
            }

            row(
                cs.map { Key(it, "C:$it") },
                dp(42f),
                dp(28f)
            )

            val top = dp(84f)
            val rh = (h - top - dp(10f) - gap * 3) / 4

            (if (symbols) syms else letters).forEachIndexed { i, keys ->
                row(keys, top + i * (rh + gap), rh)
            }

            paint.shader = null
            return
        }

        paint.color = Color.WHITE
        paint.textSize = dp(16f)
        paint.textAlign = Paint.Align.LEFT

        c.drawText(
            if (panel == 1) {
                "剪贴板（未置顶 ${clips.count { !it.pinned }}/${prefs.getInt("clipboard_limit", 50)}）"
            } else {
                "快捷翻译"
            },
            pad,
            dp(28f),
            paint
        )

        val bottom = h - dp(58f)

        fun calcClipMaxScroll(): Float {
            val ih = dp(54f)
            val step = ih + gap
            return max(
                0f,
                clips.size * step - (bottom - dp(42f))
            )
        }

        if (panel == 1) {
            val ih = dp(54f)
            val step = ih + gap

            scroll = scroll.coerceIn(0f, calcClipMaxScroll())

            c.save()
            c.clipRect(0f, dp(42f), w, bottom)

            clips.forEachIndexed { i, item ->
                val y = dp(42f) + i * step - scroll

                if (y + ih > dp(42f) && y < bottom) {
                    val right = w - dp(100f)

                    val preview = if (item.text.length > 16) {
                        item.text.take(15) + "…"
                    } else {
                        item.text
                    }

                    box(
                        c,
                        RectF(pad, y, right, y + ih),
                        preview,
                        "CLIP:$i"
                    )

                    box(
                        c,
                        RectF(right + gap, y, w - dp(48f), y + ih),
                        if (item.pinned) "已顶" else "置顶",
                        "PIN:$i"
                    )

                    box(
                        c,
                        RectF(w - dp(44f), y, w - pad, y + ih),
                        "✕",
                        "DEL:$i"
                    )
                }
            }

            c.restore()

            row(
                listOf(
                    Key("清空未置顶", "CLEAR"),
                    Key("翻译首条", "TRANS_CLIP"),
                    Key("返回键盘", "BACK_KB")
                ),
                bottom + gap,
                dp(40f)
            )
        } else {
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.LEFT
            paint.textSize = dp(14f)

            c.drawText(
                "原文：" + source.take(35),
                pad,
                dp(55f),
                paint
            )

            row(
                listOf(
                    Key("中文", "L:zh-CN"),
                    Key("英文", "L:en"),
                    Key("日语", "L:ja"),
                    Key("韩语", "L:ko")
                ),
                dp(70f),
                dp(32f)
            )

            c.drawText(
                "译文：" + (result.ifBlank { status }).take(35),
                pad,
                dp(130f),
                paint
            )

            row(
                listOf(
                    Key("翻译", "DO_TRANS"),
                    Key("粘贴结果", "PASTE_TRANS"),
                    Key("返回键盘", "BACK_KB")
                ),
                bottom + gap,
                dp(40f)
            )
        }

        paint.shader = null
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        fun calcClipMaxScroll(): Float {
            val ih = dp(54f)
            val gap = dp(4f)

            return max(
                0f,
                clips.size * (ih + gap) -
                    (height - dp(58f) - dp(42f))
            )
        }

        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startY = e.y
                scrolling = false
                down = hits.firstOrNull {
                    it.rect.contains(e.x, e.y)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (
                    panel == 1 &&
                    startY < height - dp(58f) &&
                    kotlin.math.abs(e.y - startY) > dp(8f)
                ) {
                    scrolling = true
                    scroll += startY - e.y
                    scroll = scroll.coerceIn(0f, calcClipMaxScroll())
                    startY = e.y
                    invalidate()
                }

                return true
            }

            MotionEvent.ACTION_UP -> {
                val hit = hits.firstOrNull {
                    it.rect.contains(e.x, e.y)
                }

                if (
                    !scrolling &&
                    hit != null &&
                    down != null &&
                    hit.action == down?.action
                ) {
                    trigger(hit.action)
                }

                down = null
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                down = null
                invalidate()
                return true
            }
        }

        return true
    }

    private fun trigger(a: String) {
        when {
            a.startsWith("C:") -> {
                val word = a.substring(2)
                if (word.isNotBlank()) {
                    host.onCandidateSelected(word)
                }
            }

            a.startsWith("L:") -> {
                lang = a.substring(2)
                invalidate()
            }

            a.startsWith("CLIP:") -> {
                val idx = a.substring(5).toIntOrNull() ?: return
                clips.getOrNull(idx)?.let {
                    host.onPaste(it.text)
                    closePanel()
                }
            }

            a.startsWith("PIN:") -> {
                val idx = a.substring(4).toIntOrNull() ?: return
                host.onTogglePinClipboard(idx)
            }

            a.startsWith("DEL:") -> {
                val idx = a.substring(4).toIntOrNull() ?: return
                host.onDeleteClipboard(idx)
            }

            else -> when (a) {
                "SHIFT" -> {
                    shift = !shift
                    invalidate()
                }

                "SYMBOL" -> {
                    symbols = true
                    host.onLanguageChanged(false)
                    invalidate()
                }

                "LETTER" -> {
                    symbols = false
                    host.onLanguageChanged(zh)
                    invalidate()
                }

                "LANG" -> {
                    zh = !zh
                    host.onLanguageChanged(zh && !symbols)
                    invalidate()
                }

                "SETTINGS" -> host.onOpenSettings()
                "CLIPBOARD" -> host.onOpenClipboard()
                "TRANSLATE" -> host.onOpenTranslate()
                "SPACE" -> host.onText(" ")
                "ENTER" -> host.onEnter()
                "BACK" -> host.onBackspace()
                "CLEAR" -> host.onClearUnpinnedClipboard()
                "TRANS_CLIP" -> host.onTranslateClipboardTop()
                "BACK_KB" -> closePanel()

                "DO_TRANS" -> {
                    if (source.isNotBlank()) {
                        host.onTranslate(source, lang)
                    }
                }

                "PASTE_TRANS" -> {
                    if (result.isNotBlank()) {
                        host.onPaste(result)
                        closePanel()
                    }
                }

                else -> {
                    if (a.isNotEmpty()) {
                        host.onText(
                            if (!symbols && shift) a.uppercase() else a
                        )
                        shift = false
                        invalidate()
                    }
                }
            }
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        invalidate()
    }
}
