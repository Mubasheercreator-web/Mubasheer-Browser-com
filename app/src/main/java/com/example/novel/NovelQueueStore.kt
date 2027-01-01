package com.example.novel

import android.content.Context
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
import java.util.UUID

private val Context.novelQueueDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mubasheer_novel_queue",
)

enum class NovelQueueStatus(val label: String) {
    ACTIVE("Downloading"),
    QUEUED("Queued"),
    PAUSED("Paused"),
    WAITING_NETWORK("Waiting for network"),
    FAILED("Failed"),
    COMPLETED("Completed"),
    CANCELED("Canceled"),
}

/**
 * Represents a single novel batch job inside the multi-novel background download queue.
 */
data class NovelQueueItem(
    val id: String = UUID.randomUUID().toString(),
    val novelTitle: String,
    val startUrl: String,
    val currentUrl: String,
    val currentChapterLabel: String = "",
    val targetLimit: Int = 50,
    val savedCount: Int = 0,
    val status: NovelQueueStatus = NovelQueueStatus.QUEUED,
    val statusMessage: String = "Queued",
    val speedChaptersPerMinute: Double = 0.0,
    val avgSecondsPerChapter: Double = 0.0,
    val totalBytesSaved: Long = 0L,
    val startedAtMillis: Long = 0L,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val completedAtMillis: Long = 0L,
    val savedUrls: Set<String> = emptySet(),
    val savedHashes: Set<String> = emptySet(),
    val savedChapterNumbers: Set<Int> = emptySet(),
    val failedChapters: List<FailedChapterRecord> = emptyList(),
    val lastNextPattern: String = "",
) {
    val remainingCount: Int get() = (targetLimit - savedCount).coerceAtLeast(0)
    val progressFraction: Float
        get() = if (targetLimit <= 0) 0f else (savedCount.toFloat() / targetLimit.toFloat()).coerceIn(0f, 1f)
    val progressPercent: Int get() = (progressFraction * 100f).toInt().coerceIn(0, 100)
    val estimatedRemainingSeconds: Long?
        get() = if (speedChaptersPerMinute > 0.05 && remainingCount > 0) {
            ((remainingCount / speedChaptersPerMinute) * 60.0).toLong().coerceAtLeast(1L)
        } else null
}

/**
 * DataStore-backed queue store for multiple background novel downloads.
 * Independent of Room `mubasheer_offline.db` v3 so upgrading never risks saved pages.
 */
class NovelQueueStore(private val context: Context) {

    val queueFlow: Flow<List<NovelQueueItem>> = context.novelQueueDataStore.data.map { prefs ->
        decodeQueue(prefs[KEY_QUEUE_JSON].orEmpty())
    }

    suspend fun loadQueue(): List<NovelQueueItem> = queueFlow.first()

    suspend fun saveQueue(items: List<NovelQueueItem>) {
        context.novelQueueDataStore.edit { prefs ->
            prefs[KEY_QUEUE_JSON] = encodeQueue(items)
        }
    }

    suspend fun enqueueOrUpdate(item: NovelQueueItem): List<NovelQueueItem> {
        var updated: List<NovelQueueItem> = emptyList()
        context.novelQueueDataStore.edit { prefs ->
            val list = decodeQueue(prefs[KEY_QUEUE_JSON].orEmpty()).toMutableList()
            val existingIdx = list.indexOfFirst { it.id == item.id }
            if (existingIdx >= 0) {
                list[existingIdx] = item.copy(updatedAtMillis = System.currentTimeMillis())
            } else {
                list.add(0, item.copy(updatedAtMillis = System.currentTimeMillis()))
            }
            updated = list.take(50)
            prefs[KEY_QUEUE_JSON] = encodeQueue(updated)
        }
        return updated
    }

