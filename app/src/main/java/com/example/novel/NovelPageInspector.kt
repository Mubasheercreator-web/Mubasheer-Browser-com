package com.example.novel

import com.example.data.NovelIdentity
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

/**
 * Multi-strategy on-device DOM inspector for detecting novel chapters, extracting
 * novel titles/chapter numbers/content fingerprints, spotting login/paywall/CAPTCHA gates,
 * and locating genuine Previous/Next chapter controls across both classic multi-page sites
 * and SPA icon-arrow reader bars (such as csnovels.com).
 *
 * Strictly read-only `WebView.evaluateJavascript` calls — zero `addJavascriptInterface`
 * and zero external LLM/network calls.
 */
object NovelPageInspector {

    val INSPECT_PAGE_JS: String = """
(function() {
  try {
    var docUrl = location.href || '';
    var docTitle = (document.title || '').trim();
    var host = (location.hostname || '').replace(/^www\.|^m\./i, '').toLowerCase();
    var vw = window.innerWidth || document.documentElement.clientWidth || 360;
    var vh = window.innerHeight || document.documentElement.clientHeight || 640;

    function clean(s) {
      return (s || '').replace(/\s+/g, ' ').trim();
    }

    function isVisible(el) {
      if (!el || el.nodeType !== 1) return false;
      var style = window.getComputedStyle(el);
      if (!style || style.display === 'none' || style.visibility === 'hidden' || parseFloat(style.opacity || '1') === 0) {
        return false;
      }
      var rect = el.getBoundingClientRect();
      return rect.width > 0 && rect.height > 0;
    }

    function normalizeHost(h) {
      return (h || '').replace(/^www\.|^m\./i, '').toLowerCase();
    }

    function buildSelector(el) {
      if (!el || el.nodeType !== 1) return '';
      if (el.id && /^[A-Za-z_][A-Za-z0-9_-]*$/.test(el.id)) {
        return '#' + el.id;
      }
      var path = [];
      var cur = el;
      var depth = 0;
      while (cur && cur.nodeType === 1 && cur.tagName.toLowerCase() !== 'body' && depth < 7) {
        var tag = cur.tagName.toLowerCase();
        var sel = tag;
        if (cur.id && /^[A-Za-z_][A-Za-z0-9_-]*$/.test(cur.id)) {
          sel = '#' + cur.id;
          path.unshift(sel);
          break;
        }
        var parent = cur.parentElement;
        if (parent) {
          var siblings = Array.prototype.filter.call(parent.children, function(c) { return c.tagName === cur.tagName; });
          if (siblings.length > 1) {
            var idx = siblings.indexOf(cur) + 1;
            sel += ':nth-of-type(' + idx + ')';
          }
        }
        path.unshift(sel);
        cur = parent;
        depth++;
      }
      return path.join(' > ');
    }

    function attrBlob(el) {
      if (!el) return '';
      var cls = (el.className && typeof el.className === 'string') ? el.className : (el.getAttribute('class') || '');
      return clean([
        el.id || '',
        cls,
        el.getAttribute('aria-label') || '',
        el.getAttribute('title') || '',
        el.getAttribute('data-action') || '',
        el.getAttribute('data-testid') || '',
        el.getAttribute('data-icon') || '',
        el.getAttribute('name') || ''
      ].join(' ')).toLowerCase();
    }

    function isReaderControlNode(el) {
      if (!el || el.nodeType !== 1) return false;
      var id = (el.id || '').toLowerCase();
      var cls = (el.className && typeof el.className === 'string') ? el.className.toLowerCase() : '';
      var oc = (el.getAttribute('onclick') || '').toLowerCase();
      if (id === 'setting-popup' || id === 'next-chap-button' || id === 'prvious-chap-button' ||
          id === 'prev-chap-button' || id === 'read-chapter-list' || id === 'chapter-list') {
        return true;
      }
      if (/(popup-setting-btn|popup-table-btn|reader-bar|chapter-nav|chapter-list)/i.test(cls)) {
        return true;
      }
      if (/(readnextchapter|previousch|nextchapter|prevchapter)/i.test(oc)) {
        return true;
      }
      return false;
    }

    function isAdOrNoiseContainer(el) {
      if (isReaderControlNode(el)) return false;
      var badRe = /\b(ad|ads|advert|advertisement|adsbygoogle|sponsor|sponsored|promo|promotion|banner|recommend|recommended|related|popular|trending|widget|sidebar|aside|comment|comments|disqus|social|share|newsletter|cookie|consent|popup|modal|dropdown|author-bio|login|register|signup)\b/i;
      var cur = el;
      var steps = 0;
      while (cur && cur.nodeType === 1 && steps < 6) {
        var tag = cur.tagName.toLowerCase();
        if (tag === 'aside') return true;
        // CRITICAL: Never blacklist CSNovels' `#setting-popup` reader bar wrapper or chapter list!
        if (isReaderControlNode(cur)) return false;
        var clsId = ((cur.className && typeof cur.className === 'string') ? cur.className : '') + ' ' + (cur.id || '');
        if (badRe.test(clsId) && !/(chapter|chap|chr|novel|reading|reader|pager|post-nav|nav-links|toolbar|setting-popup)/i.test(clsId)) {
          return true;
        }
        cur = cur.parentElement;
        steps++;
      }
      return false;
    }

    // Detects SVG/icon/glyph directional hints (right = +1, left = -1, unknown = 0)
    function detectArrowDirection(el) {
      if (!el || el.nodeType !== 1) return 0;
      var rawText = clean(el.innerText || el.textContent || '');
      if (/^[›»→>❯⟩▸▶]$/.test(rawText) || /^(&gt;|>)$/.test(rawText)) return 1;
      if (/^[‹«←<❮⟨◂◀]$/.test(rawText) || /^(&lt;|<)$/.test(rawText)) return -1;

      var blob = attrBlob(el);
      var innerHtml = '';
      try {
        innerHtml = (el.innerHTML || '').slice(0, 1500).toLowerCase();
      } catch (e) {}
      var combined = blob + ' ' + innerHtml;

      var rightIconRe = /(chevron[_-]?right|angle[_-]?right|arrow[_-]?right|caret[_-]?right|navigate[_-]?next|skip[_-]?next|arrow[_-]?forward|icon[_-]?right|icon[_-]?next|next[_-]?icon|arrow[_-]?r\b|lucide-chevron-right|fa-chevron-right|fa-angle-right|fa-arrow-right|fa-caret-right|bi-chevron-right|bi-arrow-right|mdi-chevron-right|swiper-button-next|keyboard_arrow_right|east\b|right-arrow|next-arrow|chapter-next|btn-next|next-chap)/i;
      var leftIconRe = /(chevron[_-]?left|angle[_-]?left|arrow[_-]?left|caret[_-]?left|navigate[_-]?before|skip[_-]?previous|arrow[_-]?back|icon[_-]?left|icon[_-]?prev|prev[_-]?icon|arrow[_-]?l\b|lucide-chevron-left|fa-chevron-left|fa-angle-left|fa-arrow-left|fa-caret-left|bi-chevron-left|bi-arrow-left|mdi-chevron-left|swiper-button-prev|keyboard_arrow_left|west\b|left-arrow|prev-arrow|chapter-prev|btn-prev|prev-chap)/i;

      if (rightIconRe.test(combined) && !leftIconRe.test(combined)) return 1;
      if (leftIconRe.test(combined) && !rightIconRe.test(combined)) return -1;

      // Helper to determine direction from a list of absolute [x, y] points
      function chevronDirFromAbsXs(xs) {
        if (xs.length < 3) return 0;
        var minX = xs[0], maxX = xs[0];
        for (var xi = 1; xi < xs.length; xi++) {
          if (xs[xi] < minX) minX = xs[xi];
          if (xs[xi] > maxX) maxX = xs[xi];
        }
        var span = maxX - minX;
        if (span < 0.5) return 0;
        // Count points near left edge vs right edge, plus midpoint tip for 3-point polylines
        var mid = (minX + maxX) / 2;
        var tipLeft = 0, tipRight = 0;
        for (var k = 0; k < xs.length; k++) {
          if (xs[k] > maxX - span * 0.15) tipRight++;
          if (xs[k] < minX + span * 0.15) tipLeft++;
        }
        if (xs.length <= 5) {
          var x0 = xs[0], x1 = xs[1], x2 = xs[2];
          if (x1 > x0 + span * 0.25 && x1 > x2 + span * 0.25) return 1;
          if (x1 < x0 - span * 0.25 && x1 < x2 - span * 0.25) return -1;
        }
        // Solid chevron polygons often have 2 points at the open end and 1 tip at the arrow end
        if (tipLeft >= 2 && tipRight === 1) return 1;
        if (tipRight >= 2 && tipLeft === 1) return -1;
        return 0;
      }

      // Check ALL SVGs inside el (supports polyline, polygon, and relative m/l/h/v path commands!)
      var svgs = el.tagName.toLowerCase() === 'svg' ? [el] : Array.prototype.slice.call(el.querySelectorAll('svg'));
      for (var si = 0; si < svgs.length; si++) {
        var svg = svgs[si];
        var titleNode = svg.querySelector('title');
        if (titleNode) {
          var t = clean(titleNode.textContent).toLowerCase();
          if (/\b(next|right|forward)\b/.test(t)) return 1;
          if (/\b(prev|previous|left|back)\b/.test(t)) return -1;
        }
        var shapes = svg.querySelectorAll('polyline, polygon');
        for (var sh = 0; sh < shapes.length; sh++) {
          var pts = (shapes[sh].getAttribute('points') || '').trim().split(/[\s,]+/).map(parseFloat).filter(function(n) { return !isNaN(n); });
          var pXs = [];
          for (var pi = 0; pi < pts.length; pi += 2) pXs.push(pts[pi]);
          var pDir = chevronDirFromAbsXs(pXs);
          if (pDir !== 0) return pDir;
        }
        var paths = svg.querySelectorAll('path');
        for (var pa = 0; pa < paths.length; pa++) {
          var d = (paths[pa].getAttribute('d') || '').trim();
          // Tokenize SVG path commands and accurately accumulate relative (l/m/h/v) vs absolute (L/M/H/V) x coords
          var tokens = d.match(/[a-zA-Z]|-?\d*\.?\d+(?:e[-+]?\d+)?/g) || [];
          var cmd = '';
          var curX = 0, curY = 0;
          var absXs = [];
          var ti = 0;
          while (ti < tokens.length && absXs.length < 16) {
            var tok = tokens[ti];
            if (/^[a-zA-Z]$/.test(tok)) {
              cmd = tok;
              ti++;
              continue;
            }
            var n1 = parseFloat(tok);
            if (isNaN(n1)) { ti++; continue; }
            if (cmd === 'M' || cmd === 'L') {
              var n2 = parseFloat(tokens[ti + 1]);
              if (!isNaN(n2)) { curX = n1; curY = n2; absXs.push(curX); ti += 2; continue; }
            } else if (cmd === 'm' || cmd === 'l') {
              var r2 = parseFloat(tokens[ti + 1]);
              if (!isNaN(r2)) { curX += n1; curY += r2; absXs.push(curX); ti += 2; continue; }
            } else if (cmd === 'H') {
              curX = n1; absXs.push(curX); ti += 1; continue;
            } else if (cmd === 'h') {
              curX += n1; absXs.push(curX); ti += 1; continue;
            } else if (cmd === 'V') {
              curY = n1; ti += 1; continue;
            } else if (cmd === 'v') {
              curY += n1; ti += 1; continue;
            } else if (cmd === 'Z' || cmd === 'z') {
              ti += 1; continue;
            }
            ti += 1;
          }
          var dDir = chevronDirFromAbsXs(absXs);
          if (dDir !== 0) return dDir;
        }
      }

      // Check CSS border-based rotated chevron inside element (common Tailwind/pure-CSS arrow)
      var checkStyle = window.getComputedStyle(el);
      if (checkStyle && /rotate\(/.test(checkStyle.transform || '')) {
        if (/border-right/i.test(el.getAttribute('style') || '') && /border-top/i.test(el.getAttribute('style') || '')) {
          return 1;
        }
      }
      return 0;
    }

    // Collects all elements including inside open Shadow DOMs
    function collectAllElements(root, selector, out) {
      if (!root || !root.querySelectorAll) return out;
      var matched = root.querySelectorAll(selector);
      for (var mi = 0; mi < matched.length; mi++) out.push(matched[mi]);
      var hosts = root.querySelectorAll('*');
      for (var hi = 0; hi < hosts.length; hi++) {
        if (hosts[hi].shadowRoot) {
          collectAllElements(hosts[hi].shadowRoot, selector, out);
        }
      }
      return out;
    }

    // 1. Find primary chapter content container
    var preferredSelectors = [
      '#ssr-chapter', '#chapters-container', '.chapter-text-container',
      '#chapter-content', '.chapter-content', '#chr-content', '.chr-c', '#chapter-c',
      '.reading-content', '.chapter-body', '.novel-content', '#chapter_content',
      '.chapter-inner', '.entry-content', '.text-left', '.chapter-text', '#novel_content',
      'article .content', 'article', 'main'
    ];
    var bestContainer = null;
    var bestText = '';
    var bestWords = 0;
    var bestParagraphs = 0;

    function measureText(el) {
      if (!el) return { text: '', words: 0, paragraphs: 0 };
      var pEls = el.querySelectorAll('p');
      var txt = '';
      var pCount = 0;
      if (pEls && pEls.length >= 3) {
        var chunks = [];
        for (var i = 0; i < pEls.length; i++) {
          var p = pEls[i];
          if (isAdOrNoiseContainer(p)) continue;
          var pt = clean(p.innerText || p.textContent);
          if (pt.length > 12) {
            chunks.push(pt);
            pCount++;
          }
        }
        txt = chunks.join(' ');
      }
      if (txt.length < 250) {
        var clone = el.cloneNode(true);
        var noise = clone.querySelectorAll('script, style, nav, aside, header, footer, form, iframe, .ads, .ad, .comment, .comments, .recommend, .related, .sidebar');
        for (var j = 0; j < noise.length; j++) {
          if (noise[j].parentNode) noise[j].parentNode.removeChild(noise[j]);
        }
        txt = clean(clone.innerText || clone.textContent);
        pCount = Math.max(pCount, (el.querySelectorAll('br').length / 2) | 0);
      }
      var words = txt ? txt.split(/\s+/).filter(Boolean).length : 0;
      return { text: txt, words: words, paragraphs: pCount };
    }

    for (var s = 0; s < preferredSelectors.length; s++) {
      var found = document.querySelector(preferredSelectors[s]);
      if (found) {
        var m = measureText(found);
        if (m.words > bestWords) {
          bestWords = m.words;
          bestText = m.text;
          bestParagraphs = m.paragraphs;
          bestContainer = found;
        }
      }
    }

    if (bestWords < 120) {
      var divs = document.querySelectorAll('div, section');
      var limit = Math.min(divs.length, 380);
      for (var d = 0; d < limit; d++) {
        var dv = divs[d];
        if (isAdOrNoiseContainer(dv)) continue;
        var pLen = dv.querySelectorAll('p').length;
        if (pLen < 3 && (dv.innerText || '').length < 600) continue;
        var dm = measureText(dv);
        if (dm.words > bestWords && dm.words < 35000) {
          bestWords = dm.words;
          bestText = dm.text;
          bestParagraphs = dm.paragraphs;
          bestContainer = dv;
        }
      }
    }

    // 2. Detect novel title (including csnovels-style "Novel Name / Chapter - 155" header)
    var novelTitle = '';
    var novelSelectors = [
      '.novel-title', '#novel-title', '.book-title', '.series-title', '.story-title',
      'a.truyen-title', '.breadcrumb li:nth-last-child(2) a', 'nav[aria-label*="breadcrumb" i] a:last-of-type',
      '[itemprop="partOfSeries"]', 'meta[property="og:site_name"]'
    ];
    for (var ns = 0; ns < novelSelectors.length; ns++) {
      var nel = document.querySelector(novelSelectors[ns]);
      if (!nel) continue;
      var val = nel.tagName.toLowerCase() === 'meta' ? clean(nel.getAttribute('content')) : clean(nel.innerText || nel.textContent);
      if (val && val.length >= 2 && val.length <= 140 && !/^(home|chapters?|novels?|index|read|cs novels)$/i.test(val)) {
        novelTitle = val;
        break;
      }
    }
    if (!novelTitle) {
      var headerNodes = document.querySelectorAll('header a, header span, header div, .breadcrumb, nav a');
      for (var hn = 0; hn < Math.min(headerNodes.length, 45); hn++) {
        var ht = clean(headerNodes[hn].innerText || headerNodes[hn].textContent);
        var hm = ht.match(/^(.{2,95}?)\s*\/\s*(?:chapter|chap|ch)\b/i);
        if (hm && hm[1]) {
          novelTitle = clean(hm[1]);
          break;
        }
      }
    }

    var chapterTitle = '';
    var chapSelectors = [
      '.chapter-title', '#chapter-title', '.chr-title', '.chr-text',
      'h1.entry-title', 'h1.title', 'article h1', 'main h1', 'h1', 'h2.chapter-title'
    ];
    for (var cs = 0; cs < chapSelectors.length; cs++) {
      var cel = document.querySelector(chapSelectors[cs]);
      if (!cel) continue;
      var cval = clean(cel.innerText || cel.textContent);
      if (cval && cval.length >= 2 && cval.length <= 180) {
        chapterTitle = cval;
        break;
      }
    }

    function parseChapterNum(str) {
      if (!str) return null;
      var m = str.match(/\b(?:chapter|chap|ch|episode|ep)\.?\s*[-:#]?\s*(\d{1,6})\b/i);
      if (m) return parseInt(m[1], 10);
      var urlM = str.match(/\/(?:chapter|chap|ch|ep)[-_\/]?(\d{1,6})(?:[\/?#.\-]|$)/i);
      if (urlM) return parseInt(urlM[1], 10);
      var tailM = str.match(/\/(\d{1,6})(?:[\/?#]|$)/);
      if (tailM) return parseInt(tailM[1], 10);
      return null;
    }
    var chapterNumber = parseChapterNum(chapterTitle) || parseChapterNum(docUrl) || parseChapterNum(docTitle);

    // 3. Detect Login / Paywall / CAPTCHA / Bot block pages
    var bodySnippet = clean((document.body && document.body.innerText) || '').slice(0, 2600).toLowerCase();
    var titleLower = docTitle.toLowerCase();
    var hasPasswordField = false;
    var pwInputs = document.querySelectorAll('input[type="password"]');
    for (var pw = 0; pw < pwInputs.length; pw++) {
      if (isVisible(pwInputs[pw])) { hasPasswordField = true; break; }
    }
    var hasChallengeNode = !!document.querySelector('#cf-challenge-running, #challenge-form, .cf-turnstile, .g-recaptcha, .h-captcha');
    var blocked = false;
    var blockReason = '';

    if (hasChallengeNode || /just a moment|checking your browser|attention required|verify you are human|security check/i.test(titleLower) ||
        (bestWords < 180 && /verify you are human|checking your browser|complete the captcha|cloudflare ray id/i.test(bodySnippet))) {
      blocked = true;
      blockReason = 'Security check or CAPTCHA detected. Complete it manually, then tap Resume.';
    } else if (bestWords < 180 && (hasPasswordField || /sign in to continue|please log in|login required|log in to read/i.test(bodySnippet))) {
      blocked = true;
      blockReason = 'Website login required. Sign in manually, then tap Resume.';
    } else if (bestWords < 180 && /unlock this chapter|premium chapter|purchase chapter|subscribe to read|members only|paywall|coins to unlock|wait or pay/i.test(bodySnippet)) {
      blocked = true;
      blockReason = 'Locked or paywalled chapter detected. Automation paused to respect access controls.';
    }

    var isLikelyLastChapter = /\b(no next chapter|end of novel|this is the latest chapter|last available chapter|completed novel)\b/i.test(bodySnippet);

    // 3b. Strategy 0: Structured Four-Control Reader Bar Inspector (e.g., CSNovels < | Gear | Menu | >)
    // Explicitly classifies all 4 controls so Settings & Chapter List are never confused with Next/Previous.
    var bestNext = null;
    var bestPrev = null;
    var detectedSettings = null;
    var detectedChapterList = null;
    var chapterListNextUrl = '';
    var chapterListPrevUrl = '';
    var readerBarSource = '';

    function buildControlObj(label, absHref, selector, score, isDisabled, method, role, jsHandler, elRef) {
      var tp = rectTapPercents(elRef);
      return {
        text: label || '',
        href: absHref || '',
        selector: selector || '',
        score: score || 0,
        isDisabled: !!isDisabled,
        method: method || '',
        role: role || '',
        jsHandler: jsHandler || '',
        tapX: tp.tx,
        tapY: tp.ty
      };
    }

    function sameHostUrl(rawHref) {
      if (!rawHref) return '';
      var abs = '';
      try { abs = new URL(rawHref, docUrl).href; } catch (e) { return ''; }
      if (/^javascript:|^mailto:|^tel:/i.test(abs)) return '';
      try {
        var lh = normalizeHost(new URL(abs).hostname);
        if (host && lh && lh !== host) return '';
      } catch (e) { return ''; }
      return abs;
    }

    // Collect documents to inspect (main doc + any same-origin iframes safely)
    var docsToScan = [document];
    try {
      var frames = document.querySelectorAll('iframe');
      for (var fi = 0; fi < Math.min(frames.length, 6); fi++) {
        try {
          if (frames[fi].contentDocument && frames[fi].contentDocument.body) {
            docsToScan.push(frames[fi].contentDocument);
          }
        } catch (ce) {}
      }
    } catch (fe) {}

    // Helper: inspect chapter list DOM links (works even when the drawer/popup is closed/hidden!)
    function scanChapterListLinks(targetDoc) {
      if (chapterNumber == null) return;
      var listSelectors = [
        '#read-chapter-list a[href]', '#chapter-list a[href]', '.chapter-list a[href]',
        'ul[id*="chapter" i] a[href]', 'div[class*="chapter-list" i] a[href]',
        'ul[class*="chapter" i] a[href]'
      ];
      for (var ls = 0; ls < listSelectors.length; ls++) {
        var links = targetDoc.querySelectorAll(listSelectors[ls]);
        if (!links || links.length === 0) continue;
        for (var li = 0; li < links.length; li++) {
          var a = links[li];
          var href = sameHostUrl(a.getAttribute('href') || '');
          if (!href || href.charAt(href.length - 1) === '#') continue;
          var txt = clean(a.innerText || a.textContent);
          var n = parseChapterNum(href) || parseChapterNum(txt);
          if (n === chapterNumber + 1 && !chapterListNextUrl) {
            chapterListNextUrl = href;
          }
          if (chapterNumber > 1 && n === chapterNumber - 1 && !chapterListPrevUrl) {
            chapterListPrevUrl = href;
          }
          if (chapterListNextUrl && (chapterNumber <= 1 || chapterListPrevUrl)) return;
        }
        if (chapterListNextUrl || chapterListPrevUrl) return;
      }
    }

    // 4. Strategy 0a: Detect CSNovels & structured JS reader bars across main doc and same-origin iframes
    for (var di = 0; di < docsToScan.length; di++) {
      var dObj = docsToScan[di];
      scanChapterListLinks(dObj);

      var jsNextBtn = dObj.querySelector('#next-chap-button, [onclick*="readNextChapter" i]');
      var jsPrevBtn = dObj.querySelector('#prvious-chap-button, #prev-chap-button, [onclick*="previousCh" i]');
      var csSettingBtn = dObj.querySelector('.popup-setting-btn');
      var csListBtn = dObj.querySelector('.popup-table-btn');

      if (csSettingBtn && !detectedSettings) {
        detectedSettings = buildControlObj(
          clean(csSettingBtn.getAttribute('aria-label') || csSettingBtn.getAttribute('title')) || 'Settings (gear)',
          '',
          buildSelector(csSettingBtn),
          90,
          false,
          'Reader bar gear icon',
          'settings',
          '',
          csSettingBtn
        );
      }
      if (csListBtn && !detectedChapterList) {
        detectedChapterList = buildControlObj(
          clean(csListBtn.getAttribute('aria-label') || csListBtn.getAttribute('title')) || 'Chapter List (menu)',
          '',
          buildSelector(csListBtn),
          90,
          false,
          'Reader bar chapter list icon',
          'chapter_list',
          '',
          csListBtn
        );
      }

      if (jsNextBtn) {
        // Prefer the visible mobile/fixed bar arrow (`onclick="readNextChapter()"`) if visible, else `#next-chap-button`
        var allJsNext = dObj.querySelectorAll('#next-chap-button, [onclick*="readNextChapter" i]');
        var chosenNext = null;
        var nextBtnDisabled = false;
        var refNextBtn = dObj.getElementById ? dObj.getElementById('next-chap-button') : null;
        if (refNextBtn) {
          nextBtnDisabled = !!refNextBtn.disabled || refNextBtn.getAttribute('aria-disabled') === 'true' ||
            /\b(disabled|cursor-not-allowed)\b/i.test(attrBlob(refNextBtn));
        }
        for (var nj = 0; nj < allJsNext.length; nj++) {
          var cand = allJsNext[nj];
          var candOc = (cand.getAttribute('onclick') || '');
          if (isVisible(cand)) {
            chosenNext = cand;
            // Prefer the compact arrow icon in the fixed bar when visible
            if (/angle-right|arrow-right|chevron-right/i.test(cand.innerHTML || '') || cand.tagName.toLowerCase() === 'div') {
              break;
            }
          } else if (!chosenNext) {
            chosenNext = cand;
          }
        }
        if (chosenNext) {
          var nHref = chosenNext.tagName.toLowerCase() === 'a' ? sameHostUrl(chosenNext.getAttribute('href') || '') : chapterListNextUrl;
          var nDis = nextBtnDisabled || !!chosenNext.disabled || chosenNext.getAttribute('aria-disabled') === 'true';
          var nMethod = /angle-right/i.test(chosenNext.innerHTML || '') ? 'Reader bar right arrow (›)' : 'Reader Next button (readNextChapter)';
          bestNext = buildControlObj(
            clean(chosenNext.getAttribute('aria-label') || chosenNext.innerText) || 'Next Chapter (›)',
            nHref || '',
            buildSelector(chosenNext),
            98,
            nDis,
            nMethod,
            'next',
            'readNextChapter',
            chosenNext
          );
          readerBarSource = di === 0 ? '4-control reader bar' : 'iframe reader bar';
        }
      }

      if (jsPrevBtn) {
        var allJsPrev = dObj.querySelectorAll('#prvious-chap-button, #prev-chap-button, [onclick*="previousCh" i]');
        var chosenPrev = null;
        var prevBtnDisabled = false;
        var refPrevBtn = dObj.getElementById ? (dObj.getElementById('prvious-chap-button') || dObj.getElementById('prev-chap-button')) : null;
        if (refPrevBtn) {
          prevBtnDisabled = !!refPrevBtn.disabled || refPrevBtn.getAttribute('aria-disabled') === 'true' ||
            /\b(disabled|cursor-not-allowed)\b/i.test(attrBlob(refPrevBtn));
        }
        for (var pj = 0; pj < allJsPrev.length; pj++) {
          var pcand = allJsPrev[pj];
          if (isVisible(pcand)) {
            chosenPrev = pcand;
            if (/angle-left|arrow-left|chevron-left/i.test(pcand.innerHTML || '') || pcand.tagName.toLowerCase() === 'div') {
              break;
            }
          } else if (!chosenPrev) {
            chosenPrev = pcand;
          }
        }
        if (chosenPrev) {
          var pHref = chosenPrev.tagName.toLowerCase() === 'a' ? sameHostUrl(chosenPrev.getAttribute('href') || '') : chapterListPrevUrl;
          var pDis = prevBtnDisabled || !!chosenPrev.disabled || chosenPrev.getAttribute('aria-disabled') === 'true';
          var pMethod = /angle-left/i.test(chosenPrev.innerHTML || '') ? 'Reader bar left arrow (‹)' : 'Reader Previous button (previousCh)';
          bestPrev = buildControlObj(
            clean(chosenPrev.getAttribute('aria-label') || chosenPrev.innerText) || 'Previous Chapter (‹)',
            pHref || '',
            buildSelector(chosenPrev),
            98,
            pDis,
            pMethod,
            'prev',
            'previousCh',
            chosenPrev
          );
        }
      }
    }

    // Also classify generic gear / menu icons inside the fixed bar if CSNovels classes aren't present
    if (typeof bestNext === 'object' && bestNext && (!detectedSettings || !detectedChapterList)) {
      // Leave detectedSettings/detectedChapterList for Strategy B when scanning a generic bar
    }

    // 4b. Strategy A: Semantic / text / rel / class / icon-arrow scoring (runs when Strategy 0 didn't already find a 98+ match)
    var candidates = (!bestNext || bestNext.score < 90)
      ? document.querySelectorAll('a[href], button, [role="button"], [role="link"], [onclick], [data-href], [data-url], [data-next], [data-prev]')
      : [];

    var rejectTextRe = /\b(home|index|table of contents|contents|chapter list|all chapters|bookmark|subscribe|donate|patreon|ko-fi|discord|login|sign in|register|read more|view all|see more|random|report|comment|share|download|privacy|terms|settings)\b/i;
    var nextExactRe = /^(next\s*(?:chapter|chap|ch\.?|ep\.?|episode)?|next\s*[›»→>]+|[›»→>]|btn\s*next)$/i;
    var prevExactRe = /^(prev(?:ious)?\s*(?:chapter|chap|ch\.?|ep\.?|episode)?|prev(?:ious)?\s*[‹«←<]+|[‹«←<]|btn\s*prev)$/i;
    var nextAttrRe = /(next[_-]?chap|chap[_-]?next|chr[_-]?next|chapter[_-]?next|btn[_-]?next|next[_-]?btn|next[_-]?link|nav[_-]?next|nextchap|nextchapter|data-next)/i;
    var prevAttrRe = /(prev(?:ious)?[_-]?chap|chap[_-]?prev|chr[_-]?prev|chapter[_-]?prev|btn[_-]?prev|prev[_-]?btn|prev[_-]?link|nav[_-]?prev|prevchap|prevchapter|data-prev)/i;

    var contentRect = bestContainer ? bestContainer.getBoundingClientRect() : null;
    var maxEls = Math.min(candidates.length, 700);

    function rectTapPercents(el) {
      if (!el || !el.getBoundingClientRect) return { tx: null, ty: null };
      var rr = el.getBoundingClientRect();
      if (rr.width <= 0 || rr.height <= 0 || vw <= 0 || vh <= 0) return { tx: null, ty: null };
      var cx = (rr.left + rr.right) / 2;
      var cy = (rr.top + rr.bottom) / 2;
      if (cx < 0 || cx > vw || cy < 0 || cy > vh) return { tx: null, ty: null };
      return {
        tx: Math.max(0.01, Math.min(0.99, cx / vw)),
        ty: Math.max(0.01, Math.min(0.99, cy / vh))
      };
    }

    function registerCandidate(target, score, label, absHref, isDisabled, method, elRef) {
      if (!target || score < 35) return;
      var tp = rectTapPercents(elRef);
      if (target === 'next') {
        if (!bestNext || score > bestNext.score || (score === bestNext.score && !isDisabled && bestNext.isDisabled)) {
          bestNext = {
            text: label || 'Next Chapter',
            href: absHref || '',
            selector: buildSelector(elRef),
            score: score,
            isDisabled: !!isDisabled,
            method: method || '',
            tapX: tp.tx,
            tapY: tp.ty
          };
        }
      } else if (target === 'prev') {
        if (!bestPrev || score > bestPrev.score || (score === bestPrev.score && !isDisabled && bestPrev.isDisabled)) {
          bestPrev = {
            text: label || 'Previous Chapter',
            href: absHref || '',
            selector: buildSelector(elRef),
            score: score,
            isDisabled: !!isDisabled,
            method: method || '',
            tapX: tp.tx,
            tapY: tp.ty
          };
        }
      }
    }

    for (var i = 0; i < maxEls; i++) {
      var el = candidates[i];
      if (!isVisible(el)) continue;
      if (isAdOrNoiseContainer(el)) continue;

      var tag = el.tagName.toLowerCase();
      var text = clean(el.innerText || el.textContent);
      var aria = clean(el.getAttribute('aria-label') || el.getAttribute('title') || '');
      var label = text || aria;
      var labelLow = label.toLowerCase();
      var rel = (el.getAttribute('rel') || '').toLowerCase();
      var idCls = attrBlob(el);
      var rawHref = tag === 'a' ? (el.getAttribute('href') || '').trim() : (el.getAttribute('data-href') || el.getAttribute('data-url') || '').trim();
      var absHref = '';
      if (rawHref) {
        try { absHref = new URL(rawHref, docUrl).href; } catch (e) { absHref = ''; }
      }

      if (label.length > 52) continue;
      if (labelLow && rejectTextRe.test(labelLow) && !/chapter/i.test(labelLow)) continue;
      if (absHref && /^javascript:|^mailto:|^tel:/i.test(absHref)) absHref = '';

      var sameHost = true;
      if (absHref) {
        try {
          var linkHost = normalizeHost(new URL(absHref).hostname);
          sameHost = !host || !linkHost || linkHost === host;
        } catch (e) { sameHost = false; }
      }
      if (!sameHost) continue;

      var isDisabled = !!el.disabled ||
        el.getAttribute('aria-disabled') === 'true' ||
        /\b(disabled|inactive|no-next|no-prev|end-chapter)\b/i.test(idCls) ||
        (tag === 'a' && rawHref === '#' && !el.hasAttribute('onclick') && !el.getAttribute('data-action'));

      var nextScore = 0;
      var prevScore = 0;
      var nextMethod = '';
      var prevMethod = '';

      if (/\bnext\b/.test(rel)) { nextScore += 65; nextMethod = 'rel="next"'; }
      if (/\bprev\b/.test(rel)) { prevScore += 65; prevMethod = 'rel="prev"'; }

      if (el.hasAttribute('data-next') || nextAttrRe.test(idCls)) { nextScore += 48; if (!nextMethod) nextMethod = 'Navigation attribute'; }
      if (el.hasAttribute('data-prev') || prevAttrRe.test(idCls)) { prevScore += 48; if (!prevMethod) prevMethod = 'Navigation attribute'; }

      if (nextExactRe.test(labelLow) || nextExactRe.test(aria.toLowerCase())) { nextScore += 48; if (!nextMethod) nextMethod = 'Next label'; }
      else if (/\bnext\s*(?:chapter|chap|ch)\b/i.test(labelLow) || /\bnext\s*(?:chapter|chap|ch)\b/i.test(aria)) { nextScore += 58; if (!nextMethod) nextMethod = 'Next Chapter text'; }
      else if (/\bnext\b/i.test(labelLow) && label.length <= 20) { nextScore += 24; if (!nextMethod) nextMethod = 'Next text'; }

      if (prevExactRe.test(labelLow) || prevExactRe.test(aria.toLowerCase())) { prevScore += 48; if (!prevMethod) prevMethod = 'Previous label'; }
      else if (/\bprev(?:ious)?\s*(?:chapter|chap|ch)\b/i.test(labelLow) || /\bprev(?:ious)?\s*(?:chapter|chap|ch)\b/i.test(aria)) { prevScore += 58; if (!prevMethod) prevMethod = 'Previous Chapter text'; }
      else if (/\bprev(?:ious)?\b/i.test(labelLow) && label.length <= 22) { prevScore += 24; if (!prevMethod) prevMethod = 'Previous text'; }

      // Check SVG or icon-font arrow direction for icon-only buttons!
      var dir = detectArrowDirection(el);
      if (dir === 1 && !labelLow.match(/\b(prev|previous|back)\b/)) {
        nextScore += 42;
        if (!nextMethod) nextMethod = 'Right arrow icon';
      } else if (dir === -1 && !labelLow.match(/\b(next|forward)\b/)) {
        prevScore += 42;
        if (!prevMethod) prevMethod = 'Left arrow icon';
      }

      if (chapterNumber != null && absHref) {
        var linkNum = parseChapterNum(absHref) || parseChapterNum(label);
        if (linkNum === chapterNumber + 1) { nextScore += 45; if (!nextMethod) nextMethod = 'Chapter #' + linkNum + ' link'; }
        if (linkNum === chapterNumber - 1 && chapterNumber > 1) { prevScore += 45; if (!prevMethod) prevMethod = 'Chapter #' + linkNum + ' link'; }
        if (linkNum != null && Math.abs(linkNum - chapterNumber) > 2) {
          nextScore -= 35;
          prevScore -= 35;
        }
      }

      if (contentRect) {
        var r = el.getBoundingClientRect();
        var distBottom = Math.abs(r.top - contentRect.bottom);
        var distTop = Math.abs(r.bottom - contentRect.top);
        if (distBottom < 460 || distTop < 460) {
          nextScore += 12;
          prevScore += 12;
        }
      }

      if (absHref && /chapter|chap|ch[-_\/]\d/i.test(absHref)) {
        nextScore += 10;
        prevScore += 10;
      }

      registerCandidate('next', nextScore, label || 'Next Chapter', absHref, isDisabled, nextMethod, el);
      registerCandidate('prev', prevScore, label || 'Previous Chapter', absHref, isDisabled, prevMethod, el);
    }

    // 5. Strategy B: Sticky / fixed horizontal reader toolbar (ALL elements, NEVER capped at 450!)
    // Matches csnovels.com (<  [gear]  [menu]  >) even with zero text, zero aria-label, or inside Shadow DOM.
    if (!bestNext || bestNext.score < 60) {
      var allBars = collectAllElements(document, 'div, nav, footer, header, section', []);
      for (var bi = allBars.length - 1; bi >= 0; bi--) {
        var bar = allBars[bi];
        if (!isVisible(bar)) continue;
        var bs = window.getComputedStyle(bar);
        if (bs.position !== 'fixed' && bs.position !== 'sticky') continue;
        var br = bar.getBoundingClientRect();
        if (br.width < vw * 0.55 || br.height < 24 || br.height > 160) continue;
        var nearBottom = br.bottom >= vh - 120 && br.top < vh;
        var nearTop = br.top <= 120 && br.bottom > 0;
        if (!nearBottom && !nearTop) continue;
        if (isAdOrNoiseContainer(bar)) continue;

        var textDump = clean(bar.innerText || bar.textContent).toLowerCase();
        if (/\b(cookie|consent|accept all|privacy policy|terms of service|subscribe now|buy now|install app)\b/.test(textDump)) continue;

        // Collect ALL compact visual controls inside this bar: links, buttons, icons, imgs, glyphs, cursor:pointer divs
        var rawItems = bar.querySelectorAll('a, button, [role="button"], [role="link"], [onclick], svg, img, i, span, div');
        var seen = [];
        for (var ri = 0; ri < rawItems.length; ri++) {
          var item = rawItems[ri];
          if (!isVisible(item)) continue;
          var ir = item.getBoundingClientRect();
          if (ir.width < 12 || ir.height < 12 || ir.width > vw * 0.45 || ir.height > 150) continue;
          var itemTag = item.tagName.toLowerCase();
          var isSemantic = (itemTag === 'a' || itemTag === 'button' || itemTag === 'svg' || itemTag === 'img' || itemTag === 'i' ||
            item.getAttribute('role') === 'button' || item.hasAttribute('onclick'));
          var itemCursor = window.getComputedStyle(item).cursor;
          var itemTxt = clean(item.innerText || item.textContent || '');
          var isArrowGlyph = /^[‹«←<❮⟨◂◀›»→>❯⟩▸▶]$/.test(itemTxt);
          var hasIconChild = !!item.querySelector('svg, img, i');
          if (!isSemantic && itemCursor !== 'pointer' && !isArrowGlyph) continue;
          if (!isSemantic && !isArrowGlyph && !hasIconChild && itemTxt.length > 3) continue;

          // Promote raw icon node to its compact clickable parent wrapper inside the bar
          var chosen = item;
          if (itemTag === 'svg' || itemTag === 'i' || itemTag === 'img') {
            var p = item.parentElement;
            if (p && p !== bar && bar.contains(p)) {
              var pr = p.getBoundingClientRect();
              if (pr.width <= vw * 0.45 && pr.height <= 150) chosen = p;
            }
          }
          if (seen.indexOf(chosen) !== -1) continue;
          var skipNested = false;
          for (var si2 = 0; si2 < seen.length; si2++) {
            if (seen[si2].contains(chosen)) { skipNested = true; break; }
            if (chosen.contains(seen[si2])) { seen[si2] = chosen; skipNested = true; break; }
          }
          if (!skipNested) seen.push(chosen);
        }

        // Deduplicate & sort left-to-right by center X
        var compact = [];
        for (var ci = 0; ci < seen.length; ci++) {
          var cr = seen[ci].getBoundingClientRect();
          compact.push({ el: seen[ci], left: cr.left, right: cr.right, centerX: (cr.left + cr.right) / 2, centerY: (cr.top + cr.bottom) / 2 });
        }
        compact.sort(function(a, b) { return a.centerX - b.centerX; });

        if (compact.length >= 2 && compact.length <= 8) {
          var first = compact[0];
          var last = compact[compact.length - 1];
          var spansEdges = first.centerX < vw * 0.34 && last.centerX > vw * 0.66;
          if (!spansEdges) continue;

          var rightEl = last.el;
          var leftEl = first.el;
          var rightHref = rightEl.tagName.toLowerCase() === 'a' ? (rightEl.href || '') : '';
          var leftHref = leftEl.tagName.toLowerCase() === 'a' ? (leftEl.href || '') : '';
          var rightDisabled = !!rightEl.disabled || rightEl.getAttribute('aria-disabled') === 'true' || /\bdisabled\b/i.test(attrBlob(rightEl)) || parseFloat(window.getComputedStyle(rightEl).opacity || '1') < 0.4;
          var leftDisabled = !!leftEl.disabled || leftEl.getAttribute('aria-disabled') === 'true' || /\bdisabled\b/i.test(attrBlob(leftEl)) || parseFloat(window.getComputedStyle(leftEl).opacity || '1') < 0.4;

          var rightDir = detectArrowDirection(rightEl);
          var leftDir = detectArrowDirection(leftEl);
          // Match ANY bottom-docked icon toolbar with 2–8 icons spanning left & right edges, even if arrow SVG is obfuscated
          var validReaderToolbar = (rightDir === 1 || leftDir === -1) || (nearBottom && textDump.length <= 28);
          if (validReaderToolbar) {
            var scoreBar = (rightDir === 1 && leftDir === -1) ? 90 : 78;
            var rTap = rectTapPercents(rightEl);
            var lTap = rectTapPercents(leftEl);
            if (!bestNext || scoreBar > bestNext.score) {
              bestNext = {
                text: clean(rightEl.getAttribute('aria-label') || rightEl.getAttribute('title') || rightEl.innerText) || 'Next Chapter (>)',
                href: rightHref,
                selector: buildSelector(rightEl),
                score: scoreBar,
                isDisabled: rightDisabled,
                method: (rightDir === 1) ? 'Reader bar > icon' : 'Reader bar right icon',
                tapX: rTap.tx,
                tapY: rTap.ty
              };
            }
            if (!bestPrev || scoreBar > bestPrev.score) {
              bestPrev = {
                text: clean(leftEl.getAttribute('aria-label') || leftEl.getAttribute('title') || leftEl.innerText) || 'Previous Chapter (<)',
                href: leftHref,
                selector: buildSelector(leftEl),
                score: scoreBar,
                isDisabled: leftDisabled,
                method: (leftDir === -1) ? 'Reader bar < icon' : 'Reader bar left icon',
                tapX: lTap.tx,
                tapY: lTap.ty
              };
            }
            break;
          }
        }
      }
    }

    // 6. Strategy C: Visual bottom-edge hit-test using elementFromPoint (works even for obscure SPA/custom bars)
    if (!bestNext || bestNext.score < 55) {
      function findFixedBarAncestor(el) {
        var cur = el;
        var steps = 0;
        while (cur && cur.nodeType === 1 && cur.tagName.toLowerCase() !== 'body' && steps < 10) {
          var st = window.getComputedStyle(cur);
          if (st && (st.position === 'fixed' || st.position === 'sticky')) {
            var r = cur.getBoundingClientRect();
            if (r.width >= vw * 0.55 && r.height >= 24 && r.height <= 160 && r.bottom >= vh - 120) {
              if (!isAdOrNoiseContainer(cur)) return cur;
            }
          }
          cur = cur.parentElement;
          steps++;
        }
        return null;
      }

      function clickableWithinBar(hitEl, bar) {
        var cur = hitEl;
        while (cur && cur !== bar && cur.parentElement && cur.parentElement !== bar) {
          var tag = cur.tagName.toLowerCase();
          if (tag === 'a' || tag === 'button' || cur.getAttribute('role') === 'button' || cur.hasAttribute('onclick')) {
            return cur;
          }
          cur = cur.parentElement;
        }
        return (cur && cur !== bar) ? cur : hitEl;
      }

      var probeYs = [vh - 18, vh - 30, vh - 44, vh - 60];
      var leftXs = [Math.round(vw * 0.08), Math.round(vw * 0.14)];
      var rightXs = [Math.round(vw * 0.92), Math.round(vw * 0.86)];
      for (var py = 0; py < probeYs.length && !bestNext; py++) {
        var y = probeYs[py];
        if (y <= 0 || y >= vh) continue;
        for (var rx = 0; rx < rightXs.length && !bestNext; rx++) {
          var rightHit = document.elementFromPoint(rightXs[rx], y);
          var barR = findFixedBarAncestor(rightHit);
          if (!barR) continue;
          var barText = clean(barR.innerText || barR.textContent).toLowerCase();
          if (/\b(cookie|consent|accept|privacy|terms|subscribe)\b/.test(barText)) continue;
          if (barText.length > 36) continue;

          // Verify matching left icon in the exact same horizontal bar
          var leftHit = null;
          for (var lx = 0; lx < leftXs.length; lx++) {
            var candidateL = document.elementFromPoint(leftXs[lx], y);
            if (candidateL && barR.contains(candidateL)) {
              leftHit = candidateL;
              break;
            }
          }
          if (!leftHit) continue;

          var rightCtrl = clickableWithinBar(rightHit, barR);
          var leftCtrl = clickableWithinBar(leftHit, barR);
          if (rightCtrl === leftCtrl) continue;

          var rrC = rightCtrl.getBoundingClientRect();
          var lrC = leftCtrl.getBoundingClientRect();
          var rDisabled = !!rightCtrl.disabled || rightCtrl.getAttribute('aria-disabled') === 'true' || parseFloat(window.getComputedStyle(rightCtrl).opacity || '1') < 0.4;
          var lDisabled = !!leftCtrl.disabled || leftCtrl.getAttribute('aria-disabled') === 'true' || parseFloat(window.getComputedStyle(leftCtrl).opacity || '1') < 0.4;

          bestNext = {
            text: 'Next Chapter (>)',
            href: rightCtrl.tagName.toLowerCase() === 'a' ? (rightCtrl.href || '') : '',
            selector: buildSelector(rightCtrl),
            score: 72,
            isDisabled: rDisabled,
            method: 'Visual bottom-right icon (>)',
            tapX: Math.max(0.01, Math.min(0.99, ((rrC.left + rrC.right) / 2) / vw)),
            tapY: Math.max(0.01, Math.min(0.99, ((rrC.top + rrC.bottom) / 2) / vh))
          };
          bestPrev = {
            text: 'Previous Chapter (<)',
            href: leftCtrl.tagName.toLowerCase() === 'a' ? (leftCtrl.href || '') : '',
            selector: buildSelector(leftCtrl),
            score: 72,
            isDisabled: lDisabled,
            method: 'Visual bottom-left icon (<)',
            tapX: Math.max(0.01, Math.min(0.99, ((lrC.left + lrC.right) / 2) / vw)),
            tapY: Math.max(0.01, Math.min(0.99, ((lrC.top + lrC.bottom) / 2) / vh))
          };
        }
      }
    }

    // 7. Strategy D: Chapter-List Fallback (if toolbar arrows failed, use verified real chapter links from the list!)
    if ((!bestNext || bestNext.score < 50) && chapterListNextUrl) {
      bestNext = {
        text: 'Next Chapter (#' + (chapterNumber + 1) + ')',
        href: chapterListNextUrl,
        selector: '',
        score: 88,
        isDisabled: false,
        method: 'Chapter list fallback (#' + (chapterNumber + 1) + ')',
        role: 'next',
        jsHandler: '',
        tapX: null,
        tapY: null
      };
      if (!readerBarSource) readerBarSource = 'chapter list fallback';
    }
    if ((!bestPrev || bestPrev.score < 50) && chapterListPrevUrl) {
      bestPrev = {
        text: 'Previous Chapter (#' + (chapterNumber - 1) + ')',
        href: chapterListPrevUrl,
        selector: '',
        score: 88,
        isDisabled: false,
        method: 'Chapter list fallback (#' + (chapterNumber - 1) + ')',
        role: 'prev',
        jsHandler: '',
        tapX: null,
        tapY: null
      };
    }

    if (bestNext && bestNext.isDisabled) {
      isLikelyLastChapter = true;
    }

    var contentPreview = bestText.slice(0, 600);
    return JSON.stringify({
      url: docUrl,
      pageTitle: docTitle,
      novelTitle: novelTitle,
      chapterTitle: chapterTitle,
      chapterNumber: chapterNumber == null ? -1 : chapterNumber,
      wordCount: bestWords,
      paragraphCount: bestParagraphs,
      contentPreview: contentPreview,
      blocked: blocked,
      blockReason: blockReason,
      isLikelyLastChapter: isLikelyLastChapter,
      prev: bestPrev,
      next: bestNext,
      settings: detectedSettings,
      chapterList: detectedChapterList,
      chapterListNextUrl: chapterListNextUrl,
      chapterListPrevUrl: chapterListPrevUrl,
      readerBarSource: readerBarSource
    });
  } catch (err) {
    return JSON.stringify({ error: String(err) });
  }
})();
"""

