package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Lightweight, VPN-compatible search suggestion fetcher with in-memory LRU caching
 * and graceful fallback to local browsing history / URL autocomplete.
 */
class SearchSuggestionsService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build(),
) {
    private val cache = object : LinkedHashMap<String, List<String>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?): Boolean = size > 40
    }

    suspend fun getSuggestions(
        query: String,
        engine: SearchEngine,
        historyEntries: List<HistoryEntity>,
        allowOnlineFetch: Boolean,
        maxResults: Int = 8,
        bookmarks: List<BookmarkEntity> = emptyList(),
    ): List<SearchSuggestionItem> {
        val trimmed = query.trim()
        val results = mutableListOf<SearchSuggestionItem>()
        val seen = mutableSetOf<String>()

        fun addUnique(item: SearchSuggestionItem) {
            val key = (item.targetUrl ?: item.text).trim().lowercase()
            if (key.isNotEmpty() && seen.add(key) && results.size < maxResults) {
                results += item
            }
        }

        if (trimmed.length < 2) {
            val qLower = trimmed.lowercase()
            bookmarks
                .filter { qLower.isEmpty() || it.title.lowercase().contains(qLower) || it.url.lowercase().contains(qLower) }
                .take(3)
                .forEach { bm ->
                    addUnique(
                        SearchSuggestionItem(
                            text = bm.title.ifBlank { bm.url },
                            subtitle = bm.url,
                            targetUrl = bm.url,
                            source = SuggestionSource.BOOKMARK,
                        ),
                    )
                }
            historyEntries
                .groupBy { it.url.lowercase() }
                .values
                .sortedByDescending { it.size }
                .map { it.first() }
                .filter { qLower.isEmpty() || it.title.lowercase().contains(qLower) || it.url.lowercase().contains(qLower) }
                .take(4)
                .forEach { entry ->
                    addUnique(
                        SearchSuggestionItem(
                            text = entry.title.ifBlank { entry.url },
                            subtitle = entry.url,
                            targetUrl = entry.url,
                            source = SuggestionSource.FREQUENT,
                        ),
                    )
                }
            return results
        }

        // 1. URL autocomplete shortcut when input looks like a domain
        if (trimmed.contains('.') && !trimmed.contains(' ')) {
            val fullUrl = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                trimmed
            } else {
                "https://$trimmed"
            }
            addUnique(
                SearchSuggestionItem(
                    text = trimmed,
                    subtitle = "Open website",
                    targetUrl = fullUrl,
                    source = SuggestionSource.URL,
                ),
            )
        }

        // 2. Bookmarks matching query (instant, zero data)
        val qLower = trimmed.lowercase()
        bookmarks
            .filter { it.title.lowercase().contains(qLower) || it.url.lowercase().contains(qLower) }
            .take(2)
            .forEach { bm ->
                addUnique(
                    SearchSuggestionItem(
                        text = bm.title.ifBlank { bm.url },
                        subtitle = bm.url,
                        targetUrl = bm.url,
                        source = SuggestionSource.BOOKMARK,
                    ),
                )
            }

        // 3. Local history matches (instant, zero data usage)
        historyEntries
            .filter {
                it.title.lowercase().contains(qLower) || it.url.lowercase().contains(qLower)
            }
            .take(3)
            .forEach { entry ->
                addUnique(
                    SearchSuggestionItem(
                        text = entry.title.ifBlank { entry.url },
                        subtitle = entry.url,
                        targetUrl = entry.url,
                        source = SuggestionSource.HISTORY,
                    ),
                )
            }

        // 4. Online suggestions (respects Data Saver / slow network / offline flags)
        if (allowOnlineFetch && results.size < maxResults) {
            val online = fetchOnlineSuggestions(trimmed, engine)
            online.forEach { suggestion ->
                addUnique(
                    SearchSuggestionItem(
                        text = suggestion,
                        subtitle = "${engine.displayName} suggestion",
                        targetUrl = null,
                        source = SuggestionSource.ONLINE,
                    ),
                )
            }
        }

        return results
    }

    private suspend fun fetchOnlineSuggestions(query: String, engine: SearchEngine): List<String> =
        withContext(Dispatchers.IO) {
            val cacheKey = "${engine.id}:${query.lowercase()}"
            synchronized(cache) {
                cache[cacheKey]?.let { return@withContext it }
            }
            val encoded = runCatching { URLEncoder.encode(query, "UTF-8") }.getOrNull() ?: return@withContext emptyList()
            val endpoint = when (engine) {
                SearchEngine.DUCKDUCKGO -> "https://duckduckgo.com/ac/?q=$encoded&type=list"
                else -> "https://suggestqueries.google.com/complete/search?client=firefox&q=$encoded"
            }
            val request = Request.Builder()
                .url(endpoint)
                .header("Accept", "application/json")
                .build()
            val parsed = runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use emptyList()
                    val body = response.body?.string().orEmpty()
                    parseOpenSearchSuggestions(body)
                }
            }.getOrDefault(emptyList())

            if (parsed.isNotEmpty()) {
                synchronized(cache) {
                    cache[cacheKey] = parsed
                }
            }
            parsed
        }

    companion object {
        /**
         * Parses standard OpenSearch JSON array format: `["query", ["suggestion1", "suggestion2", ...]]`.
         * Both Google Firefox-client suggest and DuckDuckGo `type=list` return this schema.
         */
        fun parseOpenSearchSuggestions(jsonBody: String): List<String> {
            if (jsonBody.isBlank()) return emptyList()
            return runCatching {
                val root = JSONArray(jsonBody)
                if (root.length() < 2) return emptyList()
                val suggestions = root.optJSONArray(1) ?: return emptyList()
                buildList {
                    for (i in 0 until suggestions.length()) {
                        val item = suggestions.optString(i).trim()
                        if (item.isNotEmpty()) add(item)
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
