package com.presenterpal.app.captions

private const val CaptionTextLimit = 240
private val captionWhitespace = Regex("[\\p{Cc}\\s]+")

/** Holds a short window of finalized speech and the recognizer's latest draft phrase. */
internal class CaptionTranscript {
    private var finalized = ""

    fun update(text: String, isFinal: Boolean): String {
        val phrase = text.replace(captionWhitespace, " ").trim()
        val visible = captionTail(listOf(finalized, phrase).filter(String::isNotEmpty).joinToString(" "))
        if (isFinal) finalized = visible
        return visible
    }

    fun clear() { finalized = "" }

    private fun captionTail(text: String): String {
        if (text.length <= CaptionTextLimit) return text
        val start = text.length - CaptionTextLimit
        val firstWord = if (text[start - 1] == ' ') start else text.indexOf(' ', start) + 1
        return text.substring(if (firstWord > 0) firstWord else start).dropWhile { it.isLowSurrogate() }
    }
}