    /**
     * Generates a reliable click command targeting the verified Next Chapter control.
     * Tries CSS selector -> href match -> elementFromPoint(tapXPercent, tapYPercent), and
     * dispatches full pointer/mouse/click events so React/Vue/SPA handlers fire reliably.
     * Returns `NEED_NATIVE_TAP` when JS cannot locate a clickable element so Android can
     * trigger a real native MotionEvent tap at the saved icon coordinates.
     */
    fun buildClickNextScript(control: NovelNavControl): String {
        val escSelector = escapeJsString(control.selector)
        val escHref = escapeJsString(control.href)
        val escHandler = escapeJsString(control.jsHandler)
        val tx = control.tapXPercent?.toString() ?: "-1"
        val ty = control.tapYPercent?.toString() ?: "-1"
        return """
(function() {
  try {
    var sel = '$escSelector';
    var href = '$escHref';
    var handler = '$escHandler';
    var tx = $tx;
    var ty = $ty;
    var vw = window.innerWidth || document.documentElement.clientWidth || 360;
    var vh = window.innerHeight || document.documentElement.clientHeight || 640;
    var el = null;
    if (sel) {
      try { el = document.querySelector(sel); } catch (qe) {}
    }
    if (!el && handler === 'readNextChapter') {
      el = document.querySelector('[onclick*="readNextChapter" i], #next-chap-button');
    }
    if (!el && href) {
      var links = document.querySelectorAll('a[href]');
      for (var i = 0; i < links.length; i++) {
        if (links[i].href === href) { el = links[i]; break; }
      }
    }
    if (!el && tx > 0 && ty > 0) {
      var hit = document.elementFromPoint(Math.round(tx * vw), Math.round(ty * vh));
      if (hit) {
        var cur = hit;
        var steps = 0;
        while (cur && cur.nodeType === 1 && cur.tagName.toLowerCase() !== 'body' && steps < 5) {
          var t = cur.tagName.toLowerCase();
          if (t === 'a' || t === 'button' || cur.getAttribute('role') === 'button' || cur.hasAttribute('onclick')) {
            el = cur;
            break;
          }
          cur = cur.parentElement;
          steps++;
        }
        if (!el) el = hit;
      }
    }
    if (el && !el.disabled && el.getAttribute('aria-disabled') !== 'true') {
      // Never mistakenly click Settings or Chapter List controls (or their child SVG/span)
      var badCls = ((el.className && typeof el.className === 'string') ? el.className : '').toLowerCase();
      var badAnc = (typeof el.closest === 'function') ? el.closest('.popup-setting-btn, .popup-table-btn') : null;
      if (/popup-setting-btn|popup-table-btn/.test(badCls) || badAnc) {
        el = null;
      }
    }
    if (handler === 'readNextChapter') {
      var nbCheck = document.getElementById('next-chap-button');
      if (nbCheck && (nbCheck.disabled || nbCheck.getAttribute('aria-disabled') === 'true')) {
        return 'NOT_FOUND';
      }
    }
    if (el && !el.disabled && el.getAttribute('aria-disabled') !== 'true') {
      try { el.scrollIntoView({ behavior: 'instant', block: 'nearest' }); } catch (se) {}
      try {
        if (typeof PointerEvent !== 'undefined') {
          el.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, cancelable: true, view: window }));
        }
        el.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true, view: window }));
        if (typeof PointerEvent !== 'undefined') {
          el.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, cancelable: true, view: window }));
        }
        el.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true, view: window }));
      } catch (me) {}
      if (typeof el.click === 'function') {
        el.click();
        return 'CLICKED';
      }
    }
    if (handler === 'readNextChapter' && typeof window.readNextChapter === 'function') {
      window.readNextChapter();
      return 'CLICKED';
    }
    if (href && /^https?:\/\//i.test(href)) {
      window.location.assign(href);
      return 'NAVIGATED';
    }
    if (tx > 0 && ty > 0) {
      return 'NEED_NATIVE_TAP';
    }
    return 'NOT_FOUND';
  } catch (e) {
    return (tx > 0 && ty > 0) ? 'NEED_NATIVE_TAP' : ('ERROR:' + String(e));
  }
})();
"""
    }