    suspend fun updateItem(id: String, transform: (NovelQueueItem) -> NovelQueueItem): List<NovelQueueItem> {
        var updated: List<NovelQueueItem> = emptyList()
        context.novelQueueDataStore.edit { prefs ->
            val list = decodeQueue(prefs[KEY_QUEUE_JSON].orEmpty()).toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx >= 0) {
                list[idx] = transform(list[idx]).copy(updatedAtMillis = System.currentTimeMillis())
            }
            updated = list
            prefs[KEY_QUEUE_JSON] = encodeQueue(updated)
        }
        return updated
    }

    suspend fun removeItem(id: String) {
        context.novelQueueDataStore.edit { prefs ->
            val list = decodeQueue(prefs[KEY_QUEUE_JSON].orEmpty()).filterNot { it.id == id }
            prefs[KEY_QUEUE_JSON] = encodeQueue(list)
        }
    }

    suspend fun clearCompletedAndCanceled() {
        context.novelQueueDataStore.edit { prefs ->
            val list = decodeQueue(prefs[KEY_QUEUE_JSON].orEmpty()).filterNot {
                it.status == NovelQueueStatus.COMPLETED || it.status == NovelQueueStatus.CANCELED
            }
            prefs[KEY_QUEUE_JSON] = encodeQueue(list)
        }
    }

    companion object {
        private val KEY_QUEUE_JSON = stringPreferencesKey("queue_items_json")

        internal fun encodeQueue(items: List<NovelQueueItem>): String {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("title", item.novelTitle)
                        put("startUrl", item.startUrl)
                        put("currentUrl", item.currentUrl)
                        put("chapterLabel", item.currentChapterLabel)
                        put("limit", item.targetLimit)
                        put("saved", item.savedCount)
                        put("status", item.status.name)
                        put("msg", item.statusMessage)
                        put("cpm", item.speedChaptersPerMinute)
                        put("avgSec", item.avgSecondsPerChapter)
                        put("bytes", item.totalBytesSaved)
                        put("started", item.startedAtMillis)
                        put("updated", item.updatedAtMillis)
                        put("completed", item.completedAtMillis)
                        put("nextPat", item.lastNextPattern)
                        put("urls", JSONArray(item.savedUrls.toList()))
                        put("hashes", JSONArray(item.savedHashes.toList()))
                        put("nums", JSONArray(item.savedChapterNumbers.toList()))
                        val failedArr = JSONArray()
                        item.failedChapters.takeLast(50).forEach { f ->
                            failedArr.put(
                                JSONObject().apply {
                                    put("title", f.chapterTitle)
                                    put("num", f.chapterNumber ?: -1)
                                    put("url", f.url)
                                    put("reason", f.reason)
                                    put("ts", f.timestampMillis)
                                },
                            )
                        }
                        put("failed", failedArr)
                    },
                )
            }
            return arr.toString()
        }

        internal fun decodeQueue(raw: String): List<NovelQueueItem> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val status = runCatching {
                            NovelQueueStatus.valueOf(obj.optString("status"))
                        }.getOrDefault(NovelQueueStatus.PAUSED)
                        val urlsArr = obj.optJSONArray("urls")
                        val urls = buildSet {
                            if (urlsArr != null) {
                                for (j in 0 until urlsArr.length()) add(urlsArr.optString(j))
                            }
                        }
                        val hashesArr = obj.optJSONArray("hashes")
                        val hashes = buildSet {
                            if (hashesArr != null) {
                                for (j in 0 until hashesArr.length()) add(hashesArr.optString(j))
                            }
                        }
                        val numsArr = obj.optJSONArray("nums")
                        val nums = buildSet {
                            if (numsArr != null) {
                                for (j in 0 until numsArr.length()) {
                                    val v = numsArr.optInt(j, -1)
                                    if (v > 0) add(v)
                                }
                            }
                        }
                        val failedArr = obj.optJSONArray("failed")
                        val failed = buildList {
                            if (failedArr != null) {
                                for (j in 0 until failedArr.length()) {
                                    val f = failedArr.optJSONObject(j) ?: continue
                                    add(
                                        FailedChapterRecord(
                                            chapterTitle = f.optString("title"),
                                            chapterNumber = f.optInt("num", -1).takeIf { it > 0 },
                                            url = f.optString("url"),
                                            reason = f.optString("reason"),
                                            timestampMillis = f.optLong("ts", 0L),
                                        ),
                                    )
                                }
                            }
                        }
                        add(
                            NovelQueueItem(
                                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                                novelTitle = obj.optString("title"),
                                startUrl = obj.optString("startUrl"),
                                currentUrl = obj.optString("currentUrl"),
                                currentChapterLabel = obj.optString("chapterLabel"),
                                targetLimit = obj.optInt("limit", 50).coerceAtLeast(1),
                                savedCount = obj.optInt("saved", 0).coerceAtLeast(0),
                                status = status,
                                statusMessage = obj.optString("msg"),
                                speedChaptersPerMinute = obj.optDouble("cpm", 0.0),
                                avgSecondsPerChapter = obj.optDouble("avgSec", 0.0),
                                totalBytesSaved = obj.optLong("bytes", 0L),
                                startedAtMillis = obj.optLong("started", 0L),
                                updatedAtMillis = obj.optLong("updated", 0L),
                                completedAtMillis = obj.optLong("completed", 0L),
                                savedUrls = urls,
                                savedHashes = hashes,
                                savedChapterNumbers = nums,
                                failedChapters = failed,
                                lastNextPattern = obj.optString("nextPat"),
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
