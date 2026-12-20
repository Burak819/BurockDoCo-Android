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
    private lateinit var file: File

    val lines = MutableStateFlow<List<String>>(emptyList())

    fun init(context: Context) {
        file = File(context.filesDir, "log.txt")
        // Only the latest lines help to find a problem.
        if (file.length() > MAX_BYTES) file.writeText(file.readLines().takeLast(SCREEN_LINES).joinToString("\n", postfix = "\n"))
    }

    @Synchronized
    fun add(text: String) {
        val line = "${LocalTime.now().format(time)} ${Redactor.clean(text)}"
        file.appendText(line + "\n")
        lines.value = (lines.value + line).takeLast(SCREEN_LINES)
    }

    @Synchronized
    fun clear() {
        file.delete()
        lines.value = emptyList()
    }
}