    /**
     * Captures the exact DOM selector of the icon/button under a user's calibration tap.
     */
    fun buildSelectorAtPointScript(xPercent: Float, yPercent: Float): String {
        val tx = xPercent.coerceIn(0.01f, 0.99f)
        val ty = yPercent.coerceIn(0.01f, 0.99f)
        return """
(function() {
  try {
    var vw = window.innerWidth || document.documentElement.clientWidth || 360;
    var vh = window.innerHeight || document.documentElement.clientHeight || 640;
    var el = document.elementFromPoint(Math.round($tx * vw), Math.round($ty * vh));
    if (!el) return '';
    var cur = el;
    var steps = 0;
    while (cur && cur.nodeType === 1 && cur.tagName.toLowerCase() !== 'body' && steps < 5) {
      var tag = cur.tagName.toLowerCase();
      if (tag === 'a' || tag === 'button' || cur.getAttribute('role') === 'button' || cur.hasAttribute('onclick')) {
        el = cur;
        break;
      }
      cur = cur.parentElement;
      steps++;
    }
    if (el.id && /^[A-Za-z_][A-Za-z0-9_-]*$/.test(el.id)) return '#' + el.id;
    var path = [];
    var c = el;
    var d = 0;
    while (c && c.nodeType === 1 && c.tagName.toLowerCase() !== 'body' && d < 7) {
      var tg = c.tagName.toLowerCase();
      var seg = tg;
      if (c.id && /^[A-Za-z_][A-Za-z0-9_-]*$/.test(c.id)) {
        path.unshift('#' + c.id);
        break;
      }
      var parent = c.parentElement;
      if (parent) {
        var sibs = Array.prototype.filter.call(parent.children, function(x) { return x.tagName === c.tagName; });
        if (sibs.length > 1) seg += ':nth-of-type(' + (sibs.indexOf(c) + 1) + ')';
      }
      path.unshift(seg);
      c = parent;
      d++;
    }
    return path.join(' > ');
  } catch (e) {
    return '';
  }
})();
"""
    }

