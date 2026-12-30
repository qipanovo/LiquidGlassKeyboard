package com.qipanovo.liquidglasskeyboard

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class GlassKeyboardService : InputMethodService(), GlassKeyboardView.Host {

    private data class ClipEntry(
        var text: String,
        var pinned: Boolean = false,
        var time: Long = System.currentTimeMillis()
    )

    private var keyboardView: GlassKeyboardView? = null
    private val composing = StringBuilder()
    private var chineseMode = true
    @Volatile private var dictionaryReady = false

    private val clipboardEntries = ArrayList<ClipEntry>()
    private val prefs by lazy {
        getSharedPreferences("glass_keyboard", Context.MODE_PRIVATE)
    }

    private val clipListener =
        object : ClipboardManager.OnPrimaryClipChangedListener {
            override fun onPrimaryClipChanged() {
                syncCurrentClipboard()
            }
        }

    override fun onCreate() {
        super.onCreate()
        Thread {
            try {
                PinyinEngine.load(applicationContext)
                dictionaryReady = true
                Handler(Looper.getMainLooper()).post { updateCandidates() }
            } catch (_: Exception) { }
        }.start()
        window?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window?.window?.setDimAmount(0f)

        loadClipboardHistory()
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.addPrimaryClipChangedListener(clipListener)
        } catch (_: Exception) { }
    }

    override fun onDestroy() {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.removePrimaryClipChangedListener(clipListener)
        } catch (_: Exception) { }
        super.onDestroy()
    }

    override fun onCreateInputView(): View =
        keyboardView ?: GlassKeyboardView(this, this).also {
            it.setBackgroundColor(Color.TRANSPARENT)
            keyboardView = it
        }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        syncCurrentClipboard()
        composing.clear()
        keyboardView?.setCandidates(emptyList())
        keyboardView?.closePanel()
        keyboardView?.reloadPrefs()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        commitComposing()
        super.onFinishInputView(finishingInput)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    private fun updateCandidates() {
        keyboardView?.setCandidates(
            if (dictionaryReady) PinyinEngine.getCandidates(composing.toString()) else emptyList()
        )
    }

    private fun commitComposing() {
        if (composing.isEmpty()) return
        val word = (if (dictionaryReady) PinyinEngine.getCandidates(composing.toString()).firstOrNull() else null)
            ?: composing.toString()
        currentInputConnection?.commitText(word, 1)
        composing.clear()
        keyboardView?.setCandidates(emptyList())
    }

    override fun onText(text: String) {
        val ic = currentInputConnection ?: return
        if (chineseMode && text.length == 1 && text[0].lowercaseChar() in 'a'..'z') {
            composing.append(text.lowercase())
            ic.setComposingText(composing.toString(), 1)
            updateCandidates()
            return
        }
        if (chineseMode && text == " " && composing.isNotEmpty()) {
            commitComposing()
            return
        }
        commitComposing()
        ic.commitText(text, 1)
    }

    override fun onBackspace() {
        val ic = currentInputConnection ?: return
        if (composing.isNotEmpty()) {
            composing.deleteAt(composing.lastIndex)
            if (composing.isEmpty()) {
                ic.setComposingText("", 1)
                ic.finishComposingText()
            } else {
                ic.setComposingText(composing.toString(), 1)
            }
            updateCandidates()
            return
        }
        ic.deleteSurroundingText(1, 0)
    }

    override fun onLanguageChanged(chinese: Boolean) {
        commitComposing()
        chineseMode = chinese
    }

    override fun onCandidateSelected(word: String) {
        if (composing.isEmpty()) return
        currentInputConnection?.commitText(word, 1)
        composing.clear()
        keyboardView?.setCandidates(emptyList())
    }

    override fun onEnter() {
        if (composing.isNotEmpty()) {
            commitComposing()
            return
        }
        val ic = currentInputConnection ?: return
        val ei = currentInputEditorInfo
        val action = ei?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)
        val noEnterAction = ei != null &&
            (ei.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (!noEnterAction && action != null &&
            action != EditorInfo.IME_ACTION_NONE &&
            action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            ic.commitText("\n", 1)
        }
    }

    override fun onOpenSettings() {
        val intent = Intent(this, SettingsActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    override fun onOpenClipboard() {
        syncCurrentClipboard()
        keyboardView?.showClipboard(getClipItems())
    }

    override fun onOpenTranslate() {
        keyboardView?.showTranslate(getTextForTranslate())
    }

    override fun onTranslate(source: String, lang: String) {
        val view = keyboardView ?: return
        val text = source.trim()
        if (text.isEmpty()) {
            view.showTranslateError("没有可翻译的文字")
            return
        }
        view.setTranslateLoading()
        Thread {
            val result = try { translate(text, lang) } catch (_: Exception) { null }
            Handler(Looper.getMainLooper()).post {
                if (result.isNullOrBlank()) {
                    view.showTranslateError("翻译失败，请检查网络")
                } else {
                    view.showTranslateResult(result)
                }
            }
        }.start()
    }

    override fun onPaste(text: String) {
        commitComposing()
        currentInputConnection?.commitText(text, 1)
    }

    override fun onTogglePinClipboard(index: Int) {
        if (index in clipboardEntries.indices) {
            clipboardEntries[index].pinned = !clipboardEntries[index].pinned
            sortAndTrimClipboard()
        
