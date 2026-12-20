package com.burock.doco.engine

/** Passed to yt-dlp as `--progress-template`. Raw numbers, "NA" when unknown. */
const val PROGRESS_TEMPLATE = "download:DOCO|%(progress.status)s|%(progress.downloaded_bytes)s|%(progress.total_bytes)s" +
    "|%(progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s|%(info.format_id)s"

data class ProgressLine(
    val finished: Boolean, val downloaded: Double?, val total: Double?, val speed: Double?, val eta: Double?, val formatId: String,
)

fun parseProgress(line: String): ProgressLine? {
    val fields = line.trim().removePrefix("DOCO|").takeIf { it != line.trim() }?.split('|', limit = 7)?.takeIf { it.size == 7 } ?: return null
    fun number(i: Int) = fields[i].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
    return ProgressLine(fields[0] == "finished", number(1), number(2) ?: number(3), number(4), number(5), fields[6])
}

/** Combines the streams of one video (picture, then sound) into one percentage. */
class OverallProgress(private val parts: List<Part>) {
    private val known = parts.all { it.size != null && it.size > 0 }
    private val done = BooleanArray(parts.size)

    private fun weight(i: Int) = if (known) parts[i].size!!.toDouble() else 1.0

    /** 0–100, or null while the size is unknown. */
    fun update(line: ProgressLine): Double? {
        val part = when {
            line.finished -> 1.0
            line.downloaded != null && (line.total ?: 0.0) > 0 -> (line.downloaded / line.total!!).coerceIn(0.0, 1.0)
            else -> return null
        }
        val at = parts.indexOfFirst { it.id == line.formatId }.takeIf { it >= 0 }
            ?: done.indexOfFirst { !it }.takeIf { it >= 0 } ?: parts.lastIndex
        if (part >= 1) done[at] = true
        val before = parts.indices.filter { it != at && done[it] }.sumOf(::weight)
        return ((before + weight(at) * part) / parts.indices.sumOf(::weight) * 100).coerceIn(0.0, 100.0)
    }
}

/** Seconds done, from ffmpeg's `-progress pipe:1`. */
fun parseFfmpegTime(line: String): Double? =
    line.trim().takeIf { it.startsWith("out_time_us=") }?.substringAfter('=')?.toDoubleOrNull()?.div(1_000_000)