    fun parseInspectionResult(rawJsResult: String?): NovelDetectionResult {
        val unwrapped = unwrapEvaluateJavascriptResult(rawJsResult)
        if (unwrapped.isBlank()) {
            return NovelDetectionResult(
                detectionNotes = listOf("Unable to inspect the current webpage."),
            )
        }
        return runCatching {
            val json = JSONObject(unwrapped)
            if (json.has("error")) {
                return@runCatching NovelDetectionResult(
                    detectionNotes = listOf("Inspection error: ${json.optString("error")}"),
                )
            }
            val url = json.optString("url").trim()
            val pageTitle = json.optString("pageTitle").trim()
            val rawNovelTitle = json.optString("novelTitle").trim()
            val chapterTitle = json.optString("chapterTitle").trim()
            val rawChapNum = json.optInt("chapterNumber", -1)
            val chapterNumber = rawChapNum.takeIf { it > 0 }
                ?: NovelIdentity.extractChapterNumber(chapterTitle, url)
                ?: NovelIdentity.extractChapterNumber(pageTitle, url)
            val wordCount = json.optInt("wordCount", 0).coerceAtLeast(0)
            val paragraphCount = json.optInt("paragraphCount", 0).coerceAtLeast(0)
            val contentPreview = json.optString("contentPreview").trim()
            val blocked = json.optBoolean("blocked", false)
            val blockReason = json.optString("blockReason").trim()
            val isLikelyLast = json.optBoolean("isLikelyLastChapter", false)
            val prev = json.optJSONObject("prev")?.let(::parseNavControl)
            val next = json.optJSONObject("next")?.let(::parseNavControl)
            val settings = json.optJSONObject("settings")?.let(::parseNavControl)
            val chapterList = json.optJSONObject("chapterList")?.let(::parseNavControl)
            val chapterListNextUrl = json.optString("chapterListNextUrl").trim()
            val chapterListPrevUrl = json.optString("chapterListPrevUrl").trim()
            val readerBarSource = json.optString("readerBarSource").trim()

            val novelTitle = NovelIdentity.extractNovelName(rawNovelTitle, chapterTitle.ifBlank { pageTitle }, url)
            val contentHash = if (wordCount >= 60 && contentPreview.isNotBlank()) {
                computeContentFingerprint(contentPreview)
            } else {
                ""
            }

            evaluateConfidence(
                NovelDetectionResult(
                    pageUrl = url,
                    pageTitle = pageTitle,
                    novelTitle = novelTitle,
                    chapterTitle = chapterTitle,
                    chapterNumber = chapterNumber,
                    wordCount = wordCount,
                    paragraphCount = paragraphCount,
                    contentHash = contentHash,
                    previousControl = prev,
                    nextControl = next,
                    settingsControl = settings,
                    chapterListControl = chapterList,
                    chapterListNextUrl = chapterListNextUrl,
                    chapterListPrevUrl = chapterListPrevUrl,
                    readerBarSource = readerBarSource,
                    isLikelyLastChapter = isLikelyLast,
                    isBlockedOrLogin = blocked,
                    blockReason = blockReason,
                ),
            )
        }.getOrElse {
            NovelDetectionResult(
                detectionNotes = listOf("Could not read webpage structure."),
            )
        }
    }

