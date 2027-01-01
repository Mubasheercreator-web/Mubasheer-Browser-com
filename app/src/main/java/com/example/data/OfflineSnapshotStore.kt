package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Self-contained page/chapter snapshot captured synchronously from the WebView DOM
 * BEFORE navigation can interrupt a save operation.
 */
data class CapturedPageSnapshot(
    val jobId: String = UUID.randomUUID().toString(),
    val originalUrl: String = "",
    val pageTitle: String = "",
    val novelTitle: String = "",
    val chapterTitle: String = "",
    val chapterNumber: Int? = null,
    val contentHtml: String = "",
    val plainTextPreview: String = "",
    val wordCount: Int = 0,
    val contentHash: String = "",
    val capturedAtMillis: Long = System.currentTimeMillis(),
) {
    val displayTitle: String
        get() {
            val novel = novelTitle.trim()
            val chap = chapterTitle.trim()
            return when {
                chap.isNotBlank() && novel.isNotBlank() && !chap.contains(novel, ignoreCase = true) -> "$novel - $chap"
                chap.isNotBlank() -> chap
                pageTitle.isNotBlank() -> pageTitle.trim()
                novel.isNotBlank() -> novel
                else -> "Saved Chapter"
            }
        }

    val isReadable: Boolean
        get() = contentHtml.isNotBlank() && (wordCount >= 10 || plainTextPreview.length >= 40)
}

/**
 * Durable, crash-safe save queue storing pending chapter snapshots under `filesDir/save-queue/`
 * and rendering self-contained, zero-network `.html` files into `filesDir/saved-pages/`.
 *
 * Existing `.mht` archives remain untouched and 100% readable.
 */
