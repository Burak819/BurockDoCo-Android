package com.burock.doco.ui

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.burock.doco.data.ClipboardLinks
import com.burock.doco.data.DownloadSettings
import com.burock.doco.data.SettingsStore
import com.burock.doco.engine.AppLog
import com.burock.doco.engine.Downloads
import com.burock.doco.engine.EngineError
import com.burock.doco.engine.ErrorCode
import com.burock.doco.engine.Link
import com.burock.doco.engine.Platform
import com.burock.doco.engine.Post
import com.burock.doco.engine.PowerSettings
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.thread

/** What the download screen shows under the link box. */
sealed interface Reading {
    data object Nothing : Reading

    data class Busy(val platform: Platform) : Reading

    /** Without internet nothing can be read; the link can still go into the queue. */
    data class Offline(val link: Link) : Reading

    data class Failed(val code: ErrorCode, val platform: Platform?) : Reading

    class Ready(val link: Link, val post: Post, val at: Long) : Reading {
        val info get() = post.info
    }
}

class DownloadModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val clipboard = ClipboardLinks(app)
    private val store = SettingsStore(app)
    private val settingsState = MutableStateFlow(runBlocking { store.downloads.first() })
    val settings: StateFlow<DownloadSettings> = settingsState

    private val readingState = MutableStateFlow<Reading>(Reading.Nothing)
    private val optionsState = MutableStateFlow(defaults())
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
        viewModelScope.launch {
            Downloads.online.collect { online ->
                val now = readingState.value
                if (online && now is Reading.Offline || !online && now is Reading.Busy) readAgain()
            }
        }
    }

    private fun defaults() = settingsState.value.let { Options(tier = it.quality, best = it.best) }

    fun change(change: DownloadSettings.() -> DownloadSettings) {
        val new = settingsState.value.change()
        settingsState.value = new
        viewModelScope.launch { store.saveDownloads(new) }
        lookAtClipboard()
    }

    /** The settings' defaults, also for a link that is open. */
    fun reset() {
        change { DownloadSettings() }
        choose { defaults() }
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
        offerState.value = if (!settingsState.value.clipboard) null
        else clipboard.newLink(if (link.value.isBlank()) 0 else linkSince)?.takeIf { it != link.value }
    }

    fun answerOffer(use: Boolean) {
        val offered = offerState.value ?: return
        clipboard.done(offered)
        offerState.value = null
        if (use) setLink(offered, typed = false)
    }

    fun choose(change: Options.() -> Options) {
        val new = optionsState.value.change()
        optionsState.value = (readingState.value as? Reading.Ready)?.let { new.fittedTo(it.info) } ?: new
    }

    fun download() {
        val ready = readingState.value as? Reading.Ready ?: return
        val request = withSettings(optionsState.value.toRequest(ready.info, ready.link.url))
        if (request.items?.isEmpty() == true) return
        Downloads.enqueue(request, ready.post, ready.at)
        added(request, ready.info.title)
    }

    /** Puts a link nobody could read into the queue, where it waits for the internet. */
    fun downloadLater() {
        val link = (readingState.value as? Reading.Offline)?.link ?: return
        val request = withSettings(optionsState.value.toRequest(link))
        Downloads.enqueue(request)
        added(request, link.url.substringAfter("://").removePrefix("www."))
    }

    private fun withSettings(request: Request) = settingsState.value.let {
        request.copy(turkishAudio = it.turkishAudio, originalSound = it.originalSound, realGifs = it.realGifs)
    }

    private fun added(request: Request, title: String) {
        saved[LINK] = ""
        lookAtClipboard()
        readingState.value = Reading.Nothing
        addedTitleState.value = title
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
            if (!Downloads.online.value) {
                optionsState.value = defaults()
                readingState.value = Reading.Offline(found)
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
                    if (e.code == ErrorCode.NETWORK && !Downloads.online.value) Reading.Offline(found) else Reading.Failed(e.code, found.platform)
                } catch (e: Exception) {
                    AppLog.add("Reading a ${found.platform} link: ${e.stackTraceToString()}")
                    Reading.Failed(ErrorCode.INTERNAL, found.platform)
                }
                launch(Dispatchers.Main) {
                    if (stop !== mine) return@launch
                    optionsState.value = defaults().let { if (result is Reading.Ready) it.fittedTo(result.info) else it }
                    readingState.value = result
                }
            }
        }
    }

    override fun onCleared() {
        val last = stop ?: return
        thread { last.stop() }
    }

    /** True once, and only if they are not allowed yet: Android asks the user, and remembers a "no" itself. */
    fun askForNotifications(): Boolean {
        if (PowerSettings.showsNotifications(getApplication())) return false
        if (prefs.getBoolean("asked_notifications", false)) return false
        notificationsAsked()
        return true
    }

    private val prefs get() = getApplication<Application>().getSharedPreferences("ui", Context.MODE_PRIVATE)

    fun notificationsAsked() = prefs.edit { putBoolean("asked_notifications", true) }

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