    private fun parseNavControl(obj: JSONObject): NovelNavControl {
        val rawX = obj.optDouble("tapX", Double.NaN)
        val rawY = obj.optDouble("tapY", Double.NaN)
        return NovelNavControl(
            text = obj.optString("text").trim(),
            href = obj.optString("href").trim(),
            selector = obj.optString("selector").trim(),
            score = obj.optInt("score", 0),
            isDisabled = obj.optBoolean("isDisabled", false),
            detectionMethod = obj.optString("method").trim(),
            tapXPercent = if (!rawX.isNaN() && rawX in 0.01..0.99) rawX.toFloat() else null,
            tapYPercent = if (!rawY.isNaN() && rawY in 0.01..0.99) rawY.toFloat() else null,
            role = obj.optString("role").trim(),
            jsHandler = obj.optString("jsHandler").trim(),
        )
    }

    private fun evaluateConfidence(base: NovelDetectionResult): NovelDetectionResult {
        var score = 0
        val notes = mutableListOf<String>()

        if (base.isBlockedOrLogin) {
            notes.add(base.blockReason.ifBlank { "Login or verification wall detected." })
            return base.copy(confidenceScore = 0, isNovelChapter = false, detectionNotes = notes)
        }

        if (base.chapterNumber != null) {
            score += 30
            notes.add("Chapter #${base.chapterNumber} detected")
        }
        if (base.wordCount >= 350) {
            score += 30
            notes.add("${base.wordCount} words of reading content")
        } else if (base.wordCount >= 140) {
            score += 15
            notes.add("${base.wordCount} words detected")
        } else {
            notes.add("Very short page content (${base.wordCount} words)")
        }

        if (base.paragraphCount >= 4) score += 10
        if (base.nextControl != null && base.nextControl.score >= NovelNavControl.MIN_NAV_CONFIDENCE) {
            score += 20
            val via = base.nextControl.detectionMethod.takeIf { it.isNotBlank() }?.let { " via $it" }.orEmpty()
            notes.add(
                if (base.nextControl.isDisabled) {
                    "Next control appears disabled (possibly last chapter)"
                } else {
                    "Next control found$via"
                },
            )
        } else {
            notes.add("Next Chapter button not detected — please confirm before continuing")
        }
        if (base.previousControl != null && base.previousControl.score >= NovelNavControl.MIN_NAV_CONFIDENCE) {
            score += 10
        }

        val clamped = score.coerceIn(0, 100)
        val confident = clamped >= 60 && base.wordCount >= 140
        return base.copy(
            confidenceScore = clamped,
            isNovelChapter = confident,
            detectionNotes = notes,
        )
    }

