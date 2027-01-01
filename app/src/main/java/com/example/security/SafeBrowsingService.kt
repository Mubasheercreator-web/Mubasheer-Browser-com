package com.example.security

import com.example.data.ApiConfigHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class SafeBrowsingWarningState(
    val url: String,
    val threatCategory: String,
    val reason: String,
    val sourceLabel: String,
)

sealed interface SafeBrowsingResult {
    /** URL passed checks or cloud service returned no threat match (never a 100% guarantee). */
    data object NoThreatFound : SafeBrowsingResult

    /** Cloud check was skipped (offline, incognito privacy, disabled, or no API key/proxy configured). */
    data class Unverified(val reason: String) : SafeBrowsingResult

    /** Threat flagged by Google Safe Browsing v4 or high-confidence deceptive URL pattern. */
    data class Threat(
        val url: String,
        val threatCategory: String,
        val reason: String,
        val sourceLabel: String,
    ) : SafeBrowsingResult {
        fun toWarningState(): SafeBrowsingWarningState = SafeBrowsingWarningState(
            url = url,
            threatCategory = threatCategory,
            reason = reason,
            sourceLabel = sourceLabel,
        )
    }
}

/**
 * Checks navigation URLs for phishing, malware, and deceptive links using:
 * 1. Android WebView's built-in Safe Browsing (configured separately on WebView settings).
 * 2. Optional Google Safe Browsing API v4 via backend proxy (`MUBASHEER_BACKEND_URL`) or
 *    direct `SAFE_BROWSING_API_KEY` from `.env` / Secrets panel.
 * 3. Conservative high-confidence URL spoof heuristics (never flags ordinary websites).
 *
 * Privacy: strips query parameters and fragments before calling any cloud endpoint, and
 * skips cloud lookups in incognito tabs.
 */
