package io.github.panperyskop.burrow.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.panperyskop.burrow.ui.theme.Look
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Choices(
    val look: Look = Look.System,
    val wallpaper: Boolean = false,
    val fontSize: Float = 13f,
    val palette: String = "Burrow",
    val keepAwake: Boolean = true,
    val haptics: Boolean = true,
    val touch: Boolean = true,
    val plainKeyboard: Boolean = true,
    val lock: Boolean = false,
    val lockAfter: Int = 60,
    val hideInRecents: Boolean = true,
    val folder: String = "",
    val askedNotices: Boolean = false,
    val asList: Boolean = false,
)

class Prefs(context: Context) {
    private val store: SharedPreferences = context.getSharedPreferences("choices", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val choices: StateFlow<Choices> = state.asStateFlow()

    fun change(with: (Choices) -> Choices) {
        val next = with(state.value)
        state.value = next
        store.edit {
            putString("look", next.look.name)
            putBoolean("wallpaper", next.wallpaper)
            putFloat("fontSize", next.fontSize)
            putString("palette", next.palette)
            putBoolean("keepAwake", next.keepAwake)
            putBoolean("haptics", next.haptics)
            putBoolean("touch", next.touch)
            putBoolean("plainKeyboard", next.plainKeyboard)
            putBoolean("lock", next.lock)
            putInt("lockAfter", next.lockAfter)
            putBoolean("hideInRecents", next.hideInRecents)
            putString("folder", next.folder)
            putBoolean("askedNotices", next.askedNotices)
            putBoolean("asList", next.asList)
        }
    }

    private fun read(): Choices {
        val d = Choices()
        return Choices(
            look = Look.entries.find { it.name == store.getString("look", null) } ?: d.look,
            wallpaper = store.getBoolean("wallpaper", d.wallpaper),
            fontSize = store.getFloat("fontSize", d.fontSize),
            palette = store.getString("palette", d.palette) ?: d.palette,
            keepAwake = store.getBoolean("keepAwake", d.keepAwake),
            haptics = store.getBoolean("haptics", d.haptics),
            touch = store.getBoolean("touch", d.touch),
            plainKeyboard = store.getBoolean("plainKeyboard", d.plainKeyboard),
            lock = store.getBoolean("lock", d.lock),
            lockAfter = store.getInt("lockAfter", d.lockAfter),
            hideInRecents = store.getBoolean("hideInRecents", d.hideInRecents),
            folder = store.getString("folder", d.folder) ?: d.folder,
            askedNotices = store.getBoolean("askedNotices", d.askedNotices),
            asList = store.getBoolean("asList", d.asList),
        )
    }
}
