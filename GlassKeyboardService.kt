package com.qipanovo.liquidglasskeyboard

import android.inputmethodservice.InputMethodService
import android.view.View

class GlassKeyboardService : InputMethodService() {
    override fun onCreateInputView(): View {
        return GlassKeyboardView(this) { action ->
            val ic = currentInputConnection ?: return@GlassKeyboardView
            when (action) {
                "BACK" -> ic.deleteSurroundingText(1, 0)
                "SPACE" -> ic.commitText(" ", 1)
                "ENTER" -> ic.commitText("\n", 1)
                "SETTINGS" -> {
                    val intent = android.content.Intent(this, SettingsActivity::class.java)
                    intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                }
                else -> ic.commitText(action, 1)
            }
        }
    }
}
