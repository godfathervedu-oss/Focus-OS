package dev.focusos.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.focusos.config.Prefs
import dev.focusos.config.PrefsCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** The v0.2 name, kept so the enforcement code reads naturally. */
typealias Cfg = Prefs

private val Context.prefsStore by preferencesDataStore("focusos_prefs")

/**
 * DataStore-backed preferences with a synchronous in-memory view, because the accessibility service
 * must be able to read them on its own thread. v0.2 SharedPreferences values are imported once.
 */
class SettingsStore(private val context: Context, private val scope: CoroutineScope) {
    private val state = MutableStateFlow(load())
    val cfg: StateFlow<Prefs> = state

    private fun load(): Prefs = runBlocking(Dispatchers.IO) {
        val stored = runCatching { context.prefsStore.data.first().asMap() }.getOrDefault(emptyMap())
        val map = if (stored.isNotEmpty()) stored.entries.associate { it.key.name to it.value.toString() }
        else context.getSharedPreferences("focusos_settings", Context.MODE_PRIVATE).all.mapValues { it.value.toString() }
        PrefsCodec.decode(map)
    }

    @Synchronized
    fun update(f: (Prefs) -> Prefs) {
        state.value = f(state.value).sanitized()
        scope.launch(Dispatchers.IO) {
            context.prefsStore.edit { store -> PrefsCodec.encode(state.value).forEach { (k, v) -> store[stringPreferencesKey(k)] = v } }
        }
    }
}
