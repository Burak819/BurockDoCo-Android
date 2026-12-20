package com.burock.doco.engine

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MAX_LENGTH = 150

/** Android allows 255 bytes; Turkish letters take two and emojis four, and " - 12 (3).mp4" comes after the name. */
private const val MAX_BYTES = 225

/**
 * The file name without its extension: the title, with the characters replaced that the desktop replaces too. [room]
 * bytes are left free for something that is added to it.
 */
fun fileStem(title: String, room: Int = 0): String {
    val clean = title.mapNotNull {
        when {
            it in "<>\"|?*" -> null
            it in ":/\\" -> '-'
            it.isISOControl() -> ' '
            else -> it
        }
    }.joinToString("").split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    val stem = buildString {
        var bytes = 0
        clean.codePoints().limit(MAX_LENGTH.toLong()).forEach {
            bytes += String(Character.toChars(it)).toByteArray().size
            if (bytes <= MAX_BYTES - room) appendCodePoint(it)
        }
    }.trimEnd('.', ' ').trimStart('.', ' ')
    return stem.ifEmpty { "video" }
}

private val STORY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm", Locale.ROOT)

/** "kullanici hikâye 2026-12-20 18.42": [title] is "kullanici hikâye", [time] the moment of the download. */
internal fun storyFileName(title: String, time: LocalDateTime) = "${fileStem(title, room = 24)} ${time.format(STORY_TIME)}"
