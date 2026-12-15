package io.github.cloudmail.ui.component

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewGroup
import kotlin.math.abs
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.cloudmail.data.ParsedMail
import io.github.cloudmail.mail.HtmlMailDocumentBuilder
import io.github.cloudmail.mail.MailParser
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.ByteArrayInputStream

private enum class MailBodyMode(val label: String) {
    Html("HTML"),
    Text("纯文本"),
    Source("源码"),
}

// 1x1 transparent GIF returned immediately for blocked tracking pixels so WebView never hangs
private val TRANSPARENT_GIF_BYTES = byteArrayOf(
    0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x01, 0x00,
    0x80.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
    0x21, 0xF9.toByte(), 0x04, 0x01, 0x00, 0x00, 0x00, 0x00,
    0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00,
    0x02, 0x02, 0x44, 0x01, 0x00, 0x3B,
)

private val TRACKING_HOST_KEYWORDS = listOf(
    "ac.mmstat.com",
    "mmstat.com",
    "open.track",
    "pixel.",
    "beacon.",
)

class HtmlMailJsBridge(private val onHeightPx: (Int) -> Unit) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onContentHeight(heightCssPx: Float) {
        if (!heightCssPx.isFinite() || heightCssPx <= 0f) return
        val rounded = heightCssPx.toInt().coerceIn(140, 12_000)
        mainHandler.post { onHeightPx(rounded) }
    }
}

/**
 * WebView that hands vertical drag gestures back to the enclosing Compose LazyColumn
 * while preserving tap-to-open-link and horizontal scrolling for wide tables.
 */
private class EmbeddedMailWebView(context: Context) : WebView(context) {
    private var downX = 0f
    private var downY = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(event.x - downX)
                val dy = abs(event.y - downY)
                if (dy > dx) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun overScrollBy(
        deltaX: Int,
        deltaY: Int,
        scrollX: Int,
        scrollY: Int,
        scrollRangeX: Int,
        scrollRangeY: Int,
        maxOverScrollX: Int,
        maxOverScrollY: Int,
        isTouchEvent: Boolean,
    ): Boolean {
        // Never trap vertical scroll inside the embedded WebView
        return super.overScrollBy(
            deltaX, 0, scrollX, 0, scrollRangeX, 0, maxOverScrollX, 0, isTouchEvent,
        )
    }
}

