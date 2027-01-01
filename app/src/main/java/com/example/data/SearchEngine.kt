package com.example.data

import java.net.URLEncoder

enum class SearchEngine(
    val id: String,
    val displayName: String,
    val homeUrl: String,
    val searchUrlPrefix: String,
) {
    GOOGLE(
        id = "google",
        displayName = "Google",
        homeUrl = "https://www.google.com",
        searchUrlPrefix = "https://www.google.com/search?q=",
    ),
    BING(
        id = "bing",
        displayName = "Bing",
        homeUrl = "https://www.bing.com",
        searchUrlPrefix = "https://www.bing.com/search?q=",
    ),
    YAHOO(
        id = "yahoo",
        displayName = "Yahoo",
        homeUrl = "https://search.yahoo.com",
        searchUrlPrefix = "https://search.yahoo.com/search?p=",
    ),
    DUCKDUCKGO(
        id = "duckduckgo",
        displayName = "DuckDuckGo",
        homeUrl = "https://duckduckgo.com",
        searchUrlPrefix = "https://duckduckgo.com/?q=",
    ),
    ECOSIA(
        id = "ecosia",
        displayName = "Ecosia",
        homeUrl = "https://www.ecosia.org",
        searchUrlPrefix = "https://www.ecosia.org/search?q=",
    ),
    BRAVE(
        id = "brave",
        displayName = "Brave Search",
        homeUrl = "https://search.brave.com",
        searchUrlPrefix = "https://search.brave.com/search?q=",
    );

    fun buildSearchUrl(query: String): String {
        val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        return "$searchUrlPrefix$encoded"
    }

    companion object {
        const val WIKIPEDIA_SEARCH_PREFIX = "https://en.wikipedia.org/wiki/Special:Search?search="

        fun buildWikipediaSearchUrl(query: String): String {
            val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
            return "$WIKIPEDIA_SEARCH_PREFIX$encoded"
        }

        fun fromId(id: String?): SearchEngine {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: GOOGLE
        }
    }
}

enum class AppThemeMode(val id: String, val label: String) {
    DARK("dark", "Dark"),
    LIGHT("light", "Light"),
    SYSTEM("system", "System");

    companion object {
        fun fromId(id: String?): AppThemeMode {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: DARK
        }
    }
}
