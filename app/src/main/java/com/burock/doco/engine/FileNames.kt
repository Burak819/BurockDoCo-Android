package com.burock.doco.engine

private const val MAX_LENGTH = 150

/** Android allows 255 bytes; Turkish letters take two and emojis four, and " - 12 (3).mp4" comes after the name. */
private const val MAX_BYTES = 225

/** The file name without its extension: the title, with the characters replaced that the desktop replaces too. */
fun fileStem(title: String): String {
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
            if (bytes <= MAX_BYTES) appendCodePoint(it)
        }
    }.trimEnd('.', ' ').trimStart('.', ' ')
    return stem.ifEmpty { "video" }
}
