package com.example.data

import com.example.BuildConfig

/**
 * Adaptive browsing performance profile tuned for 3G, metered, VPN, and fast connections.
 */
enum class NetworkPerformanceMode(val id: String, val label: String, val description: String) {
    AUTOMATIC(
        id = "automatic",
        label = "Automatic",
        description = "Adapts caching & image loading automatically for slow 3G/metered networks.",
    ),
    DATA_SAVER(
        id = "data_saver",
        label = "Data Saver",
        description = "Saves mobile data: blocks auto images, prefers cache, pauses live suggestions.",
    ),
    BALANCED(
        id = "balanced",
        label = "Balanced",
        description = "Normal page loading with smart HTTP caching and light suggestions.",
    ),
    FAST_BROWSING(
        id = "fast_browsing",
        label = "Fast Browsing",
        description = "Loads pages immediately with aggressive caching and prefetched suggestions.",
    );

    companion object {
        fun fromId(raw: String?): NetworkPerformanceMode =
            entries.firstOrNull { it.id == raw } ?: AUTOMATIC
    }
}

/**
 * Offline & reader scrolling direction mode.
 */
enum class ReaderScrollMode(val id: String, val label: String) {
    VERTICAL("vertical", "Vertical Scroll"),
    HORIZONTAL("horizontal", "Horizontal Page Turn");

    companion object {
        fun fromId(raw: String?): ReaderScrollMode =
            entries.firstOrNull { it.id == raw } ?: VERTICAL
    }
}

/**
 * Offline & live reader color palette theme.
 */
enum class ReaderThemeMode(val id: String, val label: String, val bgHex: String, val textHex: String) {
    LIGHT("light", "Light", "#FAF9F6", "#1A1D21"),
    SEPIA("sepia", "Sepia", "#F4ECD8", "#3B2F1E"),
    DARK("dark", "Dark", "#12171D", "#E8EDF2");

    companion object {
        fun fromId(raw: String?, fallbackDarkTint: Boolean = true): ReaderThemeMode =
            entries.firstOrNull { it.id == raw } ?: if (fallbackDarkTint) DARK else LIGHT
    }
}

/**
 * Website permission categories managed per origin by the user.
 */
enum class SitePermissionType(val id: String, val label: String) {
    CAMERA("camera", "Camera"),
    MICROPHONE("microphone", "Microphone"),
    GEOLOCATION("geolocation", "Location");

    companion object {
        fun fromId(raw: String?): SitePermissionType? =
            entries.firstOrNull { it.id == raw }
    }
}

enum class SitePermissionDecision(val id: String, val label: String) {
    ALLOW("allow", "Allowed"),
    DENY("deny", "Blocked");

    companion object {
        fun fromId(raw: String?): SitePermissionDecision =
            entries.firstOrNull { it.id == raw } ?: DENY
    }
}

data class SitePermissionEntry(
    val origin: String,
    val type: SitePermissionType,
    val decision: SitePermissionDecision,
    val updatedAtMillis: Long = 0L,
)

enum class SuggestionSource {
    HISTORY,
    BOOKMARK,
    FREQUENT,
    ONLINE,
    URL,
}

data class SearchSuggestionItem(
    val text: String,
    val subtitle: String = "",
    val targetUrl: String? = null,
    val source: SuggestionSource = SuggestionSource.ONLINE,
)

/**
 * Safely inspects Secrets Gradle Plugin BuildConfig values without ever exposing keys in UI or logs.
 */
object ApiConfigHelper {
    private fun cleanValue(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        val upper = trimmed.uppercase()
        if (upper.startsWith("YOUR_") ||
            upper.startsWith("MY_") ||
            upper.startsWith("REPLACE_") ||
            upper == "PLACEHOLDER" ||
            trimmed.contains("your-worker.example.workers.dev", ignoreCase = true)
        ) {
            return ""
        }
        return trimmed
    }

    val auddApiKey: String
        get() = cleanValue(BuildConfig.AUDD_API_KEY)

    val safeBrowsingApiKey: String
        get() = cleanValue(BuildConfig.SAFE_BROWSING_API_KEY)

    val backendBaseUrl: String
        get() = cleanValue(BuildConfig.MUBASHEER_BACKEND_URL)
            .trimEnd('/')
            .takeIf { it.startsWith("https://", ignoreCase = true) }
            .orEmpty()

    val isMusicDiscoveryConfigured: Boolean
        get() = backendBaseUrl.isNotEmpty() || auddApiKey.isNotEmpty()

    val isSafeBrowsingCloudConfigured: Boolean
        get() = backendBaseUrl.isNotEmpty() || safeBrowsingApiKey.isNotEmpty()
}
