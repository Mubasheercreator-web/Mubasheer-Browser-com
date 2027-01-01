package com.example.data

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.sitePermissionsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mubasheer_site_permissions",
)

/**
 * Manages per-origin website permissions for Camera, Microphone, and Geolocation.
 * Never auto-grants permissions; every decision comes from explicit user interaction.
 */
class SitePermissionsStore(private val context: Context) {

    val entries: Flow<List<SitePermissionEntry>> = context.sitePermissionsDataStore.data.map { prefs ->
        decodeEntries(prefs[KEY_PERMISSIONS_JSON].orEmpty())
    }

    suspend fun getDecision(originOrUrl: String, type: SitePermissionType): SitePermissionDecision? {
        val origin = normalizeOrigin(originOrUrl)
        if (origin.isEmpty()) return null
        return entries.first().firstOrNull { it.origin == origin && it.type == type }?.decision
    }

    suspend fun setDecision(originOrUrl: String, type: SitePermissionType, decision: SitePermissionDecision) {
        val origin = normalizeOrigin(originOrUrl)
        if (origin.isEmpty()) return
        context.sitePermissionsDataStore.edit { prefs ->
            val current = decodeEntries(prefs[KEY_PERMISSIONS_JSON].orEmpty())
                .filterNot { it.origin == origin && it.type == type }
                .toMutableList()
            current.add(
                SitePermissionEntry(
                    origin = origin,
                    type = type,
                    decision = decision,
                    updatedAtMillis = System.currentTimeMillis(),
                ),
            )
            prefs[KEY_PERMISSIONS_JSON] = encodeEntries(current.sortedBy { it.origin })
        }
    }

    suspend fun revoke(originOrUrl: String, type: SitePermissionType) {
        val origin = normalizeOrigin(originOrUrl)
        if (origin.isEmpty()) return
        context.sitePermissionsDataStore.edit { prefs ->
            val remaining = decodeEntries(prefs[KEY_PERMISSIONS_JSON].orEmpty())
                .filterNot { it.origin == origin && it.type == type }
            prefs[KEY_PERMISSIONS_JSON] = encodeEntries(remaining)
        }
    }

    suspend fun clearAll() {
        context.sitePermissionsDataStore.edit { it.remove(KEY_PERMISSIONS_JSON) }
    }

    companion object {
        private val KEY_PERMISSIONS_JSON = stringPreferencesKey("site_permissions_json")

        fun normalizeOrigin(raw: String): String {
            val trimmed = raw.trim().lowercase()
            if (trimmed.isEmpty()) return ""
            return runCatching {
                val uri = Uri.parse(trimmed)
                val host = uri.host?.lowercase()?.removePrefix("www.")
                if (!host.isNullOrBlank()) host
                else trimmed.substringBefore('/').substringBefore('?').removePrefix("www.")
            }.getOrDefault(trimmed.substringBefore('/').removePrefix("www."))
        }

        fun encodeEntries(list: List<SitePermissionEntry>): String {
            val arr = JSONArray()
            list.forEach { entry ->
                arr.put(
                    JSONObject().apply {
                        put("origin", entry.origin)
                        put("type", entry.type.id)
                        put("decision", entry.decision.id)
                        put("ts", entry.updatedAtMillis)
                    },
                )
            }
            return arr.toString()
        }

        fun decodeEntries(raw: String): List<SitePermissionEntry> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                val out = mutableListOf<SitePermissionEntry>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val origin = obj.optString("origin").trim()
                    val type = SitePermissionType.fromId(obj.optString("type")) ?: continue
                    val decision = SitePermissionDecision.fromId(obj.optString("decision"))
                    if (origin.isNotEmpty()) {
                        out += SitePermissionEntry(
                            origin = origin,
                            type = type,
                            decision = decision,
                            updatedAtMillis = obj.optLong("ts", 0L),
                        )
                    }
                }
                out
            }.getOrDefault(emptyList())
        }
    }
}
