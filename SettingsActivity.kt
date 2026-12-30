package com.qipanovo.liquidglasskeyboard

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.*

class SettingsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("glass_keyboard", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 28)
            setBackgroundColor(0xFF101923.toInt())
        }
        val title = TextView(this).apply {
            text = "液态玻璃键盘设置"
            textSize = 24f
            setTextColor(0xFFFFFFFF.toInt())
        }
        root.addView(title)
        fun addSetting(label: String, key: String, initial: Int, max: Int, suffix: String) {
            val text = TextView(this).apply {
                setTextColor(0xFFFFFFFF.toInt()); textSize = 16f
                setPadding(0, 28, 0, 8)
            }
            val seek = SeekBar(this).apply { this.max = max; progress = prefs.getInt(key, initial) }
            fun update() { text.text = "$label：${seek.progress}$suffix"; prefs.edit().putInt(key, seek.progress).apply() }
            seek.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = update()
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
            update(); root.addView(text); root.addView(seek)
        }
        addSetting("玻璃透明度", "opacity", 82, 100, "%")
        addSetting("键盘高度", "height", 260, 360, "（高度档位）")
        val note = TextView(this).apply {
            text = "调整后重新打开键盘生效。当前版本为基础演示版。"
            setTextColor(0xFFB9C7D5.toInt()); textSize = 14f
            setPadding(0, 28, 0, 0)
        }
        root.addView(note)
        setContentView(ScrollView(this).apply { addView(root) })
    }
}
