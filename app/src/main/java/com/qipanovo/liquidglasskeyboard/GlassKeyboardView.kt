package com.qipanovo.liquidglasskeyboard

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

class GlassKeyboardView(
    context: Context,
    private val onKey: (String) -> Unit
) : View(context) {

    companion object {
        private val PREFS_KEYS = setOf(
            "opacity", "height", "corner", "text_size",
            "theme_mode", "vibrate", "sound", "show_border",
            "show_shadow", "long_press_delete", "show_background"
        )
    }

    private data class Key(
        val label: String,
        val action: String,
        val weight: Float = 1f,
        val baseTextSizeSp: Float = 18f
    )

    private data class KeyRect(
        val rect: RectF,
        val key: Key,
        val shader: Shader
    )

    private val rows: List<List<Key>> = listOf(
        "qwertyuiop".map {
            Key(it.toString(), it.toString())
        },
        "asdfghjkl".map {
            Key(it.toString(), it.toString())
        },
        listOf(
            Key("⇧", "⇧"),
            Key("z", "z"),
            Key("x", "x"),
            Key("c", "c"),
            Key("v", "v"),
            Key("b", "b"),
            Key("n", "n"),
            Key("m", "m"),
            Key("⌫", "BACK")
        ),
        listOf(
            Key("⚙", "SETTINGS"),
            Key("?123", "?123", 1.2f, 12f),
            Key(",", ","),
            Key("中/EN", "中/EN", 1.25f, 12f),
            Key("空格", "SPACE", 1.75f, 13f),
            Key(".", "."),
            Key("↵", "ENTER", 1.35f)
        )
    )

    private val prefs = context.getSharedPreferences(
        "glass_keyboard",
        Context.MODE_PRIVATE
    )

    private var opacity = 82
    private var keyboardHeightDp = 260
    private var cornerDp = 11
    private var baseTextSizeSp = 18
    private var themeMode = 1
    private var vibrateEnabled = true
    private var soundEnabled = false
    private var showBorder = true
    private var showShadow = true
    private var longPressDelete = true
    private var showBackground = true

    private val density = resources.displayMetrics.density

    private fun dp(value: Float): Float = value * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bottomShadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.2f)
    }

    private val keyBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.7f)
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(
            "sans-serif-medium",
            Typeface.NORMAL
        )
    }

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55000000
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
            if (key in PREFS_KEYS) {
                post { reloadPrefs() }
            }
        }

    init {
        setBackgroundColor(Color.TRANSPARENT)
        isClickable = true
        reloadPrefs()
    }

    fun reloadPrefs() {
        opacity = prefs.getInt("opacity", 82)
            .coerceIn(30, 100)

        keyboardHeightDp = prefs.getInt("height", 260)
            .coerceIn(200, 420)

        cornerDp = prefs.getInt("corner", 11)
            .coerceIn(4, 24)

        baseTextSizeSp = prefs.getInt("text_size", 18)
            .coerceIn(12, 24)

        themeMode = prefs.getInt("theme_mode", 1)

        vibrateEnabled = prefs.getBoolean("vibrate", true)
        soundEnabled = prefs.getBoolean("sound", false)
        showBorder = prefs.getBoolean("show_border", true)
        showShadow = prefs.getBoolean("show_shadow", true)
        longPressDelete = prefs.getBoolean("long_press_delete", true)
        showBackground = prefs.getBoolean("show_background", true)

        val newHeight = dp(keyboardHeightDp.toFloat()).toInt()

        layoutParams?.let { params ->
            if (params.height != newHeight) {
                params.height = newHeight
                layoutParams = params
            }
        }

        if (width > 0 && height > 0) {
            rebuildShaders(width, height)
            layoutKeys(width, height)
        }

        requestLayout()
        invalidate()
    }

    private fun isDarkTheme(): Boolean {
        return when (themeMode) {
            0 -> false
            1 -> true
            else -> {
                resources.configuration.uiMode and
                    Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
            }
        }
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int
    ) {
        val desiredWidth = resources.displayMetrics.widthPixels

        val desiredHeight = dp(
            keyboardHeightDp.toFloat()
        ).toInt()

        val measuredWidth = resolveSize(
            desiredWidth,
            widthMeasureSpec
        )

        val measuredHeight = resolveSize(
            desiredHeight,
            heightMeasureSpec
        )

        setMeasuredDimension(
            measuredWidth,
            measuredHeight
        )
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int
    ) {
        super.onSizeChanged(w, h, oldw, oldh)

        rebuildShaders(w, h)
        layoutKeys(w, h)
    }

    override fun onConfigurationChanged(
        newConfig: Configuration?
    ) {
        super.onConfigurationChanged(newConfig)
        reloadPrefs()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()

        prefs.registerOnSharedPreferenceChangeListener(
            prefListener
        )

        reloadPrefs()
    }

    override fun onDetachedFromWindow() {
        prefs.unregisterOnSharedPreferenceChangeListener(
            prefListener
        )

        stopRepeatDelete()

        super.onDetachedFromWindow()
    }

    private fun alphaFactor(): Float {
        return opacity / 100f
    }

    private fun keyAlphaFactor(): Float {
        return (
            0.62f + 0.38f * alphaFactor()
        ).coerceIn(0.62f, 1f)
    }

    private fun withAlpha(
        color: Int,
        factor: Float
    ): Int {
        val alpha = (
            Color.alpha(color) * factor
        ).toInt().coerceIn(0, 255)

        return Color.argb(
            alpha,
            Color.red(color),
            Color.green(color),
            Color.blue(color)
        )
    }

    private fun rebuildShaders(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return

        val f = alphaFactor()
        val dark = isDarkTheme()

        if (dark) {
            bgShader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(
                    withAlpha(0xEE17212D.toInt(), f),
                    withAlpha(0xDD35465A.toInt(), f),
                    withAlpha(0xEE101923.toInt(), f)
                ),
                null,
                Shader.TileMode.CLAMP
            )

            sheenShader = LinearGradient(
                0f, 0f, w.toFloat(), h * 0.65f,
                intArrayOf(
                    0x55FFFFFF,
                    0x08FFFFFF,
                    0x00FFFFFF
                ),
                null,
                Shader.TileMode.CLAMP
            )

            bottomShadeShader = LinearGradient(
                0f, h * 0.78f, 0f, h.toFloat(),
                intArrayOf(
                    0x00000000,
                    0x55000000
                ),
                null,
                Shader.TileMode.CLAMP
            )

            borderPaint.color = 0x88FFFFFF.toInt()
            keyBorderPaint.color = 0xBFFFFFFF.toInt()
            textPaint.color = Color.WHITE
            textPaint.clearShadowLayer()
            shadowPaint.color = 0x55000000

        } else {
            bgShader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(
                    withAlpha(0xCCE8EDF4.toInt(), f),
                    withAlpha(0xAA9FB4CA.toInt(), f),
                    withAlpha(0xCCD5DEE8.toInt(), f)
                ),
                null,
                Shader.TileMode.CLAMP
            )

            sheenShader = LinearGradient(
                0f, 0f, w.toFloat(), h * 0.65f,
                intArrayOf(
                    0x99FFFFFF.toInt(),
                    0x22FFFFFF,
                    0x00FFFFFF
                ),
                null,
                Shader.TileMode.CLAMP
            )

            bottomShadeShader = LinearGradient(
                0f, h * 0.78f, 0f, h.toFloat(),
                intArrayOf(
                    0x00000000,
                    0x33000000
                ),
                null,
                Shader.TileMode.CLAMP
            )

            borderPaint.color = 0xCCFFFFFF.toInt()
            keyBorderPaint.color = 0xDDFFFFFF.toInt()
            textPaint.color = 0xFF17212D.toInt()

            textPaint.setShadowLayer(
                dp(1f),
                0f,
                dp(0.5f),
                0x55FFFFFF.toInt()
            )

            shadowPaint.color = 0x33000000
        }
    }

    private fun layoutKeys(w: Int, h: Int) {
        keyRects.clear()

        if (w <= 0 || h <= 0) return

        val pad = dp(9f)
        val top = dp(12f)
        val bottom = dp(12f)
        val rowGap = dp(10f)
        val keyGap = dp(5f)

        val rowHeight = (
            h - top - bottom - rowGap * 3
        ) / 4f

        val availableWidth = w - pad * 2f
        val f = keyAlphaFactor()
        val dark = isDarkTheme()

        rows.forEachIndexed { rowIndex, row ->
            val totalWeight = row.sumOf {
                it.weight.toDouble()
            }.toFloat()

            val unit = (
                availableWidth -
                    keyGap * (row.size - 1)
            ) / totalWeight

            var x = pad

            val y = top +
                rowIndex * (rowHeight + rowGap)

            row.forEach { key ->
                val keyWidth = unit * key.weight

                val rect = RectF(
                    x,
                    y,
                    x + keyWidth,
                    y + rowHeight
                )

                val shader = if (dark) {
                    LinearGradient(
                        rect.left,
                        rect.top,
                        rect.left,
                        rect.bottom,
                        intArrayOf(
                            withAlpha(0x66FFFFFF, f),
                            withAlpha(0x22D9EEFF, f),
                            withAlpha(0x337A9DBB, f)
                        ),
                        null,
                        Shader.TileMode.CLAMP
                    )
                } else {
                    LinearGradient(
                        rect.left,
                        rect.top,
                        rect.left,
                        rect.bottom,
                        intArrayOf(
                            withAlpha(
                                0xCCFFFFFF.toInt(), f
                            ),
                            withAlpha(
                                0x88E4E7EC.toInt(), f
                            ),
                            withAlpha(
                                0xAAF4F6F9.toInt(), f
                            )
                        ),
                        null,
                        Shader.TileMode.CLAMP
                    )
                }

                keyRects.add(
                    KeyRect(rect, key, shader)
                )

                x += keyWidth + keyGap
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()

        if (w <= 0f || h <= 0f) return

        val bgRadius = dp(
            (cornerDp + 17).toFloat()
        )

        if (showBackground) {
            bgPaint.shader = bgShader

            canvas.drawRoundRect(
                0f, 0f, w, h,
                bgRadius, bgRadius, bgPaint
            )

            sheenPaint.shader = sheenShader

            canvas.drawRoundRect(
                dp(2f),
                dp(2f),
                w - dp(2f),
                h * 0.72f,
                bgRadius - dp(2f),
                bgRadius - dp(2f),
                sheenPaint
            )

            bottomShadePaint.shader =
                bottomShadeShader

            canvas.drawRoundRect(
                dp(2f),
                h * 0.74f,
                w - dp(2f),
                h - dp(2f),
                bgRadius - dp(2f),
                bgRadius - dp(2f),
                bottomShadePaint
            )

            if (showBorder) {
                canvas.drawRoundRect(
                    dp(2f),
                    dp(2f),
                    w - dp(2f),
                    h - dp(2f),
                    bgRadius - dp(1f),
                    bgRadius - dp(1f),
                    borderPaint
                )
            }
        }

        val dark = isDarkTheme()
        val textScale = baseTextSizeSp / 18f

        keyRects.forEach { kr ->
            val rect = kr.rect
            val isActive = downRect === kr

            val keyRadius = min(
                dp(cornerDp.toFloat()),
                min(rect.width(), rect.height()) / 2f
            )

            if (showShadow) {
                canvas.drawRoundRect(
                    rect.left,
                    rect.top + dp(2.5f),
                    rect.right,
                    rect.bottom + dp(2.5f),
                    keyRadius,
                    keyRadius,
                    shadowPaint
                )
            }

            if (isActive) {
                keyPaint.shader = null

                keyPaint.color = if (dark) {
                    0x99BDEBFF.toInt()
                } else {
                    0xCCFFFFFF.toInt()
                }
            } else {
                keyPaint.shader = kr.shader
            }

            canvas.drawRoundRect(
                rect,
                keyRadius,
                keyRadius,
                keyPaint
            )

            if (showBorder) {
                canvas.drawRoundRect(
                    rect,
                    keyRadius,
                    keyRadius,
                    keyBorderPaint
                )
            }

            textPaint.textSize = dp(
                (kr.key.baseTextSizeSp * textScale)
                    .coerceAtLeast(8f)
            )

            val baseline = rect.centerY() -
                (
                    textPaint.descent() +
                        textPaint.ascent()
                ) / 2f

            canvas.drawText(
                kr.key.label,
                rect.centerX(),
                baseline,
                textPaint
            )
        }
    }

    override fun onTouchEvent(
        event: MotionEvent
    ): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = findKey(event.x, event.y)

                downAction = hit?.key?.action
                downRect = hit
                backRepeated = false

                if (hit != null) {
                    if (vibrateEnabled) {
                        performHapticFeedback(
                            HapticFeedbackConstants.KEYBOARD_TAP
                        )
                    }

                    if (
                        hit.key.action == "BACK" &&
                        longPressDelete
                    ) {
                        startRepeatDelete()
                    }
                }

                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val hit = findKey(event.x, event.y)
                val newAction = hit?.key?.action

                if (newAction != downAction) {
                    stopRepeatDelete()

                    downAction = newAction
                    downRect = hit
                    backRepeated = false

                    if (
                        newAction == "BACK" &&
                        longPressDelete
                    ) {
                        startRepeatDelete()
                    }

                    invalidate()
                }

                return true
            }

            MotionEvent.ACTION_UP -> {
                val hit = findKey(event.x, event.y)
                val action = hit?.key?.action

                stopRepeatDelete()

                if (
                    action != null &&
                    action == downAction
                ) {
                    if (
                        action != "BACK" ||
                        !backRepeated
                    ) {
                        triggerKey(action)
                    }

                    performClick()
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
                backRepeated = false

                invalidate()
                return true
            }
        }

        return super.onTouchEvent(event)
    }

    private fun findKey(
        x: Float,
        y: Float
    ): KeyRect? {
        for (i in keyRects.indices.reversed()) {
            if (
                keyRects[i].rect.contains(x, y)
            ) {
                return keyRects[i]
            }
        }

        return null
    }

    private fun triggerKey(action: String) {
        when (action) {
            "⇧", "?123", "中/EN" -> Unit

            else -> {
                playKeySound()
                onKey(action)
            }
        }
    }

    private fun playKeySound() {
        if (!soundEnabled) return

        try {
            val am = context.getSystemService(
                Context.AUDIO_SERVICE
            ) as AudioManager

            am.playSoundEffect(
                AudioManager.FX_KEY_CLICK
            )
        } catch (_: Exception) {
        }
    }

    private fun startRepeatDelete() {
        stopRepeatDelete()

        val runnable = object : Runnable {
            override fun run() {
                backRepeated = true

                onKey("BACK")

                handler.postDelayed(this, 80)
            }
        }

        repeatRunnable = runnable

        handler.postDelayed(runnable, 400)
    }

    private fun stopRepeatDelete() {
        repeatRunnable?.let {
            handler.removeCallbacks(it)
        }

   repeatRunnable = null
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
