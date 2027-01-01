package com.example.music

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.musicHistoryDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mubasheer_music_history",
)

data class MusicHistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val artist: String,
    val mode: String, // "Fingerprint", "Audio File", "Catalog", "Hum Contour"
    val source: String,
    val timestampMillis: Long = System.currentTimeMillis(),
)

class MusicHistoryStore(private val context: Context) {

    val historyFlow: Flow<List<MusicHistoryItem>> = context.musicHistoryDataStore.data.map { prefs ->
        decodeHistory(prefs[KEY_HISTORY_JSON].orEmpty())
    }

    suspend fun addEntry(entry: MusicHistoryItem) {
        context.musicHistoryDataStore.edit { prefs ->
            val list = decodeHistory(prefs[KEY_HISTORY_JSON].orEmpty()).toMutableList()
            list.add(0, entry)
            prefs[KEY_HISTORY_JSON] = encodeHistory(list.take(40))
        }
    }

    suspend fun clear() {
        context.musicHistoryDataStore.edit { it.remove(KEY_HISTORY_JSON) }
    }

    companion object {
        private val KEY_HISTORY_JSON = stringPreferencesKey("history_json")

        internal fun encodeHistory(items: List<MusicHistoryItem>): String {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("title", item.title)
                        put("artist", item.artist)
                        put("mode", item.mode)
                        put("source", item.source)
                        put("ts", item.timestampMillis)
                    },
                )
            }
            return arr.toString()
        }

        internal fun decodeHistory(raw: String): List<MusicHistoryItem> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        add(
                            MusicHistoryItem(
                                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                                title = o.optString("title"),
                                artist = o.optString("artist"),
                                mode = o.optString("mode"),
                                source = o.optString("source"),
                                timestampMillis = o.optLong("ts", 0L),
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
