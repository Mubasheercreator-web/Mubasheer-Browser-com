package com.example.novel

import com.example.data.NovelIdentity
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/**
 * Pure-Kotlin parsed representation of an HTML novel chapter fetched directly over HTTP.
 * Zero WebView dependency so it works safely inside a background foreground-service / JVM tests.
 */
data class ParsedHtmlChapter(
    val url: String,
    val pageTitle: String,
    val novelTitle: String,
    val chapterTitle: String,
    val chapterNumber: Int?,
    val chapterNumberDecimal: Double?,
    val paragraphs: List<String>,
    val wordCount: Int,
    val contentHash: String,
    val nextUrl: String?,
    val nextLabel: String,
    val nextDetectionMethod: String,
    val prevUrl: String?,
    val isLikelyLastChapter: Boolean,
    val isBlockedOrPaywalled: Boolean,
    val blockReason: String,
    val isNovelChapter: Boolean,
    val confidenceScore: Int,
    val isReverseChronological: Boolean = false,
) {
    val displayNovelTitle: String
        get() = novelTitle.trim().ifBlank { pageTitle.trim().ifBlank { "Untitled Novel" } }

    val displayChapterTitle: String
        get() = chapterTitle.trim().ifBlank {
            when {
                chapterNumberDecimal != null && chapterNumberDecimal % 1.0 != 0.0 ->
                    "Chapter ${formatDecimal(chapterNumberDecimal)}"
                chapterNumber != null -> "Chapter $chapterNumber"
                else -> pageTitle.trim().ifBlank { "Chapter" }
            }
        }

    fun toStandaloneHtml(themeBackground: String = "#12171D", themeText: String = "#EEF2F6"): String {
        val safeTitle = escapeHtml(
            if (novelTitle.isNotBlank() && !displayChapterTitle.contains(novelTitle, ignoreCase = true)) {
                "$novelTitle — $displayChapterTitle"
            } else {
                displayChapterTitle
            },
        )
        val safeNovel = escapeHtml(displayNovelTitle)
        val safeChapter = escapeHtml(displayChapterTitle)
        val safeUrl = escapeHtml(url)
        val bodyParagraphs = paragraphs.joinToString("\n") { p ->
            "<p>${escapeHtml(p)}</p>"
        }
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>$safeTitle</title>
              <style>
                :root { color-scheme: dark light; }
                body {
                  margin: 0;
                  padding: 20px 18px 80px 18px;
                  background: $themeBackground;
                  color: $themeText;
                  font-family: Georgia, "Times New Roman", serif;
                  font-size: 18px;
                  line-height: 1.72;
                  max-width: 720px;
                  margin-left: auto;
                  margin-right: auto;
                  word-wrap: break-word;
                }
                header.mb-head {
                  border-bottom: 1px solid rgba(148, 163, 184, 0.25);
                  padding-bottom: 14px;
                  margin-bottom: 22px;
                }
                .mb-novel {
                  font-family: system-ui, -apple-system, sans-serif;
                  font-size: 12px;
                  text-transform: uppercase;
                  letter-spacing: 0.08em;
                  opacity: 0.72;
                  margin: 0 0 6px 0;
                }
                h1.mb-chapter {
                  font-size: 24px;
                  line-height: 1.28;
                  margin: 0 0 8px 0;
                  font-weight: 700;
                }
                .mb-meta {
                  font-family: system-ui, -apple-system, sans-serif;
                  font-size: 12px;
                  opacity: 0.65;
                  margin: 0;
                }
                article.mb-body p {
                  margin: 0 0 1.05em 0;
                  text-align: left;
                }
              </style>
            </head>
            <body data-mubasheer-snapshot="1" data-source-url="$safeUrl">
              <header class="mb-head">
                <p class="mb-novel">$safeNovel</p>
                <h1 class="mb-chapter">$safeChapter</h1>
                <p class="mb-meta">$wordCount words · Saved for offline reading in Mubasheer Browser</p>
              </header>
              <article class="mb-body">
                $bodyParagraphs
              </article>
            </body>
            </html>
        """.trimIndent()
    }

    private fun escapeHtml(text: String): String = buildString(text.length + 16) {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    private fun formatDecimal(value: Double): String {
        val trimmed = String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
        return trimmed
    }
}

/**
 * Universal HTML novel parser designed to work across standard multi-page web novel sites
 * (WordPress/Madara, RoyalRoad, Novelfull, Wuxia-style sites, LightNovel sites, custom readers)
 * without hardcoding site-specific paths.
 *
 * Strictly detects login walls, paywalls, coin/VIP locks, and bot-protection pages so the
 * downloader stops cleanly instead of saving junk or attempting to bypass access restrictions.
 */
object UniversalHtmlChapterParser {

    private val SCRIPT_STYLE_REGEX = Regex(
        """<(script|style|noscript|svg|iframe|canvas|form)\b[^>]*>.*?</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val HTML_COMMENT_REGEX = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
    private val TITLE_TAG_REGEX = Regex("""<title\b[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val H_TAG_REGEX = Regex("""<h[1-3]\b[^>]*>(.*?)</h[1-3]>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val META_TAG_REGEX = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val LINK_TAG_REGEX = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ANCHOR_TAG_REGEX = Regex("""<a\b([^>]*)>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val PARAGRAPH_TAG_REGEX = Regex("""<(p|div)\b([^>]*)>(.*?)</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val BR_REGEX = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val ALL_TAGS_REGEX = Regex("""<[^>]+>""")
    private val MULTI_WS_REGEX = Regex("""\s+""")
    private val ATTR_REGEX = Regex("""([a-zA-Z_:][\w:.-]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""")

    private val NEGATIVE_LINK_WORDS = listOf(
        "comment", "reply", "share", "facebook", "twitter", "telegram", "discord",
        "whatsapp", "reddit", "pinterest", "login", "sign in", "register", "signup",
        "home", "category", "genre", "search", "bookmark", "favorite", "report",
        "privacy", "terms", "contact", "dmca", "cookie", "advert", "donate",
        "patreon", "ko-fi", "buy coins", "unlock", "subscribe", "vip", "latest",
        "popular", "trending", "ranking", "author", "profile",
    )

    private val NEXT_STRONG_WORDS = listOf(
        "next chapter", "next chap", "next ch", "next page", "next episode",
        "chapter next", "continue reading", "read next", "go to next",
    )
    private val NEXT_SHORT_WORDS = setOf("next", "nxt", "continue", "older", "older chapter", "forward", ">", "»", "›", "→", "➔", "❯")
    private val PREV_STRONG_WORDS = listOf(
        "previous chapter", "prev chapter", "prev chap", "previous page", "previous episode",
        "last chapter", "newer chapter",
    )
    private val PREV_SHORT_WORDS = setOf("prev", "previous", "back", "newer", "<", "«", "‹", "←", "❮")

    private val PAYWALL_PATTERNS = listOf(
        "buy this chapter", "unlock this chapter", "purchase coins", "insufficient coins",
        "subscribe to read", "members only", "premium chapter", "vip chapter",
        "sign in to continue reading", "log in to continue reading", "please login to read",
        "you need to log in", "create an account to read", "paywall",
    )

    private val BOT_CHALLENGE_PATTERNS = listOf(
        "checking your browser", "just a moment...", "cf-browser-verification",
        "attention required! | cloudflare", "ddos-guard", "verify you are human",
        "enable javascript and cookies to continue", "captcha",
    )

    private val NOISE_LINE_PATTERNS = listOf(
        "if you find any errors", "read latest chapters at", "please report us",
        "advertisement", "sponsored content", "join our discord", "support us on patreon",
        "prev chapter", "next chapter", "table of contents", "all rights reserved",
        "leave a comment", "post comment", "add comment", "load comments",
    )

    fun parse(
        rawHtml: String,
        pageUrl: String,
        learnedNextHrefPattern: String = "",
    ): ParsedHtmlChapter {
        val baseUri = runCatching { URI(pageUrl) }.getOrNull()
        val strippedNoComments = rawHtml.replace(HTML_COMMENT_REGEX, " ")
        val metaMap = extractMeta(strippedNoComments)
        val pageTitle = cleanText(TITLE_TAG_REGEX.find(strippedNoComments)?.groupValues?.getOrNull(1).orEmpty())
            .ifBlank { metaMap["og:title"].orEmpty() }

        val lowerFull = strippedNoComments.lowercase(Locale.ROOT)
        // Check bot/challenge page early
        val isBotPage = BOT_CHALLENGE_PATTERNS.any { lowerFull.contains(it) } && strippedNoComments.length < 35_000
        if (isBotPage) {
            return ParsedHtmlChapter(
                url = pageUrl,
                pageTitle = pageTitle,
                novelTitle = "",
                chapterTitle = "",
                chapterNumber = null,
                chapterNumberDecimal = null,
                paragraphs = emptyList(),
                wordCount = 0,
                contentHash = "",
                nextUrl = null,
                nextLabel = "",
                nextDetectionMethod = "",
                prevUrl = null,
                isLikelyLastChapter = false,
                isBlockedOrPaywalled = true,
                blockReason = "Site requires browser verification (open this tab once in Mubasheer Browser).",
                isNovelChapter = false,
                confidenceScore = 0,
            )
        }

        // Remove scripts/styles/iframes for clean text & link extraction
        val cleanHtml = strippedNoComments.replace(SCRIPT_STYLE_REGEX, " ")

        val headings = H_TAG_REGEX.findAll(cleanHtml)
            .map { cleanText(it.groupValues[1]) }
            .filter { it.length in 2..160 }
            .toList()

        val chapterTitle = detectChapterTitle(pageTitle, headings)
        val novelTitle = detectNovelTitle(pageTitle, chapterTitle, metaMap, headings, pageUrl)
        val chapterDecimal = NovelIdentity.extractChapterNumberDecimal(chapterTitle, pageUrl)
            ?: NovelIdentity.extractChapterNumberDecimal(pageTitle, pageUrl)
        val chapterInt = chapterDecimal?.toInt()?.takeIf { it > 0 }

        val bodyParagraphs = extractChapterParagraphs(cleanHtml)
        val bodyText = bodyParagraphs.joinToString("\n\n")
        val lowerBody = bodyText.lowercase(Locale.ROOT)
        val wordCount = countWords(bodyText)

        // Check paywall/login honestly — never bypass!
        val matchedPaywall = PAYWALL_PATTERNS.firstOrNull { lowerBody.contains(it) || (wordCount < 140 && lowerFull.contains(it)) }
        val isPaywalled = matchedPaywall != null && wordCount < 280
        val hasPasswordForm = lowerFull.contains("type=\"password\"") || lowerFull.contains("type='password'")
        val isLoginWall = hasPasswordForm && wordCount < 160

        val blockReason = when {
            isPaywalled -> "Locked or paywalled chapter detected (\"$matchedPaywall\"). Download stopped to respect site access."
            isLoginWall -> "Login required to view this chapter. Sign in inside Mubasheer Browser first, then retry."
            else -> ""
        }

        val navResult = detectNavigationLinks(
            cleanHtml = cleanHtml,
            rawHtml = strippedNoComments,
            baseUri = baseUri,
            currentUrl = pageUrl,
            currentChapterNum = chapterDecimal,
            learnedNextHrefPattern = learnedNextHrefPattern,
        )

        val contentHash = sha256(bodyText.take(6_000).lowercase(Locale.ROOT).replace(MULTI_WS_REGEX, " ").trim())

        // Compute novel-chapter confidence score (0..100)
        var confidence = 0
        if (wordCount >= 180) confidence += 30
        else if (wordCount >= 80) confidence += 15
        if (chapterDecimal != null) confidence += 28
        if (chapterTitle.contains(Regex("""\b(chapter|ch|episode|ep|part|prologue|epilogue)\b""", RegexOption.IGNORE_CASE))) confidence += 15
        if (navResult.nextUrl != null || navResult.prevUrl != null) confidence += 22
        if (bodyParagraphs.size >= 4) confidence += 10
        if (isPaywalled || isLoginWall) confidence = confidence.coerceAtMost(40)
        confidence = confidence.coerceIn(0, 100)

        val isNovelChapter = !isPaywalled && !isLoginWall && wordCount >= 70 && confidence >= 45
        val isLikelyLast = navResult.nextUrl == null && !isPaywalled && !isLoginWall && navResult.nextExplicitlyDisabled

        return ParsedHtmlChapter(
            url = pageUrl,
            pageTitle = pageTitle,
            novelTitle = novelTitle,
            chapterTitle = chapterTitle.ifBlank { pageTitle },
            chapterNumber = chapterInt,
            chapterNumberDecimal = chapterDecimal,
            paragraphs = bodyParagraphs,
            wordCount = wordCount,
            contentHash = contentHash,
            nextUrl = navResult.nextUrl,
            nextLabel = navResult.nextLabel,
            nextDetectionMethod = navResult.nextMethod,
            prevUrl = navResult.prevUrl,
            isLikelyLastChapter = isLikelyLast,
            isBlockedOrPaywalled = isPaywalled || isLoginWall,
            blockReason = blockReason,
            isNovelChapter = isNovelChapter,
            confidenceScore = confidence,
            isReverseChronological = navResult.isReverseChronological,
        )
    }

    private data class NavDetection(
        val nextUrl: String? = null,
        val nextLabel: String = "",
        val nextMethod: String = "",
        val prevUrl: String? = null,
        val nextExplicitlyDisabled: Boolean = false,
        val isReverseChronological: Boolean = false,
    )

    private data class CandidateLink(
        val url: String,
        val score: Int,
        val label: String,
        val method: String,
        val disabled: Boolean = false,
        val isReverseHint: Boolean = false,
    )

    private fun detectNavigationLinks(
        cleanHtml: String,
        rawHtml: String,
        baseUri: URI?,
        currentUrl: String,
        currentChapterNum: Double?,
        learnedNextHrefPattern: String,
    ): NavDetection {
        val currentNorm = NovelIdentity.normalizeUrl(currentUrl)
        val nextCandidates = mutableListOf<CandidateLink>()
        val prevCandidates = mutableListOf<CandidateLink>()
        var nextDisabledSeen = false

        // 1. <link rel="next" href="..."> and <link rel="prev" href="...">
        for (match in LINK_TAG_REGEX.findAll(rawHtml)) {
            val attrs = parseAttributes(match.value)
            val rel = attrs["rel"].orEmpty().lowercase(Locale.ROOT)
            val href = resolveUrl(baseUri, attrs["href"].orEmpty()) ?: continue
            if (NovelIdentity.normalizeUrl(href) == currentNorm) continue
            when {
                rel.split(' ').contains("next") -> {
                    nextCandidates.add(CandidateLink(href, 110, "rel=\"next\"", "<link rel=next>"))
                }
                rel.split(' ').contains("prev") || rel.split(' ').contains("previous") -> {
                    prevCandidates.add(CandidateLink(href, 110, "rel=\"prev\"", "<link rel=prev>"))
                }
            }
        }

        // 2. Inspect every <a ...>...</a> anchor element
        val allSamePathLinks = mutableListOf<Pair<String, Double>>() // (url, chapterNum)
        for (match in ANCHOR_TAG_REGEX.findAll(cleanHtml)) {
            val attrs = parseAttributes(match.groupValues[1])
            val innerHtml = match.groupValues[2]
            val visibleText = cleanText(innerHtml)
            val ariaLabel = cleanText(attrs["aria-label"].orEmpty())
            val titleAttr = cleanText(attrs["title"].orEmpty())
            val rel = attrs["rel"].orEmpty().lowercase(Locale.ROOT)
            val id = attrs["id"].orEmpty().lowercase(Locale.ROOT)
            val className = attrs["class"].orEmpty().lowercase(Locale.ROOT)
            val dataRel = attrs["data-nav"].orEmpty().lowercase(Locale.ROOT)
            val combinedMeta = "$id $className $rel $dataRel $ariaLabel $titleAttr".lowercase(Locale.ROOT)
            val combinedLabel = "$visibleText $ariaLabel $titleAttr".trim()
            val lowerText = visibleText.lowercase(Locale.ROOT)
            val lowerLabel = combinedLabel.lowercase(Locale.ROOT)

            val rawHref = attrs["href"].orEmpty()
                .ifBlank { attrs["data-href"].orEmpty() }
                .ifBlank { attrs["data-url"].orEmpty() }

            val isDisabled = attrs.containsKey("disabled") ||
                attrs["aria-disabled"].equals("true", ignoreCase = true) ||
                className.contains("disabled") ||
                className.contains("inactive") ||
                rawHref.isBlank() ||
                rawHref.startsWith("javascript:", ignoreCase = true) ||
                rawHref == "#"

            val looksLikeNextText = NEXT_STRONG_WORDS.any { lowerLabel.contains(it) } ||
                NEXT_SHORT_WORDS.contains(lowerText) ||
                lowerText in setOf("→", "»", "›", ">", "❯")
            val looksLikeNextClass = listOf("next_chap", "next-chap", "next_page", "next-page", "btn-next", "chap-next", "nav-next", "chapter-next")
                .any { combinedMeta.contains(it) } ||
                Regex("""\bnext\b""").containsMatchIn("$id $className $rel")

            if (isDisabled) {
                if (looksLikeNextText || looksLikeNextClass) nextDisabledSeen = true
                continue
            }

            val resolved = resolveUrl(baseUri, rawHref) ?: continue
            if (!isSameOriginOrSubdomain(baseUri, resolved)) continue
            val normResolved = NovelIdentity.normalizeUrl(resolved)
            if (normResolved == currentNorm) continue

            // Skip obvious noise links
            if (NEGATIVE_LINK_WORDS.any { lowerLabel.contains(it) && !looksLikeNextText && !looksLikeNextClass }) {
                continue
            }

            val targetChapNum = NovelIdentity.extractChapterNumberDecimal(visibleText, resolved)
            if (targetChapNum != null && targetChapNum > 0.0) {
                allSamePathLinks.add(resolved to targetChapNum)
            }

            // Score NEXT
            var nextScore = 0
            val nextReasons = mutableListOf<String>()
            if (rel.split(' ').contains("next")) {
                nextScore += 100
                nextReasons.add("rel=next")
            }
            if (learnedNextHrefPattern.isNotBlank() && resolved.contains(learnedNextHrefPattern, ignoreCase = true)) {
                nextScore += 45
                nextReasons.add("learned-rule")
            }
            if (NEXT_STRONG_WORDS.any { lowerLabel.contains(it) }) {
                nextScore += 75
                nextReasons.add("text-strong")
            } else if (NEXT_SHORT_WORDS.contains(lowerText) || lowerText == "next »" || lowerText == "next >") {
                nextScore += 62
                nextReasons.add("text-short")
            } else if (lowerLabel.contains("next") && !lowerLabel.contains("previous") && !lowerLabel.contains("prev")) {
                nextScore += 35
                nextReasons.add("label-next")
            }
            if (looksLikeNextClass) {
                nextScore += 50
                nextReasons.add("class/id")
            }
            val isOlderWord = lowerLabel.contains("older chapter") || lowerLabel.contains("older post")
            if (isOlderWord) {
                nextScore += 42
                nextReasons.add("older-chronology")
            }
            if (innerHtml.contains("chevron-right", true) ||
                innerHtml.contains("arrow-right", true) ||
                innerHtml.contains("fa-angle-right", true) ||
                innerHtml.contains("fa-chevron-right", true) ||
                innerHtml.contains("bi-chevron-right", true)
            ) {
                nextScore += 44
                nextReasons.add("right-icon")
            }
            // Sequential chapter number bonus
            if (currentChapterNum != null && targetChapNum != null) {
                val diff = targetChapNum - currentChapterNum
                if (diff > 0.0 && diff <= 2.0) {
                    nextScore += 42
                    nextReasons.add("ch+1")
                } else if (diff < 0.0 && diff >= -2.0) {
                    nextScore -= 45
                }
            }
            if (nextScore >= 40) {
                nextCandidates.add(
                    CandidateLink(
                        url = resolved,
                        score = nextScore,
                        label = combinedLabel.ifBlank { "Next Chapter" }.take(40),
                        method = nextReasons.joinToString("+"),
                        isReverseHint = isOlderWord,
                    ),
                )
            }

            // Score PREV
            var prevScore = 0
            if (rel.split(' ').contains("prev") || rel.split(' ').contains("previous")) prevScore += 100
            if (PREV_STRONG_WORDS.any { lowerLabel.contains(it) }) prevScore += 75
            else if (PREV_SHORT_WORDS.contains(lowerText)) prevScore += 60
            if (listOf("prev_chap", "prev-chap", "btn-prev", "chap-prev", "nav-prev", "previous-chapter").any { combinedMeta.contains(it) }) {
                prevScore += 50
            }
            if (currentChapterNum != null && targetChapNum != null) {
                val diff = currentChapterNum - targetChapNum
                if (diff > 0.0 && diff <= 2.0) prevScore += 38
                else if (diff < 0.0 && diff >= -2.0) prevScore -= 40
            }
            if (prevScore >= 40) {
                prevCandidates.add(CandidateLink(resolved, prevScore, combinedLabel.ifBlank { "Previous" }.take(40), "prev"))
            }
        }

        // 3. Fallback: Chapter-number sequence inference from same-origin chapter links (e.g., TOC or arrow without label)
        var reverseDetected = false
        if (currentChapterNum != null && allSamePathLinks.isNotEmpty()) {
            val sequentialNext = allSamePathLinks
                .filter { (_, num) -> num > currentChapterNum && num - currentChapterNum <= 1.5 }
                .minByOrNull { it.second }
            if (sequentialNext != null) {
                nextCandidates.add(
                    CandidateLink(
                        url = sequentialNext.first,
                        score = 68,
                        label = "Chapter ${formatChapNum(sequentialNext.second)}",
                        method = "sequential-chapter-link",
                    ),
                )
            }
            val bestPrev = prevCandidates.maxByOrNull { it.score }
            val bestNext = nextCandidates.maxByOrNull { it.score }
            if (bestNext?.isReverseHint == true) reverseDetected = true
            // If a "Previous" link actually points to currentNum + 1 (reverse chronological blog), flag it and trust chapter number!
            if (bestPrev != null) {
                val prevChapNum = NovelIdentity.extractChapterNumberDecimal(bestPrev.label, bestPrev.url)
                if (prevChapNum != null && prevChapNum > currentChapterNum && prevChapNum - currentChapterNum <= 1.5) {
                    reverseDetected = true
                    if (bestNext == null || NovelIdentity.normalizeUrl(bestNext.url) != NovelIdentity.normalizeUrl(bestPrev.url)) {
                        nextCandidates.add(
                            CandidateLink(
                                url = bestPrev.url,
                                score = 72,
                                label = "Chapter ${formatChapNum(prevChapNum)}",
                                method = "reverse-chronology",
                                isReverseHint = true,
                            ),
                        )
                    }
                }
            }
        }

        // 3b. Fallback: embedded JSON / Next.js / SPA SSR next-chapter URLs (same-origin only)
        if (nextCandidates.isEmpty()) {
            val embeddedRegex = Regex(
                """"(?:next_?chapter(?:_?url)?|nextUrl|next_url|nextPageUrl)"\s*:\s*"([^"]{3,260})"""",
                RegexOption.IGNORE_CASE,
            )
            for (match in embeddedRegex.findAll(rawHtml)) {
                val rawCandidate = match.groupValues[1].replace("\\/", "/").trim()
                if (rawCandidate.isBlank() || rawCandidate.equals("null", ignoreCase = true)) continue
                val resolved = resolveUrl(baseUri, rawCandidate) ?: continue
                if (!isSameOriginOrSubdomain(baseUri, resolved)) continue
                if (NovelIdentity.normalizeUrl(resolved) == currentNorm) continue
                nextCandidates.add(
                    CandidateLink(
                        url = resolved,
                        score = 52,
                        label = "Next Chapter",
                        method = "embedded-json-next",
                    ),
                )
                break
            }
        }

        val winnerNext = nextCandidates.maxByOrNull { it.score }
        val winnerPrev = prevCandidates.filter { it.url != winnerNext?.url }.maxByOrNull { it.score }

        return NavDetection(
            nextUrl = winnerNext?.url,
            nextLabel = winnerNext?.label.orEmpty(),
            nextMethod = winnerNext?.method.orEmpty(),
            prevUrl = winnerPrev?.url,
            nextExplicitlyDisabled = winnerNext == null && nextDisabledSeen,
            isReverseChronological = reverseDetected || winnerNext?.isReverseHint == true,
        )
    }

    private fun extractMeta(html: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (match in META_TAG_REGEX.findAll(html)) {
            val attrs = parseAttributes(match.value)
            val key = (attrs["property"] ?: attrs["name"]).orEmpty().lowercase(Locale.ROOT)
            val content = cleanText(attrs["content"].orEmpty())
            if (key.isNotBlank() && content.isNotBlank()) {
                map[key] = content
            }
        }
        return map
    }

    private fun detectChapterTitle(pageTitle: String, headings: List<String>): String {
        val chapRegex = Regex("""\b(chapter|chap\.?|ch\.?|episode|ep\.?|prologue|epilogue|part)\s*[\d.]+[^\n|–—-]{0,80}""", RegexOption.IGNORE_CASE)
        headings.firstOrNull { chapRegex.containsMatchIn(it) }?.let { return it }
        chapRegex.find(pageTitle)?.value?.trim()?.let { return it }
        return headings.firstOrNull { it.length in 3..120 }.orEmpty().ifBlank { pageTitle }
    }

    private fun detectNovelTitle(
        pageTitle: String,
        chapterTitle: String,
        meta: Map<String, String>,
        headings: List<String>,
        pageUrl: String,
    ): String {
        val siteName = meta["og:site_name"].orEmpty().trim()
        val rawOg = meta["og:title"].orEmpty().trim()
        val source = rawOg.ifBlank { pageTitle }
        // Common title patterns: "Novel Title - Chapter 12 | SiteName"
        val parts = source.split(Regex("""\s*[|–—•·]\s*|\s+-\s+"""))
            .map { it.trim() }
            .filter { it.length >= 2 }
        val nonChapNonSite = parts.firstOrNull { part ->
            !part.equals(siteName, ignoreCase = true) &&
                !part.contains(Regex("""^(chapter|ch\.?|episode|ep\.?|page)\s*\d+""", RegexOption.IGNORE_CASE)) &&
                !part.equals(chapterTitle, ignoreCase = true) &&
                part.length in 2..90
        }
        if (!nonChapNonSite.isNullOrBlank()) {
            return nonChapNonSite.replace(Regex("""\s*(chapter|ch\.?|episode)\s*[\d.]+.*$""", RegexOption.IGNORE_CASE), "").trim()
                .ifBlank { nonChapNonSite }
        }
        headings.firstOrNull { !it.equals(chapterTitle, ignoreCase = true) && it.length in 3..70 && !it.contains("chapter", true) }
            ?.let { return it }
        return NovelIdentity.normalizeNovelKey("", chapterTitle.ifBlank { pageTitle }, pageUrl)
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
    }

    private fun extractChapterParagraphs(cleanHtml: String): List<String> {
        val pMatches = PARAGRAPH_TAG_REGEX.findAll(cleanHtml).toList()
        val paragraphs = mutableListOf<String>()
        val seen = HashSet<String>()

        for (match in pMatches) {
            val tag = match.groupValues[1].lowercase(Locale.ROOT)
            val attrs = match.groupValues[2].lowercase(Locale.ROOT)
            val inner = match.groupValues[3]
            // Avoid giant container divs that wrap nested <p> tags
            if (tag == "div" && (inner.contains("<p", true) || inner.contains("<div", true))) continue
            // Skip obvious comment/footer/sidebar blocks
            if (listOf("comment", "footer", "sidebar", "widget", "cookie", "advert", "related", "recommend", "navbar", "menu")
                .any { attrs.contains(it) }
            ) continue

            val splitChunks = inner.split(BR_REGEX)
            for (chunk in splitChunks) {
                val text = cleanText(chunk)
                if (text.length < 18) continue
                val lower = text.lowercase(Locale.ROOT)
                if (NOISE_LINE_PATTERNS.any { lower.contains(it) }) continue
                if (countWords(text) < 3) continue
                val key = lower.take(120)
                if (seen.add(key)) {
                    paragraphs.add(text)
                }
            }
        }
        return paragraphs
    }

    private fun parseAttributes(rawAttrs: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (match in ATTR_REGEX.findAll(rawAttrs)) {
            val name = match.groupValues[1].lowercase(Locale.ROOT)
            val value = match.groupValues[2]
                .ifEmpty { match.groupValues[3] }
                .ifEmpty { match.groupValues[4] }
            map[name] = decodeEntities(value).trim()
        }
        return map
    }

    private fun resolveUrl(baseUri: URI?, rawHref: String): String? {
        val trimmed = rawHref.trim()
        if (trimmed.isBlank()) return null
        return runCatching {
            val uri = when {
                trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> URI(trimmed)
                trimmed.startsWith("//") && baseUri != null -> URI("${baseUri.scheme}:$trimmed")
                baseUri != null -> baseUri.resolve(trimmed)
                else -> return null
            }
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
            if (scheme != "http" && scheme != "https") return null
            uri.toString().substringBefore('#')
        }.getOrNull()
    }

    private fun isSameOriginOrSubdomain(baseUri: URI?, candidateUrl: String): Boolean {
        val baseHost = baseUri?.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return true
        val candHost = runCatching { URI(candidateUrl).host?.lowercase(Locale.ROOT)?.removePrefix("www.") }.getOrNull()
            ?: return false
        return candHost == baseHost || candHost.endsWith(".$baseHost") || baseHost.endsWith(".$candHost")
    }

    private fun cleanText(html: String): String {
        val noTags = html.replace(ALL_TAGS_REGEX, " ")
        return decodeEntities(noTags).replace(MULTI_WS_REGEX, " ").trim()
    }

    private fun decodeEntities(input: String): String {
        if (!input.contains('&')) return input
        return input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&rsquo;", "’")
            .replace("&lsquo;", "‘")
            .replace("&rdquo;", "”")
            .replace("&ldquo;", "“")
            .replace("&hellip;", "…")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&raquo;", "»")
            .replace("&laquo;", "«")
            .replace("&rsaquo;", "›")
            .replace("&lsaquo;", "‹")
            .replace(Regex("""&#(\d+);""")) { m ->
                m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
            }
            .replace(Regex("""&#x([0-9a-fA-F]+);""")) { m ->
                m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
            }
    }

    private fun countWords(text: String): Int {
        if (text.isBlank()) return 0
        return text.trim().split(MULTI_WS_REGEX).count { it.isNotBlank() }
    }

    private fun sha256(text: String): String {
        if (text.isBlank()) return ""
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun formatChapNum(num: Double): String {
        return if (num % 1.0 == 0.0) num.toInt().toString()
        else String.format(Locale.US, "%.2f", num).trimEnd('0').trimEnd('.')
    }
}
