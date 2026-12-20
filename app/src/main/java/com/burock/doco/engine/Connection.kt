package com.burock.doco.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Watches the phone's internet connection. Everything here happens on the main thread. */
internal class Connection(private val context: Context, private val changed: (online: Boolean) -> Unit, private val isWorking: () -> Boolean) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val state = MutableStateFlow(manager.activeNetwork != null)
    val online: StateFlow<Boolean> = state
    private val rule = OnlineRule()
    private var blockedAt = -1L

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = set(rule.available())

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
            set(rule.checked(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)))

        override fun onLost(network: Network) = set(false)

        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
            // An app with nothing to do is cut off as well, which says nothing about a later download.
            if (blocked && isWorking()) blockedAt = SystemClock.elapsedRealtime()
        }
    }

    fun watch() {
        runCatching { manager.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper())) }
            .onFailure { AppLog.add("The network cannot be watched: $it") }
    }

    private fun set(online: Boolean) {
        if (state.value == online) return
        AppLog.add(if (online) "The internet connection is back" else "The internet connection is gone")
        state.value = online
        changed(online)
    }

    /**
     * Android can cut an app in the background off from the internet although the phone is online. yt-dlp tries for a
     * few minutes before it gives up, so the cause may lie a little back.
     */
    fun wasBlocked(): Boolean {
        if (PowerSettings.isUnrestricted(context)) return false
        val recently = blockedAt >= 0 && SystemClock.elapsedRealtime() - blockedAt < 5 * 60 * 1000
        return recently || context.getSystemService(PowerManager::class.java).isDeviceIdleMode
    }
}

/**
 * Android checks whether a network really leads to the internet. A network it never could confirm may work all the
 * same, so only one that was fine before and no longer is counts as offline (a router that has lost its line).
 */
internal class OnlineRule {
    private var confirmed = false

    /** A new network; its check follows. */
    fun available(): Boolean {
        confirmed = false
        return true
    }

    fun checked(valid: Boolean): Boolean {
        if (valid) confirmed = true
        return valid || !confirmed
    }
}
