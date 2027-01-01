package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.BrowserTab
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

private val Context.tabSessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mubasheer_tabs_session",
)

data class PersistedTabSession(
    val tabs: List<BrowserTab>,
    val activeTabId: String,
)

/**
 * Persists non-incognito open tabs so users can restore their browsing session after restarts.
 * Incognito tabs are intentionally excluded for privacy.
 */
class TabSessionStore(private val context: Context) {

    suspend fun saveSession(tabs: List<BrowserTab>, activeTabId: String) {
        val persistable = tabs.filter { !it.isIncognito }
        if (persistable.isEmpty()) {
            clear()
            return
        }
        val effectiveActive = persistable.firstOrNull { it.id == activeTabId }?.id ?: persistable.first().id
        val json = encodeSession(persistable, effectiveActive)
        context.tabSessionDataStore.edit { prefs ->
            prefs[KEY_SESSION_JSON] = json
        }
    }

    suspend fun loadSession(): PersistedTabSession? {
        val raw = context.tabSessionDataStore.data.first()[KEY_SESSION_JSON].orEmpty()
        if (raw.isBlank()) return null
        return decodeSession(raw)
    }

    suspend fun clear() {
        context.tabSessionDataStore.edit { it.remove(KEY_SESSION_JSON) }
    }

    companion object {
        private val KEY_SESSION_JSON = stringPreferencesKey("tabs_session_json")

        fun encodeSession(tabs: List<BrowserTab>, activeTabId: String): String {
            val array = JSONArray()
            tabs.filter { !it.isIncognito }.take(30).forEach { tab ->
                array.put(
                    JSONObject().apply {
                        put("id", tab.id)
                        put("title", tab.title.take(160))
                        put("url", tab.url)
                        put("showHome", tab.showHome)
                        put("desktop", tab.isDesktopMode)
                    },
                )
            }
            return JSONObject().apply {
                put("activeTabId", activeTabId)
                put("tabs", array)
            }.toString()
        }

        fun decodeSession(raw: String): PersistedTabSession? {
            return runCatching {
                val root = JSONObject(raw)
                val activeId = root.optString("activeTabId")
                val arr = root.optJSONArray("tabs") ?: return null
                val list = mutableListOf<BrowserTab>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    if (id.isEmpty()) continue
                    val url = obj.optString("url").trim()
                    val showHome = obj.optBoolean("showHome", url.isBlank()) || url.isBlank()
                    val title = obj.optString("title").ifBlank { if (showHome) "New tab" else url }
                    list += BrowserTab(
                        id = id,
                        title = title,
                        url = if (showHome) "" else url,
                        urlInput = if (showHome) "" else url,
                        showHome = showHome,
                        isDesktopMode = obj.optBoolean("desktop", false),
                    )
                }
                if (list.isEmpty()) return null
                val resolvedActive = list.firstOrNull { it.id == activeId }?.id ?: list.first().id
                PersistedTabSession(tabs = list, activeTabId = resolvedActive)
            }.getOrNull()
        }
    }
}
