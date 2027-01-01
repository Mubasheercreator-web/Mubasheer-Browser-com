package com.example.data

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

private val Context.readerAnnotationsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mubasheer_reader_annotations",
)

data class ReaderNote(
    val id: String = UUID.randomUUID().toString(),
    val pageId: Long,
    val novelKey: String,
    val chapterTitle: String,
    val quoteText: String,
    val noteText: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
)

/**
 * Persists reader highlights, notes, and last-read chapter ID per novel in a dedicated DataStore
 * so Room `mubasheer_offline.db` v3 remains untouched across upgrades.
 */
class ReaderAnnotationsStore(private val context: Context) {

    val notesFlow: Flow<List<ReaderNote>> = context.readerAnnotationsDataStore.data.map { prefs ->
        decodeNotes(prefs[KEY_NOTES_JSON].orEmpty())
    }

    val lastReadByNovelFlow: Flow<Map<String, Long>> = context.readerAnnotationsDataStore.data.map { prefs ->
        decodeLastRead(prefs[KEY_LAST_READ_JSON].orEmpty())
    }

    suspend fun addNote(note: ReaderNote) {
        context.readerAnnotationsDataStore.edit { prefs ->
            val list = decodeNotes(prefs[KEY_NOTES_JSON].orEmpty()).toMutableList()
            list.add(0, note)
            prefs[KEY_NOTES_JSON] = encodeNotes(list.take(200))
        }
    }

    suspend fun deleteNote(id: String) {
        context.readerAnnotationsDataStore.edit { prefs ->
            val list = decodeNotes(prefs[KEY_NOTES_JSON].orEmpty()).filterNot { it.id == id }
            prefs[KEY_NOTES_JSON] = encodeNotes(list)
        }
    }

    suspend fun recordLastReadChapter(novelKey: String, pageId: Long) {
        if (novelKey.isBlank() || pageId <= 0L) return
        context.readerAnnotationsDataStore.edit { prefs ->
            val map = decodeLastRead(prefs[KEY_LAST_READ_JSON].orEmpty()).toMutableMap()
            map[novelKey] = pageId
            prefs[KEY_LAST_READ_JSON] = encodeLastRead(map)
        }
    }

    companion object {
        private val KEY_NOTES_JSON = stringPreferencesKey("notes_json")
        private val KEY_LAST_READ_JSON = stringPreferencesKey("last_read_by_novel_json")

        internal fun encodeNotes(notes: List<ReaderNote>): String {
            val arr = JSONArray()
            notes.forEach { n ->
                arr.put(
                    JSONObject().apply {
                        put("id", n.id)
                        put("pageId", n.pageId)
                        put("novelKey", n.novelKey)
                        put("chapterTitle", n.chapterTitle)
                        put("quote", n.quoteText)
                        put("note", n.noteText)
                        put("ts", n.createdAtMillis)
                    },
                )
            }
            return arr.toString()
        }

        internal fun decodeNotes(raw: String): List<ReaderNote> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        add(
                            ReaderNote(
                                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                                pageId = o.optLong("pageId", 0L),
                                novelKey = o.optString("novelKey"),
                                chapterTitle = o.optString("chapterTitle"),
                                quoteText = o.optString("quote"),
                                noteText = o.optString("note"),
                                createdAtMillis = o.optLong("ts", 0L),
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        internal fun encodeLastRead(map: Map<String, Long>): String {
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            return obj.toString()
        }

        internal fun decodeLastRead(raw: String): Map<String, Long> {
            if (raw.isBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(raw)
                val map = mutableMapOf<String, Long>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optLong(k, -1L)
                    if (v > 0L) map[k] = v
                }
                map
            }.getOrDefault(emptyMap())
        }
    }
}
