package com.termuxagent.ui.workspace

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.termuxagent.data.workspace.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

private val BgCanvas = Color(0xFF000000)
private val BgBar = Color(0xFF0A0A0A)
private val BgCard = Color(0xFF0A0A0A)
private val BgButton = Color(0xFF161616)
private val BorderSubtle = Color(0xFF1F1F1F)
private val TextPrimary = Color(0xFFFFFFFF)
private val TextSecondary = Color(0xFFA8A8A8)
private val TextMuted = Color(0xFF707070)
private val AccentBlue = Color(0xFFFFFFFF)
private val AccentGreen = Color(0xFFFFFFFF)
private val AccentAmber = Color(0xFFD4D4D8)
private val AccentRed = Color(0xFFEF4444)

private enum class PreviewKind {
    HTML, CSS, JS, SVG, MARKDOWN, JAVA, JSON, TEXT
}

private data class ConsoleLine(
    val level: ConsoleMessage.MessageLevel,
    val message: String,
    val line: Int
)

private fun detectPreviewKind(path: String): PreviewKind {
    return when (path.substringAfterLast('.', "").lowercase(Locale.US)) {
        "html", "htm" -> PreviewKind.HTML
        "css" -> PreviewKind.CSS
        "js", "mjs" -> PreviewKind.JS
        "svg" -> PreviewKind.SVG
        "md", "markdown" -> PreviewKind.MARKDOWN
        "java" -> PreviewKind.JAVA
        "json" -> PreviewKind.JSON
        else -> PreviewKind.TEXT
    }
}

private fun previewBadgeLabel(path: String, kind: PreviewKind): String = when (kind) {
    PreviewKind.HTML -> "HTML LIVE"
    PreviewKind.CSS -> "CSS LIVE"
    PreviewKind.JS -> "JS SANDBOX"
    PreviewKind.SVG -> "SVG"
    PreviewKind.MARKDOWN -> "MARKDOWN"
    PreviewKind.JAVA -> "JAVA BASIC"
    PreviewKind.JSON -> "JSON"
    PreviewKind.TEXT -> path.substringAfterLast('.', "TEXT").uppercase(Locale.US)
}