class OfflineSnapshotStore(
    context: Context,
    private val savedPageRepository: SavedPageRepository,
) {
    private val queueDir: File = File(context.filesDir, QUEUE_FOLDER).apply { mkdirs() }
    private val queueMutex = Mutex()

    /**
     * Persists a captured snapshot immediately to disk via atomic temp-file rename so rapid
     * navigation or an unexpected process kill never loses the captured chapter.
     */
    suspend fun enqueueJob(snapshot: CapturedPageSnapshot): File = withContext(Dispatchers.IO) {
        if (!queueDir.exists()) queueDir.mkdirs()
        val json = JSONObject().apply {
            put("jobId", snapshot.jobId)
            put("originalUrl", snapshot.originalUrl)
            put("pageTitle", snapshot.pageTitle)
            put("novelTitle", snapshot.novelTitle)
            put("chapterTitle", snapshot.chapterTitle)
            put("chapterNumber", snapshot.chapterNumber ?: -1)
            put("contentHtml", snapshot.contentHtml)
            put("plainTextPreview", snapshot.plainTextPreview)
            put("wordCount", snapshot.wordCount)
            put("contentHash", snapshot.contentHash)
            put("capturedAtMillis", snapshot.capturedAtMillis)
        }
        val tmpFile = File(queueDir, "${snapshot.jobId}.tmp")
        val finalFile = File(queueDir, "${snapshot.jobId}.json")
        tmpFile.writeText(json.toString(), Charsets.UTF_8)
        if (!tmpFile.renameTo(finalFile)) {
            tmpFile.copyTo(finalFile, overwrite = true)
            tmpFile.delete()
        }
        finalFile
    }

    suspend fun loadPendingJobs(): List<CapturedPageSnapshot> = withContext(Dispatchers.IO) {
        if (!queueDir.exists()) return@withContext emptyList()
        queueDir.listFiles()
            ?.filter { it.isFile && it.extension == "json" }
            ?.sortedBy { it.lastModified() }
            ?.mapNotNull { file ->
                runCatching {
                    val obj = JSONObject(file.readText(Charsets.UTF_8))
                    val rawNum = obj.optInt("chapterNumber", -1)
                    CapturedPageSnapshot(
                        jobId = obj.optString("jobId", file.nameWithoutExtension),
                        originalUrl = obj.optString("originalUrl"),
                        pageTitle = obj.optString("pageTitle"),
                        novelTitle = obj.optString("novelTitle"),
                        chapterTitle = obj.optString("chapterTitle"),
                        chapterNumber = rawNum.takeIf { it > 0 },
                        contentHtml = obj.optString("contentHtml"),
                        plainTextPreview = obj.optString("plainTextPreview"),
                        wordCount = obj.optInt("wordCount", 0),
                        contentHash = obj.optString("contentHash"),
                        capturedAtMillis = obj.optLong("capturedAtMillis", file.lastModified()),
                    )
                }.getOrNull()
            }
            .orEmpty()
    }

    suspend fun removeJob(jobId: String) = withContext(Dispatchers.IO) {
        File(queueDir, "$jobId.json").delete()
        File(queueDir, "$jobId.tmp").delete()
    }

    /**
     * Commits one durable snapshot job into `filesDir/saved-pages/` as a self-contained `.html`
     * file, verifies readability on disk, indexes it atomically in Room (deduplicating safely),
     * and removes the pending queue file only after commit + verification succeed.
     */
    suspend fun commitSnapshot(snapshot: CapturedPageSnapshot): Result<SavedPageEntity> =
        queueMutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    require(snapshot.isReadable) { "Captured page did not contain enough readable content." }

                    val standaloneHtml = buildStandaloneOfflineHtml(snapshot)
                    val record = savedPageRepository.saveVerifiedHtmlSnapshot(
                        snapshot = snapshot,
                        standaloneHtml = standaloneHtml,
                    )
                    check(savedPageRepository.archiveExists(record.archiveFileName)) {
                        "Saved file could not be verified on device storage."
                    }
                    removeJob(snapshot.jobId)
                    record
                }
            }
        }

    /**
     * Renders a completely self-contained, zero-script, zero-network HTML file so every saved
     * chapter opens instantaneously in Airplane Mode without SPA hydration failures.
     */
    fun buildStandaloneOfflineHtml(snapshot: CapturedPageSnapshot): String {
        val safeTitle = escapeHtml(snapshot.displayTitle)
        val safeNovel = escapeHtml(snapshot.novelTitle.trim())
        val safeChapter = escapeHtml(snapshot.chapterTitle.trim().ifBlank { snapshot.displayTitle })
        val safeSource = escapeHtml(snapshot.originalUrl)
        val wordMeta = if (snapshot.wordCount > 0) "${snapshot.wordCount} words · Saved offline" else "Saved offline"

        return """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:;">
<title>$safeTitle</title>
<style>
  html, body {
    margin: 0;
    padding: 18px 18px 64px 18px;
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Georgia, serif;
    font-size: 18px;
    line-height: 1.72;
    word-wrap: break-word;
    overflow-wrap: break-word;
  }
  .mb-header {
    margin-bottom: 22px;
    padding-bottom: 14px;
    border-bottom: 1px solid rgba(128,128,128,0.28);
  }
  .mb-novel {
    font-size: 0.82em;
    letter-spacing: 0.04em;
    text-transform: uppercase;
    opacity: 0.72;
    margin-bottom: 6px;
  }
  .mb-chapter {
    font-size: 1.38em;
    line-height: 1.3;
    margin: 0 0 8px 0;
    font-weight: 700;
  }
  .mb-meta {
    font-size: 0.76em;
    opacity: 0.62;
  }
  .mb-content p {
    margin: 0 0 1.05em 0;
  }
  .mb-content img {
    max-width: 100%;
    height: auto;
    display: block;
    margin: 14px auto;
  }
  .mb-content blockquote {
    margin: 14px 0;
    padding-left: 14px;
    border-left: 3px solid rgba(128,128,128,0.45);
    opacity: 0.9;
  }
  .mb-footer {
    margin-top: 34px;
    padding-top: 12px;
    border-top: 1px solid rgba(128,128,128,0.22);
    font-size: 0.74em;
    opacity: 0.55;
    word-break: break-all;
  }
</style>
</head>
<body>
  <header class="mb-header">
    ${if (safeNovel.isNotBlank() && !safeChapter.contains(safeNovel, ignoreCase = true)) "<div class=\"mb-novel\">$safeNovel</div>" else ""}
    <h1 class="mb-chapter">$safeChapter</h1>
    <div class="mb-meta">$wordMeta</div>
  </header>
  <article class="mb-content">
    ${snapshot.contentHtml}
  </article>
  ${if (safeSource.isNotBlank()) "<footer class=\"mb-footer\">Source: $safeSource</footer>" else ""}
</body>
</html>"""
    }

    companion object {
        const val QUEUE_FOLDER = "save-queue"

        /**
         * Fast synchronous DOM extractor capturing clean self-contained HTML for the active
         * novel chapter or general webpage — strips ALL `<script>`, `<iframe>`, ads, comments,
         * and remote tracking nodes so saved chapters never depend on internet access.
         */
        val CAPTURE_SNAPSHOT_JS: String = """
(function() {
  try {
    var docUrl = location.href || '';
    var docTitle = (document.title || '').trim();

    function cleanText(s) {
      return (s || '').replace(/\s+/g, ' ').trim();
    }

    function hasNoiseClass(el) {
      var bad = /\b(ad|ads|advert|advertisement|sponsor|sponsored|promo|banner|recommend|related|popular|trending|sidebar|aside|comment|comments|disqus|social|share|newsletter|cookie|consent|popup|modal|toolbar|reader-bar|chapter-nav|nav-links|pager|site-header|site-footer)\b/i;
      var cls = (el.className && typeof el.className === 'string' ? el.className : '') + ' ' + (el.id || '');
      return bad.test(cls);
    }

    // 1. Identify primary readable container
    var selectors = [
      '#ssr-chapter', '#chapters-container', '.chapter-text-container',
      '#chapter-content', '.chapter-content', '#chr-content', '.chr-c', '#chapter-c',
      '.reading-content', '.chapter-body', '.novel-content', '#chapter_content',
      '.chapter-inner', '.chapter-text', '#novel_content', '.text-left',
      'article .entry-content', '.entry-content', 'article', 'main'
    ];
    var best = null;
    var bestWords = 0;

    function countWords(el) {
      if (!el) return 0;
      var clone = el.cloneNode(true);
      var noise = clone.querySelectorAll('script, style, iframe, noscript, svg, form, nav, aside, button, .ads, .ad, .comment, .comments, .recommend, .related, .sidebar, .share');
      for (var i = 0; i < noise.length; i++) {
        if (noise[i].parentNode) noise[i].parentNode.removeChild(noise[i]);
      }
      var t = cleanText(clone.innerText || clone.textContent);
      return t ? t.split(/\s+/).filter(Boolean).length : 0;
    }

    for (var s = 0; s < selectors.length; s++) {
      var el = document.querySelector(selectors[s]);
      if (el) {
        var wc = countWords(el);
        if (wc > bestWords) {
          bestWords = wc;
          best = el;
        }
      }
    }

    if (bestWords < 100) {
      var blocks = document.querySelectorAll('div, section');
      var cap = Math.min(blocks.length, 320);
      for (var b = 0; b < cap; b++) {
        var blk = blocks[b];
        if (hasNoiseClass(blk)) continue;
        var pCount = blk.querySelectorAll('p').length;
        if (pCount < 3 && (blk.innerText || '').length < 500) continue;
        var w = countWords(blk);
        if (w > bestWords && w < 40000) {
          bestWords = w;
          best = blk;
        }
      }
    }

    if (!best) {
      best = document.body;
      bestWords = countWords(best);
    }

    // 2. Sanitize cloned HTML into clean offline-safe markup
    var clone = best.cloneNode(true);
    var stripSel = 'script, style, iframe, object, embed, noscript, form, input, button, select, textarea, link, meta, nav, aside, footer, .ads, .ad, .advert, .advertisement, .sponsor, .comment, .comments, .disqus, .recommend, .related, .sidebar, .share, .social, .cookie, .newsletter, .popup, .modal, [style*="position: fixed"], [style*="position:fixed"]';
    var badNodes = clone.querySelectorAll(stripSel);
    for (var k = 0; k < badNodes.length; k++) {
      if (badNodes[k].parentNode) badNodes[k].parentNode.removeChild(badNodes[k]);
    }
    // Strip inline event handlers and remote image URLs that would fail offline
    var allNodes = clone.querySelectorAll('*');
    for (var n = 0; n < allNodes.length; n++) {
      var node = allNodes[n];
      var attrs = Array.prototype.slice.call(node.attributes || []);
      for (var a = 0; a < attrs.length; a++) {
        var name = attrs[a].name.toLowerCase();
        if (name.indexOf('on') === 0 || name === 'style' || name === 'class' || name === 'id' || name === 'srcset') {
          node.removeAttribute(attrs[a].name);
        }
      }
      if (node.tagName.toLowerCase() === 'img') {
        var src = (node.getAttribute('src') || '').trim();
        if (src.indexOf('data:') !== 0) {
          if (node.parentNode) node.parentNode.removeChild(node);
        }
      }
      if (node.tagName.toLowerCase() === 'a') {
        node.removeAttribute('href');
      }
    }

    var contentHtml = (clone.innerHTML || '').trim();
    var plainText = cleanText(clone.innerText || clone.textContent);
    if (!contentHtml && plainText) {
      contentHtml = plainText.split(/\n+/).map(function(line) { return '<p>' + line + '</p>'; }).join('\n');
    }
    // Ensure paragraph structure exists if the site uses raw <br> or loose text
    if (contentHtml && contentHtml.indexOf('<p') === -1 && plainText.length > 80) {
      var rawLines = (clone.innerText || clone.textContent || '').split(/\n+/);
      var built = [];
      for (var r = 0; r < rawLines.length; r++) {
        var ln = cleanText(rawLines[r]);
        if (ln) {
          built.push('<p>' + ln.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;') + '</p>');
        }
      }
      if (built.length > 0) contentHtml = built.join('\n');
    }

    // 3. Extract novel & chapter title
    var novelTitle = '';
    var novelSelectors = [
      '.novel-title', '#novel-title', '.book-title', '.series-title', '.story-title',
      'a.truyen-title', '.breadcrumb li:nth-last-child(2) a', '[itemprop="partOfSeries"]'
    ];
    for (var ns = 0; ns < novelSelectors.length; ns++) {
      var nel = document.querySelector(novelSelectors[ns]);
      if (nel) {
        var nv = cleanText(nel.innerText || nel.textContent);
        if (nv && nv.length >= 2 && nv.length <= 120 && !/^(home|chapters?|novels?|index)$/i.test(nv)) {
          novelTitle = nv;
          break;
        }
      }
    }
    // Support csnovels-style "Novel Name / Chapter - 155" header breadcrumbs
    if (!novelTitle) {
      var slashEls = document.querySelectorAll('header a, header span, header div, .breadcrumb, nav a');
      for (var sl = 0; sl < Math.min(slashEls.length, 40); sl++) {
        var st = cleanText(slashEls[sl].innerText || slashEls[sl].textContent);
        var sm = st.match(/^(.{2,90}?)\s*\/\s*(?:chapter|chap|ch)\b/i);
        if (sm && sm[1]) {
          novelTitle = cleanText(sm[1]);
          break;
        }
      }
    }

    var chapterTitle = '';
    var chapSelectors = ['.chapter-title', '#chapter-title', '.chr-title', 'h1.entry-title', 'h1.title', 'article h1', 'main h1', 'h1', 'h2'];
    for (var cs = 0; cs < chapSelectors.length; cs++) {
      var cel = document.querySelector(chapSelectors[cs]);
      if (cel) {
        var cv = cleanText(cel.innerText || cel.textContent);
        if (cv && cv.length >= 2 && cv.length <= 180) {
          chapterTitle = cv;
          break;
        }
      }
    }

    var finalWords = plainText ? plainText.split(/\s+/).filter(Boolean).length : bestWords;
    return JSON.stringify({
      url: docUrl,
      pageTitle: docTitle,
      novelTitle: novelTitle,
      chapterTitle: chapterTitle,
      wordCount: finalWords,
      plainTextPreview: plainText.slice(0, 600),
      contentHtml: contentHtml
    });
  } catch (err) {
    return JSON.stringify({ error: String(err) });
  }
})();
"""

        fun parseCapturedSnapshot(
            rawJsResult: String?,
            fallbackUrl: String = "",
            fallbackTitle: String = "",
            overrideNovelTitle: String = "",
            overrideChapterTitle: String = "",
        ): CapturedPageSnapshot? {
            val unwrapped = unwrapJsString(rawJsResult)
            if (unwrapped.isBlank()) return null
            return runCatching {
                val obj = JSONObject(unwrapped)
                if (obj.has("error")) return@runCatching null
                val url = obj.optString("url").ifBlank { fallbackUrl }.trim()
                val pageTitle = obj.optString("pageTitle").ifBlank { fallbackTitle }.trim()
                val rawNovel = overrideNovelTitle.ifBlank { obj.optString("novelTitle") }.trim()
                val chapterTitle = overrideChapterTitle.ifBlank { obj.optString("chapterTitle") }.trim()
                val novelTitle = NovelIdentity.extractNovelName(rawNovel, chapterTitle.ifBlank { pageTitle }, url)
                val chapterNumber = NovelIdentity.extractChapterNumber(chapterTitle.ifBlank { pageTitle }, url)
                val preview = obj.optString("plainTextPreview").trim()
                val wordCount = obj.optInt("wordCount", 0).coerceAtLeast(0)
                val html = obj.optString("contentHtml").trim()
                val contentHash = if (wordCount >= 40 && preview.isNotBlank()) {
                    computeHash(preview)
                } else {
                    ""
                }

                CapturedPageSnapshot(
                    originalUrl = url,
                    pageTitle = pageTitle,
                    novelTitle = novelTitle,
                    chapterTitle = chapterTitle,
                    chapterNumber = chapterNumber,
                    contentHtml = html,
                    plainTextPreview = preview,
                    wordCount = wordCount,
                    contentHash = contentHash,
                    capturedAtMillis = System.currentTimeMillis(),
                )
            }.getOrNull()
        }

        private fun unwrapJsString(raw: String?): String {
            if (raw.isNullOrBlank() || raw == "null") return ""
            val trimmed = raw.trim()
            if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
                return runCatching {
                    JSONObject("{\"v\":$trimmed}").optString("v")
                }.getOrDefault(trimmed.removeSurrounding("\""))
            }
            return trimmed
        }

        fun computeHash(text: String): String {
            val normalized = text.lowercase(Locale.US).replace(Regex("""\s+"""), " ").trim().take(500)
            val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
            return digest.take(12).joinToString("") { "%02x".format(it) }
        }

        private fun escapeHtml(raw: String): String {
            return raw
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
        }
    }
}
