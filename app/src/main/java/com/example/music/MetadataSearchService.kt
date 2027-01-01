package com.example.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class CatalogTrackResult(
    val title: String,
    val artist: String,
    val album: String = "",
    val releaseYear: String = "",
    val source: String, // "MusicBrainz" or "iTunes"
    val previewOrLink: String = "",
    val youtubeSearchUrl: String,
    val audiomackSearchUrl: String,
    val spotifySearchUrl: String,
)

/**
 * Free, zero-API-key song metadata search helper built specifically to help find global AND
 * African / Nigerian / Ibira / independent artists (e.g., 2Rich, Akirus) by artist name, song
 * title, lyrics snippet, or language — with zero fake results.
 *
 * Uses:
 * - iTunes Search API (no key, public JSON metadata)
 * - MusicBrainz WS/2 Recording Search (no key, open community catalog — great for indie/local tracks)
 */
class MetadataSearchService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build(),
) {
    suspend fun searchCatalog(
        query: String,
        regionOrLanguageHint: String = "",
    ): Result<List<CatalogTrackResult>> = withContext(Dispatchers.IO) {
        val cleanQuery = listOf(query.trim(), regionOrLanguageHint.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (cleanQuery.length < 2) {
            return@withContext Result.failure(IllegalArgumentException("Enter a song title, artist name, or lyrics line."))
        }

        val combined = mutableListOf<CatalogTrackResult>()
        val seenKeys = HashSet<String>()

        fun addUnique(item: CatalogTrackResult) {
            val key = "${item.title.lowercase().trim()}|${item.artist.lowercase().trim()}"
            if (item.title.isNotBlank() && seenKeys.add(key)) {
                combined.add(item)
            }
        }

        // 1. iTunes Search API (free, no key)
        runCatching {
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            val req = Request.Builder()
                .url("https://itunes.apple.com/search?term=$encoded&entity=song&limit=10")
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    parseItunesJson(resp.body?.string().orEmpty()).forEach(::addUnique)
                }
            }
        }

        // 2. MusicBrainz open catalog (free, no key — requires descriptive User-Agent)
        runCatching {
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            val req = Request.Builder()
                .url("https://musicbrainz.org/ws/2/recording/?query=$encoded&fmt=json&limit=10")
                .header("User-Agent", "MubasheerBrowser/7.0 (https://mubasheertech.pages.dev)")
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    parseMusicBrainzJson(resp.body?.string().orEmpty()).forEach(::addUnique)
                }
            }
        }

        Result.success(combined.take(20))
    }

    companion object {
        fun buildStreamingUrls(title: String, artist: String): Triple<String, String, String> {
            val q = URLEncoder.encode("$title $artist".trim(), "UTF-8")
            return Triple(
                "https://www.youtube.com/results?search_query=$q",
                "https://audiomack.com/search?q=$q",
                "https://open.spotify.com/search/$q",
            )
        }

        internal fun parseItunesJson(rawJson: String): List<CatalogTrackResult> {
            if (rawJson.isBlank()) return emptyList()
            return runCatching {
                val root = JSONObject(rawJson)
                val arr = root.optJSONArray("results") ?: return emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val title = obj.optString("trackName").trim()
                        val artist = obj.optString("artistName").trim()
                        if (title.isBlank()) continue
                        val album = obj.optString("collectionName").trim()
                        val year = obj.optString("releaseDate").take(4)
                        val trackView = obj.optString("trackViewUrl").trim()
                        val (yt, am, sp) = buildStreamingUrls(title, artist)
                        add(
                            CatalogTrackResult(
                                title = title,
                                artist = artist.ifBlank { "Unknown artist" },
                                album = album,
                                releaseYear = year,
                                source = "iTunes",
                                previewOrLink = trackView,
                                youtubeSearchUrl = yt,
                                audiomackSearchUrl = am,
                                spotifySearchUrl = sp,
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        internal fun parseMusicBrainzJson(rawJson: String): List<CatalogTrackResult> {
            if (rawJson.isBlank()) return emptyList()
            return runCatching {
                val root = JSONObject(rawJson)
                val arr = root.optJSONArray("recordings") ?: return emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val title = obj.optString("title").trim()
                        if (title.isBlank()) continue
                        val credits = obj.optJSONArray("artist-credit")
                        val artist = buildString {
                            if (credits != null) {
                                for (j in 0 until credits.length()) {
                                    val c = credits.optJSONObject(j) ?: continue
                                    val n = c.optString("name")
                                    if (n.isNotBlank()) {
                                        if (isNotEmpty()) append(", ")
                                        append(n)
                                    }
                                }
                            }
                        }.ifBlank { "Unknown artist" }
                        val releases = obj.optJSONArray("releases")
                        val album = releases?.optJSONObject(0)?.optString("title").orEmpty()
                        val year = releases?.optJSONObject(0)?.optString("date").orEmpty().take(4)
                        val (yt, am, sp) = buildStreamingUrls(title, artist)
                        add(
                            CatalogTrackResult(
                                title = title,
                                artist = artist,
                                album = album,
                                releaseYear = year,
                                source = "MusicBrainz",
                                previewOrLink = "",
                                youtubeSearchUrl = yt,
                                audiomackSearchUrl = am,
                                spotifySearchUrl = sp,
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