private fun Color.toHexRgb(): String {
    val argb = toArgb()
    return String.format("#%06X", argb and 0xFFFFFF)
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlMailView(
    mail: ParsedMail,
    defaultDarkAdapt: Boolean,
    modifier: Modifier = Modifier,
) {
    val hasHtml = mail.html.isNotBlank()
    val isAppDark = MiuixTheme.colorScheme.background.luminance() < 0.5f

    var mode by remember(mail.id, hasHtml) {
        mutableStateOf(if (hasHtml) MailBodyMode.Html else MailBodyMode.Text)
    }
    var zoomPercent by remember(mail.id) { mutableIntStateOf(100) }
    var darkReaderMode by remember(mail.id, isAppDark, defaultDarkAdapt) {
        mutableStateOf(isAppDark && defaultDarkAdapt)
    }
    var webHeightDp by remember(mail.id, mode, zoomPercent, darkReaderMode) {
        mutableIntStateOf(260)
    }

    val colorScheme = MiuixTheme.colorScheme
    val htmlSurfaceColor = if (darkReaderMode) colorScheme.surfaceContainer else Color.White
    val htmlTextColor = if (darkReaderMode) colorScheme.onSurface else Color(0xFF181818)
    val htmlMutedColor = if (darkReaderMode) colorScheme.onSurfaceVariantSummary else Color(0xFF666666)
    val htmlBorderColor = if (darkReaderMode) colorScheme.outline else Color(0xFFE5E7EB)
    val htmlLinkColor = colorScheme.primary

    val htmlDoc = remember(mail.id, mail.html, zoomPercent, darkReaderMode, htmlSurfaceColor) {
        if (!hasHtml) "" else HtmlMailDocumentBuilder.buildDocument(
            rawHtml = mail.html,
            darkReaderMode = darkReaderMode,
            textColorHex = htmlTextColor.toHexRgb(),
            mutedColorHex = htmlMutedColor.toHexRgb(),
            linkColorHex = htmlLinkColor.toHexRgb(),
            borderColorHex = htmlBorderColor.toHexRgb(),
            backgroundColorHex = htmlSurfaceColor.toHexRgb(),
            zoomPercent = zoomPercent,
        )
    }

    val plainText = remember(mail.id, mail.text, mail.html) {
        MailParser.getMailBodyText(mail).ifBlank { "(无正文内容)" }
    }
    val formattedSource = remember(mail.id, mail.html) {
        mail.html.replace("\r\n", "\n").trim().ifBlank { "(无 HTML 源码)" }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (hasHtml) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MailBodyMode.entries.forEach { item ->
                        CloudChip(
                            label = item.label,
                            selected = mode == item,
                            onClick = { mode = item },
                        )
                    }
                }

                if (mode == MailBodyMode.Html) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isAppDark) {
                            CloudChip(
                                label = if (darkReaderMode) "深色" else "原纸",
                                selected = darkReaderMode,
                                onClick = { darkReaderMode = !darkReaderMode },
                            )
                        }
                        SmallZoomPill(
                            label = "A-",
                            enabled = zoomPercent > 75,
                            onClick = { zoomPercent = (zoomPercent - 15).coerceAtLeast(75) },
                        )
                        SmallZoomPill(
                            label = "$zoomPercent%",
                            enabled = true,
                            onClick = { zoomPercent = 100 },
                        )
                        SmallZoomPill(
                            label = "A+",
                            enabled = zoomPercent < 175,
                            onClick = { zoomPercent = (zoomPercent + 15).coerceAtMost(175) },
                        )
                    }
                }
            }
        }

        when {
            mode == MailBodyMode.Html && hasHtml -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(htmlSurfaceColor)
                        .height(webHeightDp.coerceAtLeast(140).dp),
                ) {
                    key(mail.id, zoomPercent, darkReaderMode) {
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().height(webHeightDp.coerceAtLeast(140).dp),
                            factory = { ctx ->
                                EmbeddedMailWebView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                    setBackgroundColor(AndroidColor.TRANSPARENT)
                                    isVerticalScrollBarEnabled = false
                                    isHorizontalScrollBarEnabled = false
                                    overScrollMode = WebView.OVER_SCROLL_NEVER

                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        loadsImagesAutomatically = true
                                        blockNetworkImage = false
                                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                        useWideViewPort = false
                                        loadWithOverviewMode = false
                                        builtInZoomControls = false
                                        displayZoomControls = false
                                        setSupportZoom(false)
                                        allowFileAccess = false
                                        allowContentAccess = false
                                        cacheMode = WebSettings.LOAD_DEFAULT
                                    }

                                    val bridge = HtmlMailJsBridge { measuredCssHeight ->
                                        // Exact content height from #cloudmail-content-root with NO additive delta
                                        // (prevents any viewport->height resize feedback loop).
                                        val nextDp = measuredCssHeight.coerceIn(140, 12_000)
                                        if (kotlin.math.abs(nextDp - webHeightDp) >= 2) {
                                            webHeightDp = nextDp
                                        }
                                    }
                                    addJavascriptInterface(bridge, HtmlMailDocumentBuilder.JS_BRIDGE_NAME)

                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                        ): Boolean {
                                            val uri = request?.url ?: return false
                                            val scheme = uri.scheme?.lowercase().orEmpty()
                                            if (scheme == "http" || scheme == "https" || scheme == "mailto") {
                                                runCatching {
                                                    ctx.startActivity(
                                                        Intent(Intent.ACTION_VIEW, uri)
                                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    )
                                                }
                                                return true
                                            }
                                            return true
                                        }

                                        override fun shouldInterceptRequest(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                        ): WebResourceResponse? {
                                            val urlStr = request?.url?.toString()?.lowercase().orEmpty()
                                            val isTracker = TRACKING_HOST_KEYWORDS.any { urlStr.contains(it) } ||
                                                (urlStr.startsWith("http://") && urlStr.contains("logtype="))
                                            if (isTracker) {
                                                return WebResourceResponse(
                                                    "image/gif",
                                                    null,
                                                    ByteArrayInputStream(TRANSPARENT_GIF_BYTES),
                                                )
                                            }
                                            return super.shouldInterceptRequest(view, request)
                                        }

                                        override fun onPageCommitVisible(view: WebView?, url: String?) {
                                            super.onPageCommitVisible(view, url)
                                            view?.evaluateJavascript(
                                                "window.__cloudmailReportHeight && window.__cloudmailReportHeight();",
                                                null,
                                            )
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            super.onPageFinished(view, url)
                                            view?.evaluateJavascript(
                                                "window.__cloudmailReportHeight && window.__cloudmailReportHeight();",
                                                null,
                                            )
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?,
                                        ) {
                                            super.onReceivedError(view, request, error)
                                            // Trigger re-measurement if any sub-resource fails
                                            view?.evaluateJavascript(
                                                "window.__cloudmailReportHeight && window.__cloudmailReportHeight();",
                                                null,
                                            )
                                        }
                                    }

                                    loadDataWithBaseURL(
                                        "https://mail.local/",
                                        htmlDoc,
                                        "text/html",
                                        "UTF-8",
                                        null,
                                    )
                                }
                            },
                            update = { view ->
                                val lp = view.layoutParams
                                val targetPx = (webHeightDp.coerceAtLeast(140) * view.resources.displayMetrics.density).toInt()
                                if (lp != null && kotlin.math.abs(lp.height - targetPx) > 2) {
                                    lp.height = targetPx
                                    view.layoutParams = lp
                                }
                            },
                            onRelease = { view ->
                                view.stopLoading()
                                view.removeJavascriptInterface(HtmlMailDocumentBuilder.JS_BRIDGE_NAME)
                                view.destroy()
                            },
                        )
                    }
                }
            }

            mode == MailBodyMode.Source && hasHtml -> {
                CloudCard(modifier = Modifier.fillMaxWidth()) {
                    SelectionContainer {
                        Text(
                            text = formattedSource,
                            modifier = Modifier.padding(14.dp),
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            else -> {
                CloudCard(modifier = Modifier.fillMaxWidth()) {
                    SelectionContainer {
                        Text(
                            text = plainText,
                            modifier = Modifier.padding(16.dp),
                            fontSize = 15.sp,
                            lineHeight = 24.sp,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallZoomPill(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface,
        )
    }
}
