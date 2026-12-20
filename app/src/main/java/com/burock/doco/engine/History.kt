package com.burock.doco.engine

import android.content.Context
import androidx.room3.ColumnTypeConverter
import androidx.room3.ColumnTypeConverters
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** A finished download. [request] makes it possible to download the same again. */
@Entity(tableName = "history")
data class HistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long, val title: String, val channel: String?, val thumbnail: String?,
    val request: Request, val files: List<SavedFile>,
) {
    val platform get() = request.platform
    val size get() = files.sumOf { it.size }

    /** A post can hold videos and photos; then it belongs to both. */
    fun has(kind: MediaKind) = files.any { it.kind == kind }

    /** The desktop searches the same four. */
    fun matches(text: String): Boolean {
        val wanted = searchable(text.trim())
        return wanted.isEmpty() || (listOfNotNull(title, channel, platform.displayName) + files.map { it.label }).any { wanted in searchable(it) }
    }
}

/** Every i is the same one: "ışık" is found with "isik"'s i, and "Instagram" in a Turkish phone with "instagram". */
private fun searchable(text: String) = text.replace('İ', 'i').replace('I', 'i').replace('ı', 'i').lowercase(Locale.ROOT)

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY time DESC, id DESC")
    fun all(): Flow<List<HistoryEntry>>

    @Insert
    suspend fun insert(entry: HistoryEntry)

    /** Keeps the newest [count], like the desktop. */
    @Query("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY time DESC, id DESC LIMIT :count)")
    suspend fun trim(count: Int)

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM history")
    suspend fun clear()
}

class HistoryConverters {
    @ColumnTypeConverter
    fun requestToText(request: Request): String = request.toJson().toString()

    @ColumnTypeConverter
    fun textToRequest(text: String): Request = Request.parse(JSONObject(text))

    @ColumnTypeConverter
    fun filesToText(files: List<SavedFile>): String = filesToJson(files).toString()

    @ColumnTypeConverter
    fun textToFiles(text: String): List<SavedFile> = filesFromJson(JSONArray(text))
}

@Database(entities = [HistoryEntry::class], version = 1)
@ColumnTypeConverters(HistoryConverters::class)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun history(): HistoryDao
}

/** Finished downloads, newest first. */
class History(context: Context, scope: CoroutineScope) {
    private val dao = Room.databaseBuilder<HistoryDatabase>(context, "history.db").setDriver(AndroidSQLiteDriver()).build().history()

    /** Null until it has been read. */
    val entries: StateFlow<List<HistoryEntry>?> = dao.all().stateIn(scope, SharingStarted.Eagerly, null)

    suspend fun add(entry: HistoryEntry) {
        dao.insert(entry)
        dao.trim(MAX)
    }

    suspend fun remove(id: Long) = dao.delete(id)

    suspend fun clear() = dao.clear()

    private companion object {
        const val MAX = 2000
    }
}
