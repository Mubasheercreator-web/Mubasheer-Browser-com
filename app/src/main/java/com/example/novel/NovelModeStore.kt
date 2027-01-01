package com.example.novel

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.novelModeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mubasheer_novel_mode_prefs",
)

/**
 * Persists AI Novel Mode automation progress in its own DataStore file so we never touch
 * the existing Room `mubasheer_offline.db` v2 schema or risk user saved-page data loss.
 */
class NovelModeStore(private val context: Context) {

    val sessionFlow: Flow<NovelAutomationSession> = context.novelModeDataStore.data.map { prefs ->
        val stateName = prefs[KEY_STATE] ?: NovelAutomationState.IDLE.name
        val state = runCatching { NovelAutomationState.valueOf(stateName) }
            .getOrDefault(NovelAutomationState.IDLE)
        val savedNums = prefs[KEY_SAVED_CHAPTER_NUMBERS].orEmpty()
            .mapNotNull { it.toIntOrNull() }
            .toSet()

        NovelAutomationSession(
            isActive = prefs[KEY_IS_ACTIVE] ?: false,
            state = state,
            novelTitle = prefs[KEY_NOVEL_TITLE].orEmpty(),
            currentChapterTitle = prefs[KEY_CHAPTER_TITLE].orEmpty(),
            currentChapterNumber = prefs[KEY_CHAPTER_NUMBER]?.takeIf { it > 0 },
            currentUrl = prefs[KEY_CURRENT_URL].orEmpty(),
            lastSavedUrl = prefs[KEY_LAST_SAVED_URL].orEmpty(),
            lastSavedArchiveFileName = prefs[KEY_LAST_ARCHIVE_NAME].orEmpty(),
            lastSavedChapterNumber = prefs[KEY_LAST_CHAPTER_NUMBER]?.takeIf { it > 0 },
            lastSavedContentHash = prefs[KEY_LAST_CONTENT_HASH].orEmpty(),
            targetLimit = (prefs[KEY_TARGET_LIMIT] ?: NovelAutomationSession.DEFAULT_CHAPTER_LIMIT).coerceAtLeast(1),
            savedCount = (prefs[KEY_SAVED_COUNT] ?: 0).coerceAtLeast(0),
            currentOperation = prefs[KEY_CURRENT_OPERATION].orEmpty().ifBlank { "Idle" },
            statusMessage = prefs[KEY_STATUS_MESSAGE].orEmpty(),
            savedUrls = prefs[KEY_SAVED_URLS].orEmpty(),
            savedContentHashes = prefs[KEY_SAVED_HASHES].orEmpty(),
            savedChapterNumbers = savedNums,
            updatedAtMillis = prefs[KEY_UPDATED_AT] ?: 0L,
            pausedForNetwork = prefs[KEY_PAUSED_FOR_NETWORK] ?: false,
            startedAtMillis = prefs[KEY_STARTED_AT] ?: 0L,
            failedChapters = decodeFailedChapters(prefs[KEY_FAILED_CHAPTERS].orEmpty()),
        )
    }

    suspend fun loadSession(): NovelAutomationSession = sessionFlow.first()

    suspend fun saveSession(session: NovelAutomationSession) {
        context.novelModeDataStore.edit { prefs ->
            prefs[KEY_IS_ACTIVE] = session.isActive
            prefs[KEY_STATE] = session.state.name
            prefs[KEY_NOVEL_TITLE] = session.novelTitle
            prefs[KEY_CHAPTER_TITLE] = session.currentChapterTitle
            prefs[KEY_CHAPTER_NUMBER] = session.currentChapterNumber ?: -1
            prefs[KEY_CURRENT_URL] = session.currentUrl
            prefs[KEY_LAST_SAVED_URL] = session.lastSavedUrl
            prefs[KEY_LAST_ARCHIVE_NAME] = session.lastSavedArchiveFileName
            prefs[KEY_LAST_CHAPTER_NUMBER] = session.lastSavedChapterNumber ?: -1
            prefs[KEY_LAST_CONTENT_HASH] = session.lastSavedContentHash
            prefs[KEY_TARGET_LIMIT] = session.targetLimit.coerceAtLeast(1)
            prefs[KEY_SAVED_COUNT] = session.savedCount.coerceAtLeast(0)
            prefs[KEY_CURRENT_OPERATION] = session.currentOperation
            prefs[KEY_STATUS_MESSAGE] = session.statusMessage
            prefs[KEY_SAVED_URLS] = session.savedUrls
            prefs[KEY_SAVED_HASHES] = session.savedContentHashes
            prefs[KEY_SAVED_CHAPTER_NUMBERS] = session.savedChapterNumbers.map { it.toString() }.toSet()
            prefs[KEY_UPDATED_AT] = System.currentTimeMillis()
            prefs[KEY_PAUSED_FOR_NETWORK] = session.pausedForNetwork
            prefs[KEY_STARTED_AT] = session.startedAtMillis
            prefs[KEY_FAILED_CHAPTERS] = encodeFailedChapters(session.failedChapters)
        }
    }