@Composable
fun CodePreviewSheet(
    target: PreviewTarget,
    onClose: () -> Unit
) {
    val kind = remember(target.path) { detectPreviewKind(target.path) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var showConsole by remember(target.path) { mutableStateOf(kind == PreviewKind.JS) }
    var cssUseIndexHtml by remember(target.path) { mutableStateOf(false) }
    val consoleLogs = remember(target.path) { mutableStateListOf<ConsoleLine>() }

    val siblingIndexHtml = remember(target.path) {
        if (kind == PreviewKind.CSS) {
            runCatching {
                val parent = WorkspaceManager.resolve(target.path).parentFile
                val idx = parent?.let { File(it, "index.html") }
                if (idx != null && idx.exists() && idx.isFile) idx.readText(Charsets.UTF_8) else null
            }.getOrNull()
        } else null
    }

    val errorCount = consoleLogs.count { it.level == ConsoleMessage.MessageLevel.ERROR }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgCanvas)
    ) {
        // ── Top Bar ───────────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgBar)
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(36.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(BgButton)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(9.dp))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = target.path.substringAfterLast('/'),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = previewBadgeLabel(target.path, kind),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentGreen,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(AccentGreen.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = target.path,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (kind == PreviewKind.HTML || kind == PreviewKind.CSS || kind == PreviewKind.JS) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (showConsole) AccentBlue.copy(alpha = 0.16f) else BgButton)
                        .border(
                            1.dp,
                            if (errorCount > 0) AccentRed.copy(alpha = 0.6f)
                            else if (showConsole) AccentBlue.copy(alpha = 0.5f)
                            else BorderSubtle,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable { showConsole = !showConsole }
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = "Toggle console",
                        tint = if (errorCount > 0) AccentRed else if (showConsole) AccentBlue else TextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    if (consoleLogs.isNotEmpty()) {
                        Text(
                            text = "${consoleLogs.size}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = if (errorCount > 0) AccentRed else TextPrimary
                        )
                    }
                }
            }

            if (kind in listOf(PreviewKind.HTML, PreviewKind.CSS, PreviewKind.JS, PreviewKind.SVG, PreviewKind.JAVA)) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(36.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(BgButton)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(9.dp))
                        .clickable {
                            consoleLogs.clear()
                            reloadKey++
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (kind == PreviewKind.JAVA) Icons.Rounded.PlayArrow else Icons.Rounded.Refresh,
                        contentDescription = if (kind == PreviewKind.JAVA) "Run" else "Reload",
                        tint = AccentGreen,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (kind == PreviewKind.CSS && siblingIndexHtml != null) {
            HorizontalDivider(thickness = 1.dp, color = BorderSubtle)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgBar)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Target:",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                ModePill(
                    label = "Style Demo",
                    selected = !cssUseIndexHtml,
                    onClick = { cssUseIndexHtml = false; reloadKey++ }
                )
                ModePill(
                    label = "index.html",
                    selected = cssUseIndexHtml,
                    onClick = { cssUseIndexHtml = true; reloadKey++ }
                )
            }
        }

        HorizontalDivider(thickness = 1.dp, color = BorderSubtle)

        // ── Body ──────────────────────────────────────────────────────────────
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(if (!showConsole) Modifier.navigationBarsPadding() else Modifier)
        ) {
            when (kind) {
                PreviewKind.HTML,
                PreviewKind.CSS,
                PreviewKind.JS,
                PreviewKind.SVG,
                PreviewKind.MARKDOWN -> {
                    WebPreviewPane(
                        target = target,
                        kind = kind,
                        reloadKey = reloadKey,
                        siblingIndexHtml = if (cssUseIndexHtml) siblingIndexHtml else null,
                        onConsole = { log ->
                            if (consoleLogs.size > 200) consoleLogs.removeAt(0)
                            consoleLogs.add(log)
                        }
                    )
                }
                PreviewKind.JAVA -> {
                    JavaPreviewPane(
                        source = target.content,
                        runKey = reloadKey
                    )
                }
                PreviewKind.JSON -> {
                    JsonPreviewPane(source = target.content)
                }
                PreviewKind.TEXT -> {
                    TextCodePreviewPane(
                        path = target.path,
                        source = target.content
                    )
                }
            }
        }

        // ── Collapsible Web Console ───────────────────────────────────────────
        if (showConsole && (kind == PreviewKind.HTML || kind == PreviewKind.CSS || kind == PreviewKind.JS)) {
            HorizontalDivider(thickness = 1.dp, color = BorderSubtle)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 220.dp)
                    .background(BgBar)
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Console (${consoleLogs.size})",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Rounded.ClearAll,
                        contentDescription = "Clear console",
                        tint = TextSecondary,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(18.dp)
                            .clickable { consoleLogs.clear() }
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = BorderSubtle)
                if (consoleLogs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(80.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No console output yet",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = TextMuted
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(consoleLogs) { item ->
                            val color = when (item.level) {
                                ConsoleMessage.MessageLevel.ERROR -> AccentRed
                                ConsoleMessage.MessageLevel.WARNING -> AccentAmber
                                else -> TextPrimary
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(BgCanvas)
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (item.line > 0) ":${item.line}" else "›",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextMuted
                                )
                                SelectionContainer {
                                    Text(
                                        text = item.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = color
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontFamily = FontFamily.Monospace,
        color = if (selected) AccentBlue else TextSecondary,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) AccentBlue.copy(alpha = 0.16f) else BgButton)
            .border(1.dp, if (selected) AccentBlue.copy(alpha = 0.5f) else BorderSubtle, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebPreviewPane(
    target: PreviewTarget,
    kind: PreviewKind,
    reloadKey: Int,
    siblingIndexHtml: String?,
    onConsole: (ConsoleLine) -> Unit
) {
    val ctx = LocalContext.current
    val baseUrl = remember(target.path) {
        runCatching {
            val dir = WorkspaceManager.resolve(target.path).parentFile ?: WorkspaceManager.root
            Uri.fromFile(dir).toString().trimEnd('/') + "/"
        }.getOrElse { "about:blank" }
    }

    val htmlPayload = remember(target.content, kind, siblingIndexHtml, reloadKey) {
        buildHtmlPayload(target.content, kind, siblingIndexHtml)
    }

    val webView = remember {
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    return false
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
                    if (cm != null) {
                        onConsole(
                            ConsoleLine(
                                level = cm.messageLevel(),
                                message = cm.message(),
                                line = cm.lineNumber()
                            )
                        )
                    }
                    return true
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }

    AndroidView(
        factory = { webView },
        update = { wv ->
            val bg = if (kind == PreviewKind.HTML || (kind == PreviewKind.CSS && siblingIndexHtml != null)) {
                android.graphics.Color.WHITE
            } else {
                0xFF000000.toInt()
            }
            wv.setBackgroundColor(bg)
            wv.loadDataWithBaseURL(baseUrl, htmlPayload, "text/html", "UTF-8", null)
        },
        modifier = Modifier.fillMaxSize()
    )
}

private fun buildHtmlPayload(
    content: String,
    kind: PreviewKind,
    siblingIndexHtml: String?
): String {
    val errorHook = """
        <script>
        window.addEventListener('error', function(e) {
            console.error((e.message || 'Script error') + (e.lineno ? ' (line ' + e.lineno + ')' : ''));
        });
        window.addEventListener('unhandledrejection', function(e) {
            console.error('Unhandled Promise rejection: ' + (e.reason && e.reason.message ? e.reason.message : e.reason));
        });
        </script>
    """.trimIndent()

    return when (kind) {
        PreviewKind.HTML -> {
            val headMatch = Regex("(?i)<head[^>]*>").find(content)
            if (headMatch != null) {
                val end = headMatch.range.last + 1
                content.substring(0, end) + "\n" + errorHook + "\n" + content.substring(end)
            } else {
                "$errorHook\n$content"
            }
        }
        PreviewKind.CSS -> {
            if (siblingIndexHtml != null) {
                val injectedStyle = "<style>\n$content\n</style>"
                if (siblingIndexHtml.contains("</head>", ignoreCase = true)) {
                    Regex("(?i)</head>").replaceFirst(
                        siblingIndexHtml,
                        Regex.escapeReplacement("$errorHook\n$injectedStyle\n</head>")
                    )
                } else {
                    "$errorHook\n$injectedStyle\n$siblingIndexHtml"
                }
            } else {
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                  <style>
                    body { margin: 0; padding: 20px; font-family: system-ui, -apple-system, sans-serif; background: #000000; color: #F5F5F5; }
                  </style>
                  <style>$content</style>
                </head>
                <body>
                  <header class="header">
                    <h1>CSS Live Preview</h1>
                    <p class="subtitle">Your stylesheet is applied to these sample HTML elements.</p>
                  </header>
                  <main class="container">
                    <section class="card">
                      <h2>Typography &amp; Links</h2>
                      <p>Regular paragraph text with <strong>bold emphasis</strong>, <em>italics</em>, <code>inline code</code>, and a <a href="#demo">sample link</a>.</p>
                      <div class="row" style="display:flex;gap:10px;flex-wrap:wrap;margin-top:12px;">
                        <button class="btn primary" type="button">Primary Action</button>
                        <button class="btn secondary" type="button">Secondary</button>
                      </div>
                    </section>
                    <section class="card" style="margin-top:16px;">
                      <h3>Form &amp; List Elements</h3>
                      <input type="text" placeholder="Sample input field" style="margin-bottom:10px;" />
                      <ul>
                        <li>First styled list item</li>
                        <li>Second styled list item</li>
                        <li>Third styled list item</li>
                      </ul>
                    </section>
                    <div class="box" style="margin-top:16px;">Generic <code>.box</code> container</div>
                  </main>
                </body>
                </html>
                """.trimIndent()
            }
        }
        PreviewKind.JS -> {
            val safeJs = content.replace("</script>", "<\\/script>")
            """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <style>
                body { margin: 0; padding: 16px; background: #000000; color: #FFFFFF; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 13px; line-height: 1.5; }
                .dom-title { color: #A8A8A8; font-size: 11px; letter-spacing: 0.08em; text-transform: uppercase; margin-bottom: 8px; }
                #app, #root { padding: 12px; border: 1px solid #1F1F1F; border-radius: 10px; background: #0A0A0A; min-height: 48px; }
                .log-box { margin-top: 14px; }
                .log-item { padding: 6px 10px; border-radius: 6px; background: #0A0A0A; border: 1px solid #1F1F1F; margin-bottom: 6px; white-space: pre-wrap; word-break: break-word; }
                .log-err { color: #EF4444; border-left: 3px solid #EF4444; }
                .log-warn { color: #D4D4D8; border-left: 3px solid #A8A8A8; }
                .log-ok { color: #FFFFFF; border-left: 3px solid #FFFFFF; }
              </style>
              <script>
                (function(){
                  const origLog = console.log, origWarn = console.warn, origErr = console.error, origInfo = console.info;
                  function appendDomLog(cls, args) {
                    const box = document.getElementById('__js_logs');
                    if (!box) return;
                    const div = document.createElement('div');
                    div.className = 'log-item ' + cls;
                    div.textContent = Array.from(args).map(a => {
                      if (typeof a === 'object') { try { return JSON.stringify(a, null, 2); } catch(e) { return String(a); } }
                      return String(a);
                    }).join(' ');
                    box.appendChild(div);
                  }
                  console.log = function(){ appendDomLog('log-ok', arguments); origLog.apply(console, arguments); };
                  console.info = function(){ appendDomLog('log-ok', arguments); origInfo.apply(console, arguments); };
                  console.warn = function(){ appendDomLog('log-warn', arguments); origWarn.apply(console, arguments); };
                  console.error = function(){ appendDomLog('log-err', arguments); origErr.apply(console, arguments); };
                  window.addEventListener('error', function(e){
                    appendDomLog('log-err', [(e.message || 'Error') + (e.lineno ? ' (line ' + e.lineno + ')' : '')]);
                  });
                })();
              </script>
            </head>
            <body>
              <div class="dom-title">DOM Output (#app / #root)</div>
              <div id="app"></div>
              <div id="root" style="margin-top:8px;"></div>
              <div class="log-box">
                <div class="dom-title">Execution Output</div>
                <div id="__js_logs"></div>
              </div>
              <script>
                try {
                  $safeJs
                } catch (err) {
                  console.error(err && err.stack ? err.stack : String(err));
                }
              </script>
            </body>
            </html>
            """.trimIndent()
        }
        PreviewKind.SVG -> {
            """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <style>
                html, body { margin: 0; height: 100%; background: #000000; display: flex; align-items: center; justify-content: center; }
                svg { max-width: 94vw; max-height: 90vh; }
              </style>
            </head>
            <body>$content</body>
            </html>
            """.trimIndent()
        }
        PreviewKind.MARKDOWN -> {
            val parser = Parser.builder().extensions(listOf(TablesExtension.create())).build()
            val doc = parser.parse(content)
            val bodyHtml = HtmlRenderer.builder().extensions(listOf(TablesExtension.create())).build().render(doc)
            """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <style>
                body { margin: 0; padding: 18px; background: #000000; color: #E5E5E5; font-family: system-ui, -apple-system, sans-serif; line-height: 1.6; }
                h1, h2, h3 { color: #FFFFFF; border-bottom: 1px solid #1F1F1F; padding-bottom: 6px; }
                a { color: #FFFFFF; text-decoration: underline; }
                code { background: #161616; padding: 2px 6px; border-radius: 5px; font-family: ui-monospace, monospace; font-size: 0.9em; }
                pre { background: #0A0A0A; padding: 12px; border-radius: 8px; border: 1px solid #1F1F1F; overflow-x: auto; }
                pre code { background: transparent; padding: 0; }
                blockquote { border-left: 3px solid #FFFFFF; margin: 12px 0; padding: 4px 12px; color: #A8A8A8; }
                table { border-collapse: collapse; width: 100%; margin: 12px 0; }
                th, td { border: 1px solid #1F1F1F; padding: 8px 10px; text-align: left; }
                th { background: #0A0A0A; }
              </style>
            </head>
            <body>$bodyHtml</body>
            </html>
            """.trimIndent()
        }
        else -> content
    }
}

@Composable
private fun JavaPreviewPane(
    source: String,
    runKey: Int
) {
    var result by remember { mutableStateOf<JavaRunResult?>(null) }

    LaunchedEffect(source, runKey) {
        result = withContext(Dispatchers.Default) {
            JavaBasicRunner.run(source)
        }
    }

    val res = result
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Basic in-app Java runner (supports main, variables, loops, conditionals, Math, String methods & System.out).",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )

        if (res != null) {
            // Console output card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(BgCard)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (res.errors.isEmpty()) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = if (res.errors.isEmpty()) AccentGreen else AccentRed,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (res.errors.isEmpty()) "Output (${res.stepsExecuted} steps)" else "Completed with notes",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }

                SelectionContainer {
                    Text(
                        text = res.output.ifEmpty { "(no System.out output)" },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = if (res.output.isEmpty()) TextMuted else AccentGreen,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(BgCanvas)
                            .padding(10.dp)
                    )
                }

                for (err in res.errors) {
                    SelectionContainer {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = AccentRed,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(AccentRed.copy(alpha = 0.1f))
                                .padding(10.dp)
                        )
                    }
                }
            }

            // Structure summary card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(BgCard)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Detected Structure",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                StructureRow("Classes", res.classes.ifEmpty { listOf("None") }.joinToString(", "))
                StructureRow("Methods", res.methods.ifEmpty { listOf("None") }.joinToString(", "))
                if (res.imports.isNotEmpty()) {
                    StructureRow("Imports", res.imports.joinToString(", "))
                }
            }
        }
    }
}

@Composable
private fun StructureRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = AccentBlue
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = TextSecondary
        )
    }
}

@Composable
private fun JsonPreviewPane(source: String) {
    val parsed = remember(source) {
        runCatching {
            val trimmed = source.trim()
            val pretty = when {
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                else -> error("JSON must start with { or [")
            }
            pretty to null as String?
        }.getOrElse { e ->
            source to (e.message ?: "Invalid JSON")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val err = parsed.second
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (err == null) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = if (err == null) AccentGreen else AccentRed,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = err ?: "Valid JSON (formatted)",
                style = MaterialTheme.typography.labelMedium,
                color = if (err == null) AccentGreen else AccentRed
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(BgCard)
                .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            SelectionContainer {
                Text(
                    text = parsed.first,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = TextPrimary,
                    lineHeight = 20.sp
                )
            }
        }
    }
}

@Composable
private fun TextCodePreviewPane(path: String, source: String) {
    val lines = remember(source) { source.lines().size }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Read-only preview · $lines lines · ${source.toByteArray().size} bytes",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = TextSecondary
        )
        Spacer(Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(BgCard)
                .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            SelectionContainer {
                Text(
                    text = source.ifEmpty { "// Empty file ($path)" },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = if (source.isEmpty()) TextMuted else TextPrimary,
                    lineHeight = 20.sp
                )
            }
        }
    }
}
