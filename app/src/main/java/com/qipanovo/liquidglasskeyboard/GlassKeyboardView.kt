package com.qipanovo.liquidglasskeyboard

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

class GlassKeyboardView(context: Context, private val onKey: (String) -> Unit) : View(context) {

    private data class Key(
        val label: String,
        val action: String,
        val weight: Float = 1f,
        val textSizeSp: Float = 18f
    )

    private data class KeyRect(
        val rect: RectF,
        val key: Key,
        val shader: Shader
    )

    private val rows: List<List<Key>> = listOf(
        "qwertyuiop".map { Key(it.toString(), it.toString()) },
        "asdfghjkl".map { Key(it.toString(), it.toString()) },
        listOf(
            Key("⇧", "⇧", 1f, 18f),
            Key("z", "z"), Key("x", "x"), Key("c", "c"),
            Key("v", "v"), Key("b", "b"), Key("n", "n"), Key("m", "m"),
            Key("⌫", "BACK", 1f, 18f)
        ),
        listOf(
            Key("⚙", "SETTINGS", 1f, 18f),
            Key("?123", "?123", 1.2f, 12f),
            Key(",", ",", 1f, 18f),
            Key("中/EN", "中/EN", 1.25f, 12f),
            Key("空格", "SPACE", 1.75f, 12f),
            Key(".", ".", 1f, 18f),
            Key("↵", "ENTER", 1.35f, 18f)
        )
    )

    private val prefs = context.getSharedPreferences("glass_keyboard", Context.MODE_PRIVATE)
    private var opacity = 82
    private var keyboardHeightDp = 260

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.2f)
        color = 0x88FFFFFF.toInt()
    }
    private val keyBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.7f)
        color = 0xBFFFFFFF.toInt()
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x33000000
    }

    private var bgShader: Shader? = null
    private var sheenShader: Shader? = null
    private val keyRects = ArrayList<KeyRect>()
    private var downAction: String? = null
    private var downRect: KeyRect? = null
    private var backRepeated = false

    private val handler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null

    private val prefListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "opacity" || key == "height") reloadPrefs()
        }

    init {
        setBackgroundColor(Color.TRANSPARENT)
        isClickable = true
        reloadPrefs()
    }

    fun reloadPrefs() {
        opacity = prefs.getInt("opacity", 82).coerceIn(30, 100)
        keyboardHeightDp = prefs.getInt("height", 260).coerceIn(200, 420)
        if (width > 0 && height > 0) {
            rebuildShaders(width, height)
            layoutKeys(width, height)
            invalidate()
        }
        requestLayout()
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
        layoutKeys(w, h)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
    }

    override fun onDetachedFromWindow() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        stopRepeatDelete()
        super.onDetachedFromWindow()
    }

    private fun alphaFactor(): Float = opacity / 100f

    private fun withAlpha(color: Int, factor: Float): Int {
        val a = (Color.alpha(color) * factor).toInt().coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun rebuildShaders(w: Int, h: Int) {
        val f = alphaFactor()
        bgShader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(
                withAlpha(0xEE17212D.toInt(), f),
                withAlpha(0xDD35465A.toInt(), f),
                withAlpha(0xEE101923.toInt(), f)
            ),
            null, Shader.TileMode.CLAMP
        )
        sheenShader = LinearGradient(
            0f, 0f, w.toFloat(), h * 0.65f,
            intArrayOf(0x55FFFFFF, 0x08FFFFFF, 0x00FFFFFF),
            null, Shader.TileMode.CLAMP
        )
    }

    private fun layoutKeys(w: Int, h: Int) {
        keyRects.clear()
        if (w <= 0 || h <= 0) return

        val pad = dp(9f)
        val top = dp(12f)
        val bottom = dp(12f)
        val rowGap = dp(10f)
        val keyGap = dp(5f)
        val rowHeight = (h - top - bottom - rowGap * 3) / 4f
        val availableWidth = w - pad * 2f
        val f = alphaFactor()

        rows.forEachIndexed { rowIndex, row ->
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val unit = (availableWidth - keyGap * (row.size - 1)) / totalWeight
            var x = pad
            val y = top + rowIndex * (rowHeight + rowGap)

            row.forEach { key ->
                val keyWidth = unit * key.weight
                val rect = RectF(x, y, x + keyWidth, y + rowHeight)
                val shader = LinearGradient(
                    rect.left, rect.top, rect.left, rect.bottom,
                    intArrayOf(
                        withAlpha(0x66FFFFFF, f),
                        withAlpha(0x22D9EEFF, f),
                        withAlpha(0x337A9DBB, f)
                    ),
                    null, Shader.TileMode.CLAMP
                )
                keyRects.add(KeyRect(rect, key, shader))
                x += keyWidth + keyGap
            }
 