    val historyFlow: Flow<List<NovelDownloadHistoryEntry>> = context.novelModeDataStore.data.map { prefs ->
        decodeHistory(prefs[KEY_DOWNLOAD_HISTORY].orEmpty())
    }

    suspend fun recordHistoryEntry(session: NovelAutomationSession) {
        if (session.savedCount <= 0 && session.failedChapters.isEmpty()) return
        val entry = NovelDownloadHistoryEntry(
            novelTitle = session.novelTitle.ifBlank { "Untitled Novel" },
            savedCount = session.savedCount,
            targetLimit = session.targetLimit,
            failedCount = session.failedChapters.size,
            finalState = session.state,
            finishedAtMillis = System.currentTimeMillis(),
        )
        context.novelModeDataStore.edit { prefs ->
            val list = decodeHistory(prefs[KEY_DOWNLOAD_HISTORY].orEmpty()).toMutableList()
            list.add(0, entry)
            prefs[KEY_DOWNLOAD_HISTORY] = encodeHistory(list.take(20))
        }
    }

    suspend fun clearSession() {
        context.novelModeDataStore.edit { prefs ->
            val keptRules = prefs[KEY_LEARNED_RULES]
            val keptHistory = prefs[KEY_DOWNLOAD_HISTORY]
            prefs.clear()
            if (keptRules != null) prefs[KEY_LEARNED_RULES] = keptRules
            if (keptHistory != null) prefs[KEY_DOWNLOAD_HISTORY] = keptHistory
        }
    }

    val learnedRulesFlow: Flow<Map<String, LearnedArrowRule>> = context.novelModeDataStore.data.map { prefs ->
        decodeLearnedRules(prefs[KEY_LEARNED_RULES].orEmpty())
    }

    suspend fun getLearnedRuleForUrl(url: String): LearnedArrowRule? {
        val host = extractHostKey(url)
        if (host.isBlank()) return null
        return learnedRulesFlow.first()[host]
    }

    suspend fun saveLearnedRule(rule: LearnedArrowRule) {
        val host = extractHostKey(rule.host)
        if (host.isBlank()) return
        context.novelModeDataStore.edit { prefs ->
            val current = decodeLearnedRules(prefs[KEY_LEARNED_RULES].orEmpty()).toMutableMap()
            current[host] = rule.copy(host = host)
            prefs[KEY_LEARNED_RULES] = encodeLearnedRules(current)
        }
    }

    suspend fun removeLearnedRuleForUrl(url: String) {
        val host = extractHostKey(url)
        if (host.isBlank()) return
        context.novelModeDataStore.edit { prefs ->
            val current = decodeLearnedRules(prefs[KEY_LEARNED_RULES].orEmpty()).toMutableMap()
            current.remove(host)
            prefs[KEY_LEARNED_RULES] = encodeLearnedRules(current)
        }
    }

    private fun decodeLearnedRules(raw: String): Map<String, LearnedArrowRule> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val root = org.json.JSONObject(raw)
            val map = mutableMapOf<String, LearnedArrowRule>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val host = keys.next()
                val obj = root.optJSONObject(host) ?: continue
                val x = obj.optDouble("x", -1.0).toFloat()
                val y = obj.optDouble("y", -1.0).toFloat()
                if (x in 0.01f..0.99f && y in 0.01f..0.99f) {
                    map[host] = LearnedArrowRule(
                        host = host,
                        nextSelector = obj.optString("sel"),
                        tapXPercent = x,
                        tapYPercent = y,
                        updatedAtMillis = obj.optLong("ts", 0L),
                    )
                }
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun encodeLearnedRules(rules: Map<String, LearnedArrowRule>): String {
        val root = org.json.JSONObject()
        rules.forEach { (host, rule) ->
            root.put(
                host,
                org.json.JSONObject().apply {
                    put("sel", rule.nextSelector)
                    put("x", rule.tapXPercent.toDouble())
                    put("y", rule.tapYPercent.toDouble())
                    put("ts", rule.updatedAtMillis)
                },
            )
        }
        return root.toString()
    }

