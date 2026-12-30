package com.qipanovo.liquidglasskeyboard

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.max

class GlassKeyboardView(context: Context, val onKey: (String) -> Unit) : View(context) {
    private val rows = listOf(
        listOf("q","w","e","r","t","y","u","i","o","p"),
        listOf("a","s","d","f","g","h","j","k","l"),
        listOf("⇧","z","x","c","v","b","n","m","⌫"),
        listOf("⚙","?123",",","中/EN","SPACE",".","ENTER")
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = mutableListOf<Pair<RectF, String>>()
    private var downKey: String? = null
    private val prefs = context.getSharedPreferences("glass_keyboard", Context.MODE_PRIVATE)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val alpha = prefs.getInt("opacity", 82).coerceIn(30, 100) * 255 / 100
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(0xEE17212D.toInt(), 0xDD35465A.toInt(), 0xEE101923.toInt()),
                null, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 28f, 28f, bg)
        // soft glass sheen
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height * .65f,
            intArrayOf(0x55FFFFFF, 0x08FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(2f, 2f, width-2f, height*.72f, 26f, 26f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.2f
        paint.color = 0x88FFFFFF.toInt()
        canvas.drawRoundRect(2f, 2f, width-2f, height-2f, 27f, 27f, paint)
        paint.style = Paint.Style.FILL

        bounds.clear()
        val pad = 9f
        val top = 12f
        val rowGap = 10f
        val rowH = (height - top - 12f - rowGap * 3) / 4f
        rows.forEachIndexed { ri, row ->
            val gap = 5f
            val unit = (width - pad*2 - gap*(row.size-1)) / row.size
            val total = unit * row.size + gap*(row.size-1)
            val startX = (width-total)/2f
            row.forEachIndexed { ci, key ->
                val extra = when(key) { "SPACE" -> 1.75f; "中/EN" -> 1.25f; "?123" -> 1.2f; "ENTER" -> 1.35f; else -> 1f }
                // Keep widths consistent enough for the compact prototype.
                val x = startX + ci*(unit+gap)
                val rect = RectF(x, top + ri*(rowH+rowGap), x+unit*extra, top + ri*(rowH+rowGap)+rowH)
                val active = key == downKey
                val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom,
                        if (active) intArrayOf(0x99BDEBFF.toInt(),0x6685A9C8)
                        else intArrayOf(0x66FFFFFF,0x22D9EEFF,0x337A9DBB),
                        null, Shader.TileMode.CLAMP)
                    setShadowLayer(5f, 0f, 3f, 0x66000000)
                }
                canvas.drawRoundRect(rect, 11f, 11f, keyPaint)
                keyPaint.clearShadowLayer()
                keyPaint.shader = null
                keyPaint.style = Paint.Style.STROKE
                keyPaint.strokeWidth = 1.7f
                keyPaint.color = 0xBFFFFFFF.toInt()
                canvas.drawRoundRect(rect, 11f, 11f, keyPaint)
                keyPaint.style = Paint.Style.FILL
                keyPaint.color = Color.WHITE
                keyPaint.textAlign = Paint.Align.CENTER
                keyPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                keyPaint.textSize = when(key) { "SPACE" -> 12f; "中/EN" -> 12f; else -> 18f }
                val label = when(key) { "SPACE" -> "空格"; "ENTER" -> "↵"; "SETTINGS" -> "⚙"; else -> key }
                canvas.drawText(label, rect.centerX(), rect.centerY()- (keyPaint.descent()+keyPaint.ascent())/2, keyPaint)
                bounds.add(rect to key)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when(event.action) {
            MotionEvent.ACTION_DOWN -> {
                downKey = bounds.firstOrNull { it.first.contains(event.x,event.y) }?.second
                invalidate(); return true
            }
            MotionEvent.ACTION_UP -> {
                val key = bounds.firstOrNull { it.first.contains(event.x,event.y) }?.second
                downKey = null; invalidate()
                when(key) {
                    "⌫" -> onKey("BACK")
                    "SPACE" -> onKey("SPACE")
                    "ENTER" -> onKey("ENTER")
                    "⚙" -> onKey("SETTINGS")
                    "⇧", "?123", "中/EN" -> { /* visual mode keys in this starter build */ }
                    else -> key?.let { onKey(it) }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { downKey = null; invalidate(); return true }
        }
        return true
    }
}