class SafeBrowsingService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build(),
    private val apiKeyProvider: () -> String = { ApiConfigHelper.safeBrowsingApiKey },
    private val backendUrlProvider: () -> String = { ApiConfigHelper.backendBaseUrl },
) {
    private val cache = object : LinkedHashMap<String, CacheEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean = size > 100
    }
    private val temporarilyAllowedHosts = mutableSetOf<String>()

    fun allowHostTemporarily(url: String) {
        val host = extractHost(url)
        if (host.isNotEmpty()) {
            synchronized(temporarilyAllowedHosts) { temporarilyAllowedHosts.add(host) }
        }
    }

    fun isHostTemporarilyAllowed(url: String): Boolean {
        val host = extractHost(url)
        return host.isNotEmpty() && synchronized(temporarilyAllowedHosts) { temporarilyAllowedHosts.contains(host) }
    }

    suspend fun checkUrl(
        rawUrl: String,
        enabled: Boolean,
        isIncognito: Boolean,
        isOnline: Boolean,
    ): SafeBrowsingResult {
        if (!enabled) return SafeBrowsingResult.Unverified("Safe Browsing is turned off.")
        if (!rawUrl.startsWith("http://", true) && !rawUrl.startsWith("https://", true)) {
            return SafeBrowsingResult.NoThreatFound
        }
        if (isHostTemporarilyAllowed(rawUrl)) {
            return SafeBrowsingResult.NoThreatFound
        }

        // 1. High-confidence local spoof check (works offline & in incognito, zero network cost).
        detectSuspiciousUrlTrick(rawUrl)?.let { return it }

        // 2. Skip cloud URL lookups in incognito tabs for privacy.
        if (isIncognito) {
            return SafeBrowsingResult.Unverified("Cloud check skipped in private tab.")
        }
        if (!isOnline) {
            return SafeBrowsingResult.Unverified("Offline — cloud reputation check skipped.")
        }

        val sanitizedUrl = stripSensitiveQueryAndFragment(rawUrl) ?: return SafeBrowsingResult.Unverified("Invalid URL.")
        val now = System.currentTimeMillis()
        synchronized(cache) {
            val cached = cache[sanitizedUrl]
            if (cached != null && now - cached.timestampMs < CACHE_TTL_MS) {
                return cached.result
            }
        }

        val backend = backendUrlProvider().trim().trimEnd('/')
        val apiKey = apiKeyProvider().trim()
        if (backend.isEmpty() && apiKey.isEmpty()) {
            return SafeBrowsingResult.Unverified("Cloud reputation service not configured; using built-in WebView Safe Browsing.")
        }

        val cloudResult = queryCloudSafeBrowsing(sanitizedUrl, rawUrl, backend, apiKey)
        if (cloudResult !is SafeBrowsingResult.Unverified) {
            synchronized(cache) {
                cache[sanitizedUrl] = CacheEntry(cloudResult, now)
            }
        }
        return cloudResult
    }

    private suspend fun queryCloudSafeBrowsing(
        sanitizedUrl: String,
        originalUrl: String,
        backend: String,
        apiKey: String,
    ): SafeBrowsingResult = withContext(Dispatchers.IO) {
        val request = if (backend.isNotEmpty()) {
            val body = JSONObject().put("url", sanitizedUrl).toString()
                .toRequestBody(JSON_MEDIA_TYPE)
            Request.Builder()
                .url("$backend/api/safebrowsing/check")
                .post(body)
                .build()
        } else {
            val payload = JSONObject().apply {
                put(
                    "client",
                    JSONObject()
                        .put("clientId", "mubasheer-browser")
                        .put("clientVersion", "5.0"),
                )
                put(
                    "threatInfo",
                    JSONObject()
                        .put(
                            "threatTypes",
                            JSONArray()
                                .put("MALWARE")
                                .put("SOCIAL_ENGINEERING")
                                .put("UNWANTED_SOFTWARE")
                                .put("POTENTIALLY_HARMFUL_APPLICATION"),
                        )
                        .put("platformTypes", JSONArray().put("ANY_PLATFORM"))
                        .put("threatEntryTypes", JSONArray().put("URL"))
                        .put("threatEntries", JSONArray().put(JSONObject().put("url", sanitizedUrl))),
                )
            }
            Request.Builder()
                .url("https://safebrowsing.googleapis.com/v4/threatMatches:find?key=$apiKey")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
        }

        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use SafeBrowsingResult.Unverified("Cloud reputation service returned HTTP ${response.code}.")
                }
                val body = response.body?.string().orEmpty()
                parseSafeBrowsingResponse(body, originalUrl)
            }
        }.getOrElse {
            SafeBrowsingResult.Unverified("Could not reach Safe Browsing service.")
        }
    }

    private data class CacheEntry(
        val result: SafeBrowsingResult,
        val timestampMs: Long,
    )

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val CACHE_TTL_MS = 10 * 60_000L

        fun stripSensitiveQueryAndFragment(rawUrl: String): String? {
            return runCatching {
                val uri = URI(rawUrl.trim())
                val scheme = uri.scheme?.lowercase() ?: return null
                val host = uri.host?.lowercase() ?: return null
                val port = if (uri.port != -1) ":${uri.port}" else ""
                val path = uri.rawPath.orEmpty().ifEmpty { "/" }
                "$scheme://$host$port$path"
            }.getOrNull()
        }

        fun extractHost(rawUrl: String): String {
            return runCatching {
                URI(rawUrl.trim()).host.orEmpty().lowercase().removePrefix("www.")
            }.getOrDefault("")
        }

        fun buildPhishingReportUrl(rawUrl: String): String {
            val encoded = runCatching { URLEncoder.encode(rawUrl, "UTF-8") }.getOrDefault("")
            return "https://safebrowsing.google.com/safebrowsing/report_phish/?url=$encoded"
        }

        fun detectSuspiciousUrlTrick(rawUrl: String): SafeBrowsingResult.Threat? {
            val parsed = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return null
            val authority = parsed.rawAuthority.orEmpty()
            val host = parsed.host.orEmpty().lowercase()

            // Classic credential-masking URL trick: https://trusted-bank.com@evil-host.example/
            if (authority.contains('@') && host.isNotEmpty()) {
                val decoy = authority.substringBefore('@')
                if (decoy.contains('.')) {
                    return SafeBrowsingResult.Threat(
                        url = rawUrl,
                        threatCategory = "Deceptive URL (Phishing Risk)",
                        reason = "This address hides the real destination ($host) behind \"$decoy\". Attackers use this trick to impersonate trusted sites.",
                        sourceLabel = "Mubasheer URL Check",
                    )
                }
            }

            // Flag only punycode hosts combined with explicit sensitive login keywords to avoid false positives.
            if (host.startsWith("xn--") || host.contains(".xn--")) {
                val pathAndQuery = "${parsed.rawPath.orEmpty()} ${parsed.rawQuery.orEmpty()}".lowercase()
                if (pathAndQuery.contains("login") || pathAndQuery.contains("signin") ||
                    pathAndQuery.contains("password") || pathAndQuery.contains("wallet") ||
                    pathAndQuery.contains("verify")
                ) {
                    return SafeBrowsingResult.Threat(
                        url = rawUrl,
                        threatCategory = "Possible Lookalike Domain",
                        reason = "This site uses an internationalized encoded domain ($host) on a sign-in or verification page. Verify the website address carefully.",
                        sourceLabel = "Mubasheer URL Check",
                    )
                }
            }

            return null
        }

        /**
         * Parses either Google Safe Browsing v4 `threatMatches:find` response OR our
         * Cloudflare Worker simplified `{ "threat": true, "threatType": "...", "reason": "..." }` format.
         */
        fun parseSafeBrowsingResponse(jsonBody: String, originalUrl: String): SafeBrowsingResult {
            val trimmed = jsonBody.trim()
            if (trimmed.isEmpty() || trimmed == "{}") {
                return SafeBrowsingResult.NoThreatFound
            }
            return runCatching {
                val root = JSONObject(trimmed)
                // Worker simplified response
                if (root.has("threat")) {
                    if (!root.optBoolean("threat", false)) {
                        return@runCatching SafeBrowsingResult.NoThreatFound
                    }
                    val type = root.optString("threatType", "SUSPICIOUS")
                    return@runCatching SafeBrowsingResult.Threat(
                        url = originalUrl,
                        threatCategory = formatThreatCategory(type),
                        reason = root.optString(
                            "reason",
                            defaultReasonForThreat(type),
                        ),
                        sourceLabel = "Google Safe Browsing",
                    )
                }

                // Direct Google Safe Browsing v4 response
                val matches = root.optJSONArray("matches")
                if (matches == null || matches.length() == 0) {
                    SafeBrowsingResult.NoThreatFound
                } else {
                    val first = matches.optJSONObject(0)
                    val type = first?.optString("threatType", "SOCIAL_ENGINEERING").orEmpty()
                    SafeBrowsingResult.Threat(
                        url = originalUrl,
                        threatCategory = formatThreatCategory(type),
                        reason = defaultReasonForThreat(type),
                        sourceLabel = "Google Safe Browsing",
                    )
                }
            }.getOrDefault(SafeBrowsingResult.Unverified("Could not parse reputation response."))
        }

        fun formatThreatCategory(rawType: String): String = when (rawType.uppercase()) {
            "MALWARE" -> "Malware"
            "SOCIAL_ENGINEERING" -> "Phishing / Deceptive Site"
            "UNWANTED_SOFTWARE" -> "Unwanted Software"
            "POTENTIALLY_HARMFUL_APPLICATION" -> "Harmful App / Download"
            else -> "Potentially Dangerous Website"
        }

        fun defaultReasonForThreat(rawType: String): String = when (rawType.uppercase()) {
            "MALWARE" -> "This website may attempt to install malicious software or harm your device."
            "SOCIAL_ENGINEERING" -> "This page may try to trick you into sharing passwords, banking details, or personal information."
            "UNWANTED_SOFTWARE" -> "This website may distribute deceptive software that changes your device or browser behavior."
            "POTENTIALLY_HARMFUL_APPLICATION" -> "This website links to an application flagged as potentially harmful."
            else -> "Security intelligence flagged this website as potentially unsafe."
        }
    }
}
