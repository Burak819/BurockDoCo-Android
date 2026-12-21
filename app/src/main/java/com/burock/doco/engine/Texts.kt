package com.burock.doco.engine

import android.content.Context
import androidx.annotation.StringRes
import com.burock.doco.R
import java.util.Locale

/* How the engine's numbers and states read, for the screens and the notifications alike. */

@get:StringRes
val JobState.label
    get() = when (this) {
        JobState.QUEUED -> R.string.state_queued
        JobState.WAITING -> R.string.state_waiting
        JobState.PREPARING -> R.string.state_preparing
        JobState.DOWNLOADING -> R.string.state_downloading
        JobState.REPAIRING -> R.string.state_repairing
        JobState.CONVERTING -> R.string.state_converting
        JobState.SAVING -> R.string.state_saving
        JobState.PAUSED -> R.string.state_paused
        JobState.INTERRUPTED -> R.string.state_interrupted
        JobState.DONE -> R.string.state_done
        JobState.FAILED -> R.string.state_failed
    }

@get:StringRes
val Interruption.label
    get() = when (this) {
        Interruption.BACKGROUND -> R.string.why_background
        Interruption.TIME_LIMIT -> R.string.why_time_limit
        Interruption.REBOOT -> R.string.why_reboot
        Interruption.CLOSED -> R.string.why_closed
        Interruption.NETWORK -> R.string.why_network
    }

@get:StringRes
val RepairResult.label
    get() = when (this) {
        RepairResult.REPAIRED -> R.string.repaired_done
        RepairResult.ALREADY_FINE -> R.string.repaired_fine
        RepairResult.CONVERTED -> R.string.repaired_converted
    }

private val Context.locale: Locale get() = resources.configuration.locales[0]

/** "%46" in Turkish, "46%" in English. */
fun formatPercent(context: Context, percent: Double): String = context.getString(R.string.percent, percent.toInt())

fun formatSpeed(context: Context, bytesPerSecond: Double): String = context.getString(R.string.per_second, formatSize(context, bytesPerSecond))

fun formatLeft(context: Context, seconds: Double): String = context.getString(R.string.time_left, formatTime(seconds))

/** "6,2 MB" */
fun formatSize(context: Context, bytes: Double): String = when {
    bytes < 1_000_000 -> String.format(context.locale, "%.0f KB", bytes / 1000)
    bytes < 1_000_000_000 -> String.format(context.locale, if (bytes < 100_000_000) "%.1f MB" else "%.0f MB", bytes / 1_000_000)
    else -> String.format(context.locale, "%.2f GB", bytes / 1_000_000_000)
}

/** "tr" → "Türkçe" in Turkish, "Turkish" in English; null if nobody knows the language. */
fun formatLanguage(context: Context, code: String): String? =
    Locale.forLanguageTag(code).getDisplayLanguage(context.locale).takeIf { it.isNotEmpty() && it != code }

/** "12:04", "1:02:04" */
fun formatTime(seconds: Double): String {
    val s = Math.round(seconds)
    return if (s < 3600) "%02d:%02d".format(Locale.ROOT, s / 60, s % 60) else "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60)
}
