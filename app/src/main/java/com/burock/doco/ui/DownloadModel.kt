package com.burock.doco.ui

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.burock.doco.data.ClipboardLinks
import com.burock.doco.engine.AppLog
import com.burock.doco.engine.Downloads
import com.burock.doco.engine.EngineError
import com.burock.doco.engine.ErrorCode
import com.burock.doco.engine.Link
import com.burock.doco.engine.Platform
import com.burock.doco.engine.Post
import com.burock.doco.engine.Request
import com.burock.doco.engine.StopSignal
import com.burock.doco.engine.Stopped
import com.burock.doco.engine.detectLink
import com.burock.doco.engine.findLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlin.concurrent.thread

/** What the download screen shows under the link box. */
sealed interface Reading {
    data object Nothing : Reading

    data class Busy(val platform: Platform) : Reading

    data class Failed(val code: ErrorCode, val platform: Platform?) : Reading

    class Ready(val link: Link, val post: Post, val at: Long) : Reading {
        val info get() = post.info
    }
}

class DownloadModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val clipboard = ClipboardLinks(app)
    private val readingState = MutableStateFlow<Reading>(Reading.Nothing)
    private val optionsState = MutableStateFlow(Options())
    private val addedState = MutableStateFlow<Request?>(null)
    private val addedTitleState = MutableStateFlow("")
    private val offerState = MutableStateFlow<String?>(null)
    private val openEvents = Channel<Unit>(Channel.CONFLATED)

    /** The text in the link box; survives the end of the app's process. */
    val link: StateFlow<String> = saved.getStateFlow(LINK, "")
    val reading: StateFlow<Reading> = readingState
    val options: StateFlow<Options> = optionsState

    /** The download that was just put into the queue. */
    val added: StateFlow<Request?> = addedState
    val addedTitle: StateFlow<String> = addedTitleState

    /** A link found in the clipboard. */
    val offer: StateFlow<String?> = offerState

    /** Something was shared to the app: show the download screen. */
    val open = openEvents.receiveAsFlow()

    private var stop: StopSignal? = null

    /** When the link box was last changed. */
    private var linkSince = 0L

    init {
        if (link.value.isNotEmpty()) read(link.value, 0)
    }

    /** Waits a moment while the user types; a complete link starts at once. */
    fun setLink(text: String, typed: Boolean) {
        if (text == link.value && readingState.value !is Reading.Failed) return
        saved[LINK] = text
        linkSince = System.currentTimeMillis()
        lookAtClipboard()
        addedState.value = null
        read(text, if (typed) 600 else 0)
    }

    fun readAgain() = read(link.value, 0)

    /** False if the clipboard holds no text. */
    fun paste(): Boolean {
        val text = clipboard.text()?.trim().orEmpty()
        if (text.isEmpty()) return false
        val found = findLink(text)
        // A link that was pasted by hand needs no offer any more.
        if (found != null) clipboard.done(found)
        offerState.value = null
        setLink(found ?: text.lineSequence().first().take(200), typed = false)
        return true
    }

    /** Text from another app's share menu. */
    fun share(text: String) {
        val found = findLink(text)
        if (found != null) clipboard.done(found)
        setLink(found ?: text.trim().lineSequence().first().take(200), typed = false)
        openEvents.trySend(Unit)
    }

    /** The app came to the front. While a link is open only one that was copied after it is of interest. */
    fun lookAtClipboard() {
        offerState.value = clipboard.newLink(if (link.value.isBlank()) 0 else linkSince)?.takeIf { it != link.value }
    }

    fun answerOffer(use: Boolean) {
        val offered = offerState.value ?: return
        clipboard.done(offered)
        offerState.value = null
        if (use) setLink(offered, typed = false)
    }

    fun choose(change: Options.() -> Options) {
        val ready = readingState.value as? Reading.Ready ?: return
        optionsState.value = optionsState.value.change().fittedTo(ready.info)
    }

    fun download() {
        val ready = readingState.value as? Reading.Ready ?: return
        val request = optionsState.value.toRequest(ready.info, ready.link.url)
        if (request.items?.isEmpty() == true) return
        Downloads.enqueue(request, ready.post, ready.at)
        saved[LINK] = ""
        lookAtClipboard()
        readingState.value = Reading.Nothing
        addedTitleState.value = ready.info.title
        addedState.value = request
    }

    private fun read(text: String, wait: Long) {
        // A slow answer to the link before must not appear any more.
        stop?.let { old -> viewModelScope.launch(Dispatchers.IO) { old.stop() } }
        stop = null
        readingState.value = Reading.Nothing
        if (text.isBlank()) return
        val mine = StopSignal().also { stop = it }
        viewModelScope.launch {
            delay(wait)
            if (stop !== mine) return@launch
            val found = try {
                detectLink(text)
            } catch (e: EngineError) {
                readingState.value = Reading.Failed(e.code, null)
                return@launch
            }
            readingState.value = Reading.Busy(found.platform)
            // Not bound to this scope: reading blocks, and the signal ends it.
            launch(Dispatchers.IO) {
                val result = try {
                    val at = System.currentTimeMillis()
                    Reading.Ready(found, Downloads.read(found, mine), at)
                } catch (_: Stopped) {
                    return@launch
                } catch (e: EngineError) {
                    AppLog.add("Reading a ${found.platform} link: $e")
                    Reading.Failed(e.code, found.platform)
                } catch (e: Exception) {
                    AppLog.add("Reading a ${found.platform} link: ${e.stackTraceToString()}")
                    Reading.Failed(ErrorCode.INTERNAL, found.platform)
                }
                launch(Dispatchers.Main) {
                    if (stop !== mine) return@launch
                    if (result is Reading.Ready) optionsState.value = Options().fittedTo(result.info)
                    readingState.value = result
                }
            }
        }
    }

    override fun onCleared() {
        val last = stop ?: return
        thread { last.stop() }
    }

    /** True once: Android asks the user, and remembers a "no" itself. */
    fun askForNotifications(): Boolean {
        val prefs = getApplication<Application>().getSharedPreferences("ui", Context.MODE_PRIVATE)
        if (prefs.getBoolean("asked_notifications", false)) return false
        prefs.edit { putBoolean("asked_notifications", true) }
        return true
    }

    // ------------------------------------------------------------------ the queue panel

    private val seenAtState = MutableStateFlow(System.currentTimeMillis())

    /** Downloads that finished after this moment are still news. */
    val queueSeenAt: StateFlow<Long> = seenAtState

    fun queueSeen() {
        seenAtState.value = System.currentTimeMillis()
    }

    private companion object {
        const val LINK = "link"
    }
}
