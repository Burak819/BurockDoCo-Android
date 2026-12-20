package com.burock.doco.engine

class Formats(val video: List<String>, val audio: List<String>, val heights: Set<Int>)

/** Reads the table printed by `yt-dlp -F`. */
fun readFormats(output: String): Formats {
    val size = Regex("""\b(\d{2,5})x(\d{2,5})\b""")
    val rows = output.lines().dropWhile { !it.trim().startsWith("-----") }.drop(1)
        .filter { it.contains('|') && !it.contains("images") && !it.contains("storyboard") }
    val (video, rest) = rows.partition { size.containsMatchIn(it) }
    fun ids(list: List<String>) = list.map { it.trim().substringBefore(' ') }
    return Formats(
        ids(video), ids(rest.filter { it.contains("audio only") }),
        video.map { row -> size.find(row)!!.groupValues.drop(1).minOf { it.toInt() } }.toSortedSet(),
    )
}
