package com.example.music

import com.example.data.ApiConfigHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class RecognizedTrack(
    val title: String,
    val artist: String,
    val album: String = "",
    val releaseDate: String = "",
    val artworkUrl: String = "",
    val spotifyUrl: String = "",
    val youtubeUrl: String = "",
    val audiomackUrl: String = "",
    val appleMusicUrl: String = "",
    val providerName: String = "AudD",
)

sealed interface MusicRecognitionResult {
    data class Match(val track: RecognizedTrack) : MusicRecognitionResult
    data object NoMatch : MusicRecognitionResult
    data class ProviderNotConfigured(val message: String) : MusicRecognitionResult
    data class Error(val message: String) : MusicRecognitionResult
}

/**
 * Real song recognition client using either:
 * 1. Mubasheer's optional backend proxy (`MUBASHEER_BACKEND_URL/api/music/recognize`), OR
 * 2. Direct AudD REST API (`https://api.audd.io/`) when `AUDD_API_KEY` is configured via Secrets panel.
 *
 * NEVER generates fake or placeholder matches.
 */
class MusicRecognitionService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build(),
    private val apiKeyProvider: () -> String = { ApiConfigHelper.auddApiKey },
    private val backendUrlProvider: () -> String = { ApiConfigHelper.backendBaseUrl },
) {
    fun isConfigured(): Boolean =
        backendUrlProvider().isNotBlank() || apiKeyProvider().isNotBlank()

    suspend fun recognizeAudioFile(audioFile: File): MusicRecognitionResult = withContext(Dispatchers.IO) {
        val backend = backendUrlProvider().trim().trimEnd('/')
        val apiKey = apiKeyProvider().trim()
        if (backend.isEmpty() && apiKey.isEmpty()) {
            return@withContext MusicRecognitionResult.ProviderNotConfigured(
                "Music recognition service is not configured yet. Set MUBASHEER_BACKEND_URL (recommended) or AUDD_API_KEY in AI Studio Secrets and rebuild to enable live song identification.",
            )
        }
        if (!audioFile.exists() || audioFile.length() < 1_024L) {
            return@withContext MusicRecognitionResult.Error("Audio clip was too short. Please try again.")
        }

        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .apply {
                if (backend.isEmpty()) {
                    addFormDataPart("api_token", apiKey)
                }
                addFormDataPart("return", "spotify,apple_music")
                addFormDataPart(
                    "file",
                    audioFile.name,
                    audioFile.asRequestBody("audio/mp4".toMediaType()),
                )
            }
            .build()

        val endpoint = if (backend.isNotEmpty()) {
            "$backend/api/music/recognize"
        } else {
            "https://api.audd.io/"
        }

        val request = Request.Builder()
            .url(endpoint)
            .post(multipart)
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@use MusicRecognitionResult.Error(
                        "Recognition server returned HTTP ${response.code}. Please try again.",
                    )
                }
                parseAudDResponse(body)
            }
        }.getOrElse { ex ->
            MusicRecognitionResult.Error(
                ex.message?.takeIf { it.isNotBlank() } ?: "Network error while identifying song.",
            )
        }
    }

    companion object {
        fun buildSearchUrl(base: String, artist: String, title: String): String {
            val q = "$artist $title".trim()
            val encoded = runCatching { URLEncoder.encode(q, "UTF-8") }.getOrDefault("")
            return "$base$encoded"
        }

        /**
         * Parses standard AudD JSON response (used both directly and by our Cloudflare Worker proxy).
         */
        fun parseAudDResponse(jsonBody: String): MusicRecognitionResult {
            if (jsonBody.isBlank()) {
                return MusicRecognitionResult.Error("Empty response from recognition service.")
            }
            return runCatching {
                val root = JSONObject(jsonBody)
                val status = root.optString("status", "")
                if (status.equals("error", ignoreCase = true)) {
                    val errMsg = root.optJSONObject("error")?.optString("error_message")
                        ?.takeIf { it.isNotBlank() }
                        ?: "Music recognition request failed."
                    return@runCatching MusicRecognitionResult.Error(errMsg)
                }
                if (root.isNull("result")) {
                    return@runCatching MusicRecognitionResult.NoMatch
                }
                val result = root.optJSONObject("result") ?: return@runCatching MusicRecognitionResult.NoMatch
                val title = result.optString("title").trim()
                val artist = result.optString("artist").trim()
                if (title.isEmpty() && artist.isEmpty()) {
                    return@runCatching MusicRecognitionResult.NoMatch
                }
                val spotifyObj = result.optJSONObject("spotify")
                val albumObj = spotifyObj?.optJSONObject("album")
                val artworkUrl = albumObj?.optJSONArray("images")
                    ?.optJSONObject(0)
                    ?.optString("url")
                    .orEmpty()
                    .ifBlank {
                        result.optJSONObject("apple_music")
                            ?.optJSONObject("artwork")
                            ?.optString("url")
                            ?.replace("{w}", "400")
                            ?.replace("{h}", "400")
                            .orEmpty()
                    }

                val spotifyUrl = spotifyObj
                    ?.optJSONObject("external_urls")
                    ?.optString("spotify")
                    .orEmpty()
                    .ifBlank {
                        buildSearchUrl("https://open.spotify.com/search/", artist, title)
                    }
                val appleMusicUrl = result.optJSONObject("apple_music")
                    ?.optString("url")
                    .orEmpty()
                val youtubeUrl = buildSearchUrl("https://www.youtube.com/results?search_query=", artist, title)
                val audiomackUrl = buildSearchUrl("https://audiomack.com/search?q=", artist, title)

                MusicRecognitionResult.Match(
                    RecognizedTrack(
                        title = title.ifBlank { "Unknown title" },
                        artist = artist.ifBlank { "Unknown artist" },
                        album = result.optString("album").trim(),
                        releaseDate = result.optString("release_date").trim(),
                        artworkUrl = artworkUrl,
                        spotifyUrl = spotifyUrl,
                        youtubeUrl = youtubeUrl,
                        audiomackUrl = audiomackUrl,
                        appleMusicUrl = appleMusicUrl,
                        providerName = "AudD",
                    ),
                )
            }.getOrElse {
                MusicRecognitionResult.Error("Could not read recognition response.")
            }
        }
    }
}