    fun inferNovelTitle(
        explicitNovelTitle: String,
        chapterTitle: String,
        pageTitle: String,
        url: String,
    ): String = NovelIdentity.extractNovelName(explicitNovelTitle, chapterTitle.ifBlank { pageTitle }, url)

    fun extractChapterNumber(text: String): Int? = NovelIdentity.extractChapterNumber(text)

    fun normalizeChapterUrl(rawUrl: String): String = NovelIdentity.normalizeUrl(rawUrl)

    fun computeContentFingerprint(text: String): String {
        val normalized = text.lowercase(Locale.US)
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(500)
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun isDuplicateChapter(
        candidateUrl: String,
        candidateContentHash: String,
        candidateChapterNumber: Int?,
        savedNormalizedUrls: Set<String>,
        savedContentHashes: Set<String>,
        savedChapterNumbers: Set<Int>,
    ): Boolean {
        val normalizedUrl = normalizeChapterUrl(candidateUrl)
        val isRootUrl = runCatching {
            val path = java.net.URI(normalizedUrl).path.orEmpty()
            path.isBlank() || path == "/"
        }.getOrDefault(false)
        // Never treat two different SPA chapters as duplicates just because their URL stays at root (e.g. https://csnovels.com/)
        if (normalizedUrl.isNotBlank() && !isRootUrl && normalizedUrl in savedNormalizedUrls) return true
        if (candidateContentHash.isNotBlank() && candidateContentHash in savedContentHashes) return true
        if (candidateChapterNumber != null && candidateChapterNumber in savedChapterNumbers) return true
        return false
    }

    fun unwrapEvaluateJavascriptResult(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        val trimmed = raw.trim()
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            return runCatching {
                JSONObject("{\"v\":$trimmed}").optString("v")
            }.getOrDefault(trimmed.removeSurrounding("\""))
        }
        return trimmed
    }

    private fun escapeJsString(value: String): String {
        return value
            .replace("\\", "\\\\")
            .replace("'", "\\'")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
    }
}
