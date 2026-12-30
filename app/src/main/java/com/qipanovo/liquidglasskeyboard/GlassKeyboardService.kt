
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

    @Volatile
    private var dictionaryReady = false

    private val clipboardEntries = ArrayList<ClipEntry>()

    private val prefs by lazy {
        getSharedPreferences("glass_keyboard", Context.MODE_PRIVATE)
    }

    private val mainHandler = Handler(Looper.getMainLooper())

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
                mainHandler.post {
                    updateCandidates()
                }
            } catch (_: Exception) {
                dictionaryReady = false
            }
        }.start()

        window?.window?.setBackgroundDrawable(
            ColorDrawable(Color.TRANSPARENT)
        )
        window?.window?.setDimAmount(0f)

        loadClipboardHistory()

        try {
            val cm = getSystemService(
                Context.CLIPBOARD_SERVICE
            ) as ClipboardManager

            cm.addPrimaryClipChangedListener(clipListener)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        try {
            val cm = getSystemService(
                Context.CLIPBOARD_SERVICE
            ) as ClipboardManager

            cm.removePrimaryClipChangedListener(clipListener)
        } catch (_: Exception) {
        }

        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        return keyboardView ?: GlassKeyboardView(this, this).also {
            it.setBackgroundColor(Color.TRANSPARENT)
            keyboardView = it
        }
    }

    override fun onStartInputView(
        info: EditorInfo?,
        restarting: Boolean
    ) {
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

    override fun onEvaluateFullscreenMode(): Boolean {
        return false
    }

    private fun updateCandidates() {
        val list = if (dictionaryReady) {
            PinyinEngine.getCandidates(composing.toString())
        } else {
            emptyList()
        }

        keyboardView?.setCandidates(list)
    }

    private fun commitComposing() {
        if (composing.isEmpty()) return

        val word = if (dictionaryReady) {
            PinyinEngine.getCandidates(composing.toString())
                .firstOrNull()
        } else {
            null
        } ?: composing.toString()

        currentInputConnection?.commitText(word, 1)

        composing.clear()
        keyboardView?.setCandidates(emptyList())
    }

    override fun onText(text: String) {
        val ic = currentInputConnection ?: return

        if (
            chineseMode &&
            text.length == 1 &&
            text[0].lowercaseChar() in 'a'..'z'
        ) {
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

        if (
            !noEnterAction &&
            action != null &&
            action != EditorInfo.IME_ACTION_NONE &&
            action != EditorInfo.IME_ACTION_UNSPECIFIED
        ) {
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
            val translated = try {
                translate(text, lang)
            } catch (_: Exception) {
                null
            }

            mainHandler.post {
                if (translated.isNullOrBlank()) {
                    view.showTranslateError("翻译失败，请检查网络")
                } else {
                    view.showTranslateResult(translated)
                }
            }
        }.start()
    }

    override fun onPaste(text: String) {
        commitComposing()
        currentInputConnection?.commitText(text, 1)
    }

    override fun onTogglePinClipboard(index: Int) {
        if (index !in clipboardEntries.indices) return

        clipboardEntries[index].pinned =
            !clipboardEntries[index].pinned

        sortAndTrimClipboard()
        keyboardView?.updateClipboard(getClipItems())
    }

    override fun onDeleteClipboard(index: Int) {
        if (index !in clipboardEntries.indices) return

        clipboardEntries.removeAt(index)

        sortAndTrimClipboard()
        keyboardView?.updateClipboard(getClipItems())
    }

    override fun onClearUnpinnedClipboard() {
        clipboardEntries.removeAll {
            !it.pinned
        }

        saveClipboardHistory()
        keyboardView?.updateClipboard(getClipItems())
    }

    override fun onTranslateClipboardTop() {
        syncCurrentClipboard()

        val text = clipboardEntries.firstOrNull()?.text

        if (text.isNullOrBlank()) {
            keyboardView?.showTranslate("")
            keyboardView?.showTranslateError("剪贴板为空")
            return
        }

        keyboardView?.showTranslate(text)
    }

    private fun getTextForTranslate(): String {
        val ic = currentInputConnection ?: return ""

        val selected = ic.getSelectedText(0)?.toString()

        if (!selected.isNullOrBlank()) {
            return selected
        }

        return ic.getTextBeforeCursor(500, 0)
            ?.toString()
            ?.trim()
            .orEmpty()
    }

    private fun translate(
        text: String,
        lang: String
    ): String? {
        val encodedText = URLEncoder.encode(text, "UTF-8")
        val languagePair = "auto|$lang"

        val url = URL(
            "https://api.mymemory.translated.net/get" +
                "?q=$encodedText" +
                "&langpair=$languagePair"
        )

        val connection =
            url.openConnection() as HttpURLConnection

        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.setRequestProperty(
                "User-Agent",
                "LiquidGlassKeyboard"
            )

            val response = connection.inputStream
                .bufferedReader()
                .use { it.readText() }

            val json = JSONObject(response)
            val data = json.optJSONObject("responseData")

            data?.optString("translatedText")
                ?.takeIf { it.isNotBlank() }
        } finally {
            connection.disconnect()
        }
    }

    private fun syncCurrentClipboard() {
        try {
            val cm = getSystemService(
                Context.CLIPBOARD_SERVICE
            ) as ClipboardManager

            val clip = cm.primaryClip ?: return
            if (clip.itemCount <= 0) return

            val text = clip.getItemAt(0)
                .coerceToText(this)
                .toString()
                .trim()

            if (text.isEmpty()) return

            val existing = clipboardEntries.firstOrNull {
                it.text == text
            }

            if (existing != null) {
                existing.time = System.currentTimeMillis()
            } else {
                clipboardEntries.add(
                    ClipEntry(text)
                )
            }

            sortAndTrimClipboard()

        } catch (_: Exception) {
        }
    }

    private fun loadClipboardHistory() {
        clipboardEntries.clear()

        try {
            val raw = prefs.getString(
                "clipboard_history",
                "[]"
            ) ?: "[]"

            val array = JSONArray(raw)

            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue

                val text = item.optString("text")
                if (text.isBlank()) continue

                clipboardEntries.add(
                    ClipEntry(
                        text = text,
                        pinned = item.optBoolean("pinned", false),
                        time = item.optLong(
                            "time",
                            System.currentTimeMillis()
                        )
                    )
                )
            }
        } catch (_: Exception) {
            clipboardEntries.clear()
        }

        sortAndTrimClipboard()
    }

    private fun saveClipboardHistory() {
        try {
            val array = JSONArray()

            clipboardEntries.forEach { entry ->
                val item = JSONObject()

                item.put("text", entry.text)
                item.put("pinned", entry.pinned)
                item.put("time", entry.time)

                array.put(item)
            }

            prefs.edit()
                .putString("clipboard_history", array.toString())
                .apply()

        } catch (_: Exception) {
        }
    }

    private fun sortAndTrimClipboard() {
        clipboardEntries.sortWith(
            compareByDescending<ClipEntry> { it.pinned }
                .thenByDescending { it.time }
        )

        val limit = prefs.getInt(
            "clipboard_limit",
            50
        ).coerceIn(10, 200)

        var unpinnedCount = 0

        val iterator = clipboardEntries.iterator()

        while (iterator.hasNext()) {
            val entry = iterator.next()

            if (!entry.pinned) {
                unpinnedCount++

                if (unpinnedCount > limit) {
                    iterator.remove()
                }
            }
        }

        saveClipboardHistory()
    }

    private fun getClipItems(): List<ClipItem> {
        return clipboardEntries.map {
            ClipItem(
                text = it.text,
                pinned = it.pinned
            )
        }
    }
}
