package com.qipanovo.liquidglasskeyboard

import android.content.Context
import java.util.Locale

object PinyinEngine {

    private val words =
        mutableMapOf<String, MutableList<String>>()

    private var loaded = false

    @Synchronized
    fun load(context: Context) {
        if (loaded) return

        val tempWords =
            mutableMapOf<String, MutableList<String>>()

        var bodyStarted = false

        context.assets.open("luna_pinyin.dict.yaml")
            .bufferedReader(Charsets.UTF_8)
            .useLines { lines ->
                lines.forEach { rawLine ->
                    val line = rawLine.trim()

                    if (!bodyStarted) {
                        if (line == "...") {
                            bodyStarted = true
                        }
                        return@forEach
                    }

                    if (line.isEmpty() || line.startsWith("#")) {
                        return@forEach
                    }

                    val parts = line.split(Regex("\\s+"))

                    if (parts.size < 2) return@forEach

                    val word = parts[0]

                    val pinyin = parts[1]
                        .lowercase(Locale.ROOT)
                        .replace(Regex("[1-5]"), "")
                        .replace("'", "")

                    if (!pinyin.matches(Regex("[a-z]+"))) {
                        return@forEach
                    }

                    tempWords.getOrPut(pinyin) {
                        mutableListOf()
                    }.add(word)
                }
            }

        words.putAll(tempWords)
        loaded = true
    }

    fun getCandidates(pinyin: String): List<String> {
        val key = pinyin
            .lowercase(Locale.ROOT)
            .replace(" ", "")
            .replace("'", "")

        return words[key]?.distinct() ?: emptyList()
    }
}