    companion object {
        fun extractHostKey(rawUrlOrHost: String): String {
            val clean = rawUrlOrHost.trim().lowercase()
            if (clean.isBlank()) return ""
            return runCatching {
                val host = if (clean.contains("://")) {
                    java.net.URI(clean).host.orEmpty()
                } else {
                    clean.substringBefore('/').substringBefore('?')
                }
                host.removePrefix("www.").removePrefix("m.").trim()
            }.getOrDefault("")
        }

        private fun encodeFailedChapters(items: List<FailedChapterRecord>): String {
            val arr = org.json.JSONArray()
            items.takeLast(50).forEach { rec ->
                arr.put(
                    org.json.JSONObject().apply {
                        put("title", rec.chapterTitle)
                        put("num", rec.chapterNumber ?: -1)
                        put("url", rec.url)
                        put("reason", rec.reason)
                        put("ts", rec.timestampMillis)
                    },
                )
            }
            return arr.toString()
        }

        private fun decodeFailedChapters(raw: String): List<FailedChapterRecord> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = org.json.JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        add(
                            FailedChapterRecord(
                                chapterTitle = obj.optString("title"),
                                chapterNumber = obj.optInt("num", -1).takeIf { it > 0 },
                                url = obj.optString("url"),
                                reason = obj.optString("reason"),
                                timestampMillis = obj.optLong("ts", 0L),
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        private fun encodeHistory(items: List<NovelDownloadHistoryEntry>): String {
            val arr = org.json.JSONArray()
            items.take(20).forEach { item ->
                arr.put(
                    org.json.JSONObject().apply {
                        put("title", item.novelTitle)
                        put("saved", item.savedCount)
                        put("limit", item.targetLimit)
                        put("failed", item.failedCount)
                        put("state", item.finalState.name)
                        put("ts", item.finishedAtMillis)
                    },
                )
            }
            return arr.toString()
        }

        private fun decodeHistory(raw: String): List<NovelDownloadHistoryEntry> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = org.json.JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val state = runCatching {
                            NovelAutomationState.valueOf(obj.optString("state"))
                        }.getOrDefault(NovelAutomationState.COMPLETED)
                        add(
                            NovelDownloadHistoryEntry(
                                novelTitle = obj.optString("title"),
                                savedCount = obj.optInt("saved", 0),
                                targetLimit = obj.optInt("limit", 1),
                                failedCount = obj.optInt("failed", 0),
                                finalState = state,
                                finishedAtMillis = obj.optLong("ts", 0L),
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        private val KEY_IS_ACTIVE = booleanPreferencesKey("is_active")
        private val KEY_STATE = stringPreferencesKey("state")
        private val KEY_NOVEL_TITLE = stringPreferencesKey("novel_title")
        private val KEY_CHAPTER_TITLE = stringPreferencesKey("chapter_title")
        private val KEY_CHAPTER_NUMBER = intPreferencesKey("chapter_number")
        private val KEY_CURRENT_URL = stringPreferencesKey("current_url")
        private val KEY_LAST_SAVED_URL = stringPreferencesKey("last_saved_url")
        private val KEY_LAST_ARCHIVE_NAME = stringPreferencesKey("last_archive_name")
        private val KEY_LAST_CHAPTER_NUMBER = intPreferencesKey("last_chapter_number")
        private val KEY_LAST_CONTENT_HASH = stringPreferencesKey("last_content_hash")
        private val KEY_TARGET_LIMIT = intPreferencesKey("target_limit")
        private val KEY_SAVED_COUNT = intPreferencesKey("saved_count")
        private val KEY_CURRENT_OPERATION = stringPreferencesKey("current_operation")
        private val KEY_STATUS_MESSAGE = stringPreferencesKey("status_message")
        private val KEY_SAVED_URLS = stringSetPreferencesKey("saved_urls")
        private val KEY_SAVED_HASHES = stringSetPreferencesKey("saved_hashes")
        private val KEY_SAVED_CHAPTER_NUMBERS = stringSetPreferencesKey("saved_chapter_numbers")
        private val KEY_UPDATED_AT = longPreferencesKey("updated_at")
        private val KEY_LEARNED_RULES = stringPreferencesKey("learned_arrow_rules")
        private val KEY_PAUSED_FOR_NETWORK = booleanPreferencesKey("paused_for_network")
        private val KEY_STARTED_AT = longPreferencesKey("started_at")
        private val KEY_FAILED_CHAPTERS = stringPreferencesKey("failed_chapters")
        private val KEY_DOWNLOAD_HISTORY = stringPreferencesKey("download_history")
    }
}
