package io.github.cloudmail.mail

/**
 * Builds the HTML document loaded inside Android WebView for email previews.
 *
 * Design guarantees:
 * 1. Wraps all body content inside `<div id="cloudmail-content-root">` and measures ONLY
 *    `#cloudmail-content-root` height (NEVER `html.scrollHeight` / `body.scrollHeight` which
 *    track the WebView viewport height and would otherwise cause an infinite resize feedback loop).
 * 2. Neutralizes restrictive fixed inline heights on layout tables (e.g. Aliyun DDoS email's
 *    `<table style="width: 800px; height: 48px">`) so content never clips in the upper half.
 * 3. Runs layout normalization + height reporting INLINE immediately during DOM parse without
 *    waiting for `window.onload` or stalled external tracking pixels (`ac.mmstat.com`, etc.).
 */
object HtmlMailDocumentBuilder {

    const val JS_BRIDGE_NAME = "CloudMailBridge"

    fun buildDocument(
        rawHtml: String,
        darkReaderMode: Boolean,
        textColorHex: String,
        mutedColorHex: String,
        linkColorHex: String,
        borderColorHex: String,
        backgroundColorHex: String,
        zoomPercent: Int,
    ): String {
        val sanitized = MailParser.sanitizeMailHtml(rawHtml)
        val scale = (zoomPercent.coerceIn(75, 175) / 100f)

        val headInjection = """
            <meta name="viewport" content="width=device-width,initial-scale=1,minimum-scale=1,maximum-scale=5,user-scalable=yes,viewport-fit=cover" />
            <style id="cloudmail-reset-style">
              :root {
                color-scheme: ${if (darkReaderMode) "dark" else "light"};
              }
              html, body {
                margin: 0 !important;
                padding: 0 !important;
                width: 100% !important;
                max-width: 100% !important;
                height: auto !important;
                min-height: 0 !important;
                overflow-x: hidden !important;
                overflow-y: visible !important;
                background: $backgroundColorHex !important;
                -webkit-text-size-adjust: 100%;
                text-size-adjust: 100%;
              }
              #cloudmail-content-root {
                display: flow-root !important;
                margin: 0 !important;
                padding: 12px 12px 24px !important;
                width: 100% !important;
                min-width: 0 !important;
                max-width: 100% !important;
                height: auto !important;
                min-height: 0 !important;
                max-height: none !important;
                box-sizing: border-box !important;
                overflow-x: hidden !important;
                overflow-y: visible !important;
                background: $backgroundColorHex !important;
                color: $textColorHex;
                font-family: -apple-system, BlinkMacSystemFont, "MiSans", "PingFang SC", "Roboto", sans-serif;
                font-size: ${(15 * scale).toInt()}px;
                line-height: 1.68;
                word-break: break-word;
                overflow-wrap: anywhere;
              }
              #cloudmail-content-root > *:first-child { margin-top: 0 !important; }
              #cloudmail-content-root > *:last-child { margin-bottom: 0 !important; }
              *, *::before, *::after {
                box-sizing: border-box !important;
              }
              /* Prevent fixed inline heights (e.g. table style="height: 48px") from trapping content */
              table, thead, tbody, tfoot, tr, td, th, section, article, main {
                height: auto !important;
                min-height: 0 !important;
                max-height: none !important;
              }
              table {
                max-width: 100% !important;
                border-collapse: collapse;
              }
              .cm-table-scroll {
                display: block !important;
                width: 100% !important;
                max-width: 100% !important;
                height: auto !important;
                overflow-x: auto !important;
                overflow-y: visible !important;
                -webkit-overflow-scrolling: touch;
              }
              img, video, canvas, svg {
                max-width: 100% !important;
                height: auto !important;
              }
              img.cm-img-broken {
                display: none !important;
              }
              pre, code {
                white-space: pre-wrap !important;
                word-break: break-word !important;
                overflow-wrap: anywhere;
                max-width: 100% !important;
              }
              a {
                color: $linkColorHex;
                word-break: break-word;
              }
              blockquote {
                margin: 8px 0;
                padding-left: 12px;
                border-left: 3px solid $mutedColorHex;
                color: $mutedColorHex;
              }
              hr {
                border: 0;
                border-top: 1px solid $borderColorHex;
                margin: 14px 0;
              }
              ${if (darkReaderMode) """
              /* Smart dark-mode legibility for emails that hardcode dark ink without dark background */
              #cloudmail-content-root, #cloudmail-content-root div, #cloudmail-content-root p,
              #cloudmail-content-root span, #cloudmail-content-root td, #cloudmail-content-root th,
              #cloudmail-content-root li, #cloudmail-content-root h1, #cloudmail-content-root h2,
              #cloudmail-content-root h3, #cloudmail-content-root h4, #cloudmail-content-root h5,
              #cloudmail-content-root h6, #cloudmail-content-root font {
                color: $textColorHex !important;
              }
              #cloudmail-content-root, #cloudmail-content-root table, #cloudmail-content-root thead,
              #cloudmail-content-root tbody, #cloudmail-content-root tfoot, #cloudmail-content-root tr,
              #cloudmail-content-root td, #cloudmail-content-root th, #cloudmail-content-root div,
              #cloudmail-content-root section {
                background-color: transparent !important;
                border-color: $borderColorHex !important;
              }
              #cloudmail-content-root a, #cloudmail-content-root a * {
                color: $linkColorHex !important;
              }
              """ else ""}
            </style>
        """.trimIndent()

        val tailScript = """
            <script id="cloudmail-bridge-script">
            (function () {
              var lastSentHeight = 0;
              var scheduled = false;

              function ensureContentRoot() {
                var root = document.getElementById('cloudmail-content-root');
                if (root) return root;
                var body = document.body;
                if (!body) return null;
                root = document.createElement('div');
                root.id = 'cloudmail-content-root';
                var selfScript = document.getElementById('cloudmail-bridge-script');
                var nodes = Array.prototype.slice.call(body.childNodes);
                for (var i = 0; i < nodes.length; i++) {
                  if (nodes[i] !== selfScript) {
                    root.appendChild(nodes[i]);
                  }
                }
                body.insertBefore(root, body.firstChild);
                return root;
              }

              function isTrackingPixel(img) {
                if (!img) return false;
                var src = (img.getAttribute('src') || '').toLowerCase();
                if (/mmstat\.com|open\.track|pixel|beacon|spacer\.gif|1x1/i.test(src)) return true;
                var w = parseInt(img.getAttribute('width') || '0', 10);
                var h = parseInt(img.getAttribute('height') || '0', 10);
                if ((w === 1 && h === 1) || (w === 0 && h === 0 && src.indexOf('logtype=') >= 0)) return true;
                return false;
              }

              function normalizeLayout() {
                var root = ensureContentRoot();
                if (!root) return;
                var vw = Math.max(document.documentElement.clientWidth || 0, window.innerWidth || 0, 320);

                var all = root.querySelectorAll('*');
                for (var i = 0; i < all.length; i++) {
                  var el = all[i];
                  if (!el || !el.style) continue;
                  var tag = el.tagName;

                  if (el.style.minWidth) {
                    el.style.minWidth = '0px';
                  }

                  // Prevent percentage/vh heights (e.g. 100vh) from stretching with the WebView viewport
                  if (el.style.height && /vh$/i.test(el.style.height.trim())) {
                    el.style.height = 'auto';
                  }
                  if (el.style.minHeight && /vh$/i.test(el.style.minHeight.trim())) {
                    el.style.minHeight = '0px';
                  }

                  if (tag === 'TABLE' || tag === 'TBODY' || tag === 'THEAD' || tag === 'TFOOT' ||
                      tag === 'TR' || tag === 'TD' || tag === 'TH' || tag === 'DIV' || tag === 'SECTION') {
                    if (el.style.height && el.style.height !== '1px' && el.style.height !== '2px') {
                      el.style.height = 'auto';
                    }
                    if (el.style.maxHeight) {
                      el.style.maxHeight = 'none';
                    }
                    if (el.style.overflow === 'hidden' || el.style.overflowY === 'hidden' || el.style.overflowY === 'auto') {
                      el.style.overflowY = 'visible';
                    }
                  }

                  if (tag === 'TABLE' || tag === 'TD' || tag === 'TH' || tag === 'DIV') {
                    var sw = parseFloat(el.style.width || '');
                    if (!isNaN(sw) && sw > vw - 16) {
                      el.style.width = '100%';
                      el.style.maxWidth = '100%';
                    }
                    var attrW = parseFloat(el.getAttribute('width') || '');
                    if (!isNaN(attrW) && attrW > vw - 16) {
                      el.removeAttribute('width');
                      el.style.width = '100%';
                      el.style.maxWidth = '100%';
                    }
                    if (vw < 520 && (tag === 'TD' || tag === 'TH' || tag === 'DIV')) {
                      var cs = window.getComputedStyle(el);
                      var pl = parseFloat(cs.paddingLeft || '0');
                      var pr = parseFloat(cs.paddingRight || '0');
                      if (pl > 28) el.style.paddingLeft = '14px';
                      if (pr > 28) el.style.paddingRight = '14px';
                      var pt = parseFloat(cs.paddingTop || '0');
                      if (pt > 36) el.style.paddingTop = '20px';
                    }
                  }

                  if (tag === 'IMG') {
                    if (isTrackingPixel(el)) {
                      el.classList.add('cm-img-broken');
                      el.removeAttribute('src');
                      continue;
                    }
                    if (!el.dataset.cmBound) {
                      el.dataset.cmBound = '1';
                      el.addEventListener('load', scheduleReport);
                      el.addEventListener('error', function (evt) {
                        var target = evt.target;
                        if (target) target.classList.add('cm-img-broken');
                        scheduleReport();
                      });
                      (function (imgEl) {
                        setTimeout(function () {
                          if (!imgEl.complete || imgEl.naturalWidth === 0) {
                            if (!imgEl.getAttribute('alt')) {
                              imgEl.classList.add('cm-img-broken');
                            }
                            scheduleReport();
                          }
                        }, 4500);
                      })(el);
                    }
                  }
                }

                var tables = root.querySelectorAll('table');
                for (var t = 0; t < tables.length; t++) {
                  var tbl = tables[t];
                  if (tbl.parentElement && tbl.parentElement.classList.contains('cm-table-scroll')) continue;
                  if (tbl.scrollWidth > vw - 16) {
                    var wrap = document.createElement('div');
                    wrap.className = 'cm-table-scroll';
                    tbl.parentNode.insertBefore(wrap, tbl);
                    wrap.appendChild(tbl);
                  }
                }
              }

              // Strictly measure #cloudmail-content-root (NEVER html/body viewport height!)
              function computeContentHeight() {
                var root = ensureContentRoot();
                if (!root) return 220;

                var rootRect = root.getBoundingClientRect();
                var maxChildHeight = 0;
                var children = root.children;
                for (var i = 0; i < children.length; i++) {
                  var r = children[i].getBoundingClientRect();
                  if (r && r.height > 0) {
                    var relBottom = r.bottom - rootRect.top;
                    if (relBottom > maxChildHeight) maxChildHeight = relBottom;
                  }
                }
                var h = Math.max(
                  Math.ceil(rootRect.height || 0),
                  Math.ceil(root.scrollHeight || 0),
                  Math.ceil(maxChildHeight + 24)
                );
                return Math.max(120, h);
              }

              function reportHeight(force) {
                scheduled = false;
                var h = computeContentHeight();
                if (force || Math.abs(h - lastSentHeight) >= 2) {
                  lastSentHeight = h;
                  if (window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onContentHeight) {
                    window.$JS_BRIDGE_NAME.onContentHeight(h);
                  }
                }
              }

              function scheduleReport() {
                if (scheduled) return;
                scheduled = true;
                requestAnimationFrame(function () { reportHeight(false); });
              }

              window.__cloudmailReportHeight = function () {
                normalizeLayout();
                reportHeight(true);
              };

              // Immediate execution right after DOM parse — zero wait for window.onload
              var rootNode = ensureContentRoot();
              normalizeLayout();
              reportHeight(true);

              document.addEventListener('DOMContentLoaded', function () {
                normalizeLayout();
                reportHeight(true);
              });
              window.addEventListener('load', function () {
                normalizeLayout();
                reportHeight(true);
              });

              // Observe ONLY #cloudmail-content-root (independent of WebView viewport height)
              if (window.ResizeObserver && rootNode) {
                try {
                  new ResizeObserver(function () { scheduleReport(); }).observe(rootNode);
                } catch (e) {}
              }

              if (window.MutationObserver && rootNode) {
                try {
                  new MutationObserver(function () { scheduleReport(); }).observe(rootNode, {
                    attributes: true,
                    childList: true,
                    subtree: true
                  });
                } catch (e) {}
              }

              [60, 180, 450, 1000, 2200].forEach(function (ms) {
                setTimeout(function () {
                  normalizeLayout();
                  reportHeight(false);
                }, ms);
              });
            })();
            </script>
        """.trimIndent()

        var doc = run {
            val closeHead = Regex("</head>", RegexOption.IGNORE_CASE).find(sanitized)
            val openHead = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(sanitized)
            val openHtml = Regex("<html[^>]*>", RegexOption.IGNORE_CASE).find(sanitized)
            when {
                closeHead != null -> sanitized.substring(0, closeHead.range.first) + headInjection + sanitized.substring(closeHead.range.first)
                openHead != null -> sanitized.substring(0, openHead.range.last + 1) + headInjection + sanitized.substring(openHead.range.last + 1)
                openHtml != null -> sanitized.substring(0, openHtml.range.last + 1) + "<head>$headInjection</head>" + sanitized.substring(openHtml.range.last + 1)
                else -> "<!doctype html><html><head>$headInjection</head><body>$sanitized</body></html>"
            }
        }

        // Wrap body inner HTML directly inside #cloudmail-content-root at build time
        doc = wrapBodyWithContentRoot(doc)

        val closeBody = Regex("</body>", RegexOption.IGNORE_CASE).find(doc)
        doc = if (closeBody != null) {
            doc.substring(0, closeBody.range.first) + tailScript + doc.substring(closeBody.range.first)
        } else {
            "$doc$tailScript"
        }
        return doc
    }

    private fun wrapBodyWithContentRoot(doc: String): String {
        val openBody = Regex("<body([^>]*)>", RegexOption.IGNORE_CASE).find(doc)
        val closeBody = Regex("</body>", RegexOption.IGNORE_CASE).find(doc)
        if (openBody != null && closeBody != null && closeBody.range.first >= openBody.range.last) {
            val before = doc.substring(0, openBody.range.last + 1)
            val inner = doc.substring(openBody.range.last + 1, closeBody.range.first)
            val after = doc.substring(closeBody.range.first)
            return "$before<div id=\"cloudmail-content-root\">$inner</div>$after"
        }
        return doc
    }
}
