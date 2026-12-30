package com.qipanovo.liquidglasskeyboard

import android.app.Activity
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class SettingsActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = 0xFF101923.toInt()
        window.navigationBarColor = 0xFF101923.toInt()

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

        fun addSeekSetting(
            label: String,
            key: String,
            initial: Int,
            min: Int,
            max: Int,
            suffix: String
        ) {
            val text = TextView(this).apply {
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 16f
                setPadding(0, 26, 0, 8)
            }

            val seek = SeekBar(this).apply {
                this.max = max - min
                progress = (prefs.getInt(key, initial) - min).coerceIn(0, this.max)
            }

            fun update() {
                val value = seek.progress + min
                text.text = "$label：$value$suffix"
                prefs.edit().putInt(key, value).apply()
            }

            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = update()
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })

            update()
            root.addView(text)
            root.addView(seek)
        }

        fun addSwitchSetting(label: String, key: String, default: Boolean) {
            val sw = Switch(this).apply {
                text = label
                textSize = 16f
                setTextColor(0xFFFFFFFF.toInt())
                isChecked = prefs.getBoolean(key, default)
                setPadding(0, 16, 0, 16)
                thumbTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
                trackTintList = ColorStateList.valueOf(0xFF5C7A99.toInt())
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean(key, checked).apply()
                }
            }
            root.addView(sw)
        }

        addSeekSetting("玻璃透明度", "opacity", 82, 30, 100, "%")
        addSeekSetting("键盘高度", "height", 270, 220, 420, " dp")
        addSeekSetting("水泡圆润度", "corner", 11, 4, 24, " dp")
        addSeekSetting("按键字号", "text_size", 18, 12, 24, " sp")
        addSeekSetting("剪贴板上限（未置顶）", "clipboard_limit", 50, 10, 200, " 条")

        val themeTitle = TextView(this).apply {
            text = "主题风格"
            textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 26, 0, 4)
        }
        root.addView(themeTitle)

        val radioGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
        }
        val currentTheme = prefs.getInt("theme_mode", 1)
        val themes = listOf(
            "浅色玻璃" to 0,
            "深色液态玻璃" to 1,
            "跟随系统" to 2
        )
        themes.forEach { (label, value) ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = label
                textSize = 15f
                setTextColor(0xFFFFFFFF.toInt())
                buttonTintList = ColorStateList.valueOf(0xFF80D8FF.toInt())
                isChecked = currentTheme == value
                setOnCheckedChangeListener { _, checked ->
                    if (checked) prefs.edit().putInt("theme_mode", value).apply()
                }
            }
            radioGroup.addView(rb)
        }
        root.addView(radioGroup)

        addSwitchSetting("按键振动", "vibrate", true)
        addSwitchSetting("按键音效", "sound", false)
        addSwitchSetting("显示水泡边框", "show_border", true)
        addSwitchSetting("显示水泡阴影", "show_shadow", true)
        addSwitchSetting("长按连续删除", "long_press_delete", true)
        addSwitchSetting("显示玻璃底板", "show_background", true)

        val reset = Button(this).apply {
            text = "恢复默认设置"
            textSize = 16f
            setTextColor(0xFF101923.toInt())
            setBackgroundColor(0xFF80D8FF.toInt())
            setPadding(0, 24, 0, 24)
            setOnClickListener {
                prefs.edit().clear().apply()
                recreate()
            }
        }
        root.addView(
            reset,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 30 }
        )

        val note = TextView(this).apply {
            text = "调整后重新弹出键盘生效。📋 打开剪贴板历史，可置顶、删除、清空未置顶；置顶项不占保存上限。"
            setTextColor(0xFFB9C7D5.toInt())
            textSize = 14f
            setPadding(0, 24, 0, 0)
        }
        root.addView(note)

        setContentView(ScrollView(this).apply { addView(root) })
    }
}
