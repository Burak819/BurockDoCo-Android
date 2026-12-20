package com.burock.doco.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class HistoryEntry(
    val time: Long, val title: String, val url: String, val platform: Platform, val thumbnail: String?, val files: List<SavedFile>,
)

/** Finished downloads, newest first, at most [MAX] like on the desktop. */
class History(private val file: File) {
    private val state = MutableStateFlow(load())
    val entries: StateFlow<List<HistoryEntry>> = state

    @Synchronized
    fun add(entry: HistoryEntry) {
        state.value = (listOf(entry) + state.value).take(MAX)
        val fresh = File(file.path + ".new")
        fresh.writeText(JSONArray(state.value.map(::toJson)).toString())
        check(fresh.renameTo(file) || file.delete() && fresh.renameTo(file)) { "could not write $file" }
    }

    private fun load(): List<HistoryEntry> = runCatching {
        JSONArray(file.readText()).toList().mapNotNull { runCatching { fromJson(it as JSONObject) }.getOrNull() }
    }.getOrDefault(emptyList())

    private fun toJson(entry: HistoryEntry) = JSONObject().put("time", entry.time).put("title", entry.title).put("url", entry.url)
        .put("platform", entry.platform.name).put("thumbnail", entry.thumbnail).put("files", filesToJson(entry.files))

    private fun fromJson(json: JSONObject) = HistoryEntry(
        json.getLong("time"), json.getString("title"), json.getString("url"), Platform.valueOf(json.getString("platform")),
        json.text("thumbnail"), filesFromJson(json),
    )

    private companion object {
        const val MAX = 2000
    }
}
