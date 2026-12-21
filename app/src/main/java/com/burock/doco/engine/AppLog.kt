package com.burock.doco.engine

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter

object AppLog {
    private const val SCREEN_LINES = 400
    private const val MAX_BYTES = 1_000_000
    private val time = DateTimeFormatter.ofPattern("HH:mm:ss")
    private const val MAX_LINE = 4000
    private var file: File? = null

    val lines = MutableStateFlow<List<String>>(emptyList())

    fun init(context: Context) {
        val file = File(context.filesDir, "log.txt").also { this.file = it }
        // Only the latest lines help to find a problem.
        if (file.length() > MAX_BYTES) runCatching {
            file.writeText(file.readLines().takeLast(SCREEN_LINES).joinToString("\n", postfix = "\n"))
        }.onFailure { file.delete() }
    }

    /** Never fails: it is also called while something else is failing, for example because the disk is full. */
    @Synchronized
    fun add(text: String) {
        val line = "${LocalTime.now().format(time)} ${Redactor.clean(text).take(MAX_LINE)}"
        runCatching { file?.appendText(line + "\n") }
        lines.value = (lines.value + line).takeLast(SCREEN_LINES)
    }

    @Synchronized
    fun clear() {
        file?.delete()
        lines.value = emptyList()
    }
}
