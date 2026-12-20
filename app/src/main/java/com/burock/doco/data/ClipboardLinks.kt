package com.burock.doco.data

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.textclassifier.TextClassifier
import androidx.core.content.edit
import com.burock.doco.engine.findLink
import com.burock.doco.engine.isSupportedLink

/** The links already offered from the clipboard, so that each is offered once. */
class OfferedLinks(saved: List<String>) {
    var links = saved
        private set

    operator fun contains(link: String) = link in links

    fun add(link: String) {
        links = (links - link + link).takeLast(50)
    }
}

/**
 * Looks for a link in the clipboard, which Android only allows while the app is in front. Android 12 and newer tell
 * the user about every look at the text, so it is only taken when the description leaves a link possible.
 */
class ClipboardLinks(private val context: Context) {
    private val manager = context.getSystemService(ClipboardManager::class.java)
    private val prefs = context.getSharedPreferences("clipboard", Context.MODE_PRIVATE)
    private val offered = OfferedLinks(prefs.getString("links", null)?.lines().orEmpty())
    private var seenAt = -1L
    private var seen: String? = null

    /** The text for the paste button. */
    fun text(): String? = runCatching { manager.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull()

    /** A supported link that was copied after [since] (clock time) and not offered before, or null. */
    fun newLink(since: Long): String? {
        val description = manager.primaryClipDescription ?: return null
        if (description.timestamp != seenAt) {
            seenAt = description.timestamp
            seen = if (mayHoldLink(description)) text()?.take(5000)?.let(::findLink)?.takeIf(::isSupportedLink) else null
        }
        return seen?.takeIf { it !in offered && seenAt >= since }
    }

    /** Used, closed or pasted by hand: do not offer it again. */
    fun done(link: String) {
        offered.add(link)
        prefs.edit { putString("links", offered.links.joinToString("\n")) }
    }

    private fun mayHoldLink(description: ClipDescription): Boolean {
        if (!description.hasMimeType("text/*")) return false
        // Passwords and the like.
        if (description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        if (description.classificationStatus != ClipDescription.CLASSIFICATION_COMPLETE) return true
        return description.getConfidenceScore(TextClassifier.TYPE_URL) > 0
    }
}
