package com.burock.doco.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.burock.doco.data.Appearance
import com.burock.doco.data.CustomTheme
import com.burock.doco.data.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = SettingsStore(app)

    // Read before the first frame, so the app never starts in the wrong colors or orientation.
    private val state = MutableStateFlow(runBlocking { store.loadAppearance() })

    /** What the screen shows: the saved settings, or the color being tried in the picker. */
    val appearance: StateFlow<Appearance> = state

    /** Custom colors from before the color picker was opened. */
    private var beforePicking: CustomTheme? = null

    fun update(change: Appearance.() -> Appearance) {
        val new = state.value.change()
        state.value = new
        viewModelScope.launch { store.saveAppearance(new) }
    }

    /** Shows the colors without saving them; followed by [keepPreview] or [cancelPreview]. */
    fun preview(custom: CustomTheme) {
        if (beforePicking == null) beforePicking = state.value.custom
        state.value = state.value.copy(custom = custom)
    }

    fun reset() {
        beforePicking = null
        update { Appearance() }
    }

    fun keepPreview() {
        beforePicking = null
        update { this }
    }

    fun cancelPreview() {
        beforePicking?.let { state.value = state.value.copy(custom = it) }
        beforePicking = null
    }
}
