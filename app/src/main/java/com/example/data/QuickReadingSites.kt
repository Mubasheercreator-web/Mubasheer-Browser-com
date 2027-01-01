package com.example.data

data class QuickReadingSite(
    val title: String,
    val subtitle: String,
    val url: String,
    val category: String,
)

val defaultQuickReadingSites = listOf(
    QuickReadingSite(
        title = "Standard Ebooks",
        subtitle = "Cleanly typeset classic novels",
        url = "https://standardebooks.org/ebooks",
        category = "Classics",
    ),
    QuickReadingSite(
        title = "Project Gutenberg",
        subtitle = "70,000+ free public domain books",
        url = "https://www.gutenberg.org",
        category = "Library",
    ),
    QuickReadingSite(
        title = "Royal Road",
        subtitle = "Serialized fiction & web novels",
        url = "https://www.royalroad.com",
        category = "Web Novels",
    ),
    QuickReadingSite(
        title = "Wikisource",
        subtitle = "Free poems, stories & essays",
        url = "https://en.wikisource.org",
        category = "Reference",
    ),
)
