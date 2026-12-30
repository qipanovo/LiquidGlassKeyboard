package com.qipanovo.liquidglasskeyboard

import android.content.Intent
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.view.View
import android.view.inputmethod.EditorInfo

class GlassKeyboardService : InputMethodService() {

    private var keyboardView: GlassKeyboardView? = null

    override fun onCreateInputView(): View {
        return keyboardView ?: GlassKeyboardView(this) { action ->
            handleKey(action)
        }.also {
            it.setBackgroundColor(Color.TRANSPARENT)
            keyboardView = it
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        keyboardView?.reloadPrefs()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    private fun handleKey(action: String) {
        when (action) {
            "SETTINGS" -> {
                val intent = Intent(this, SettingsActivity::class.java)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            }
            else -> {
                val ic = currentInputConnection ?: return
                when (action) {
                    "BACK" -> ic.deleteSurroundingText(1, 0)
                    "SPACE" -> ic.commitText(" ", 1)
                    "ENTER" -> ic.commitText("\n", 1)
                    else -> ic.commitText(action, 1)
                }
            }
        }
    }
}
