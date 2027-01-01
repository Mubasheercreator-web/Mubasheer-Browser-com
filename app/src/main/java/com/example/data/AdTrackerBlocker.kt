package com.example.data

import java.net.URI
import java.util.Locale

/**
 * Lightweight, zero-SDK, on-device Ad & Tracker host blocker designed for fast lookup
 * inside `WebViewClient.shouldInterceptRequest` without slowing down Android 11 devices.
 *
 * Uses exact domain + parent suffix matching so benign sites (e.g., csnovels.com, google.com,
 * wikipedia.org, youtube.com) are never falsely blocked.
 */
object AdTrackerBlocker {

    private val BLOCKED_HOST_SUFFIXES = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "adnxs.com",
        "adsrvr.org",
        "adroll.com",
        "amazon-adsystem.com",
        "taboola.com",
        "outbrain.com",
        "criteo.com",
        "criteo.net",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "casalemedia.com",
        "media.net",
        "mgid.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "adsterra.com",
        "highperformanceformat.com",
        "exoclick.com",
        "juicyads.com",
        "clickadu.com",
        "hilltopads.net",
        "scorecardresearch.com",
        "quantserve.com",
        "hotjar.com",
        "mouseflow.com",
        "fullstory.com",
        "mixpanel.com",
        "amplitude.com",
        "branch.io",
        "appsflyer.com",
        "adjust.com",
        "ads-twitter.com",
        "analytics.yahoo.com",
    )

    // Conservative estimate per blocked third-party ad/tracker payload (~48 KB)
    const val ESTIMATED_BYTES_PER_BLOCK = 48L * 1024L

    fun shouldBlock(requestUrl: String, pageHost: String = ""): Boolean {
        if (requestUrl.isBlank()) return false
        val host = runCatching {
            URI(requestUrl).host?.lowercase(Locale.ROOT)?.removePrefix("www.")
        }.getOrNull() ?: return false

        // Never block first-party requests matching the current page domain
        val cleanPageHost = pageHost.lowercase(Locale.ROOT).removePrefix("www.")
        if (cleanPageHost.isNotBlank() && (host == cleanPageHost || host.endsWith(".$cleanPageHost"))) {
            return false
        }

        // Exact or parent-domain match
        var current = host
        while (current.contains('.')) {
            if (current in BLOCKED_HOST_SUFFIXES) return true
            current = current.substringAfter('.')
        }
        return false
    }
}
