package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.DetectedMediaCandidate
import java.util.UUID

private class VenushanMediaJsBridge(
    private val onMediaFound: (String, String, String) -> Unit
) {
    @JavascriptInterface
    fun onMediaDetected(url: String, title: String, mime: String) {
        if (url.startsWith("http")) {
            onMediaFound(url, title, mime)
        }
    }
}

private data class BrowserTabItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Tab",
    val url: String = "",
    val progress: Int = 0,
    val rendererCrashed: Boolean = false,
    val generation: Int = 0
)

private data class BrowserSiteTile(
    val name: String,
    val subtitle: String,
    val url: String
)

private fun safelyDestroyWebView(webView: WebView?) {
    if (webView == null) return
    runCatching {
        webView.stopLoading()
        webView.removeJavascriptInterface("VenushanBridge")
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    detectedMedia: List<DetectedMediaCandidate>,
    onMediaDetected: (DetectedMediaCandidate) -> Unit,
    onClearDetectedMedia: () -> Unit,
    onDownloadCandidate: (String, String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val defaultGoogleUrl = "https://www.google.com"
    val tabs = remember { mutableStateListOf(BrowserTabItem(title = "Google", url = defaultGoogleUrl)) }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val webViews = remember { mutableMapOf<String, WebView>() }

    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
    var addressInput by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var showMediaSheet by remember { mutableStateOf(false) }

    val siteTiles = remember {
        listOf(
            BrowserSiteTile("Google", "Default Search", "https://www.google.com"),
            BrowserSiteTile("Internet Archive", "Open Video & Audio", "https://archive.org"),
            BrowserSiteTile("Wikimedia Commons", "Free HD Media", "https://commons.wikimedia.org"),
            BrowserSiteTile("GitHub", "Releases & Archives", "https://github.com"),
            BrowserSiteTile("YouTube", "Video Platform", "https://m.youtube.com"),
            BrowserSiteTile("Instagram", "Reels & Media", "https://www.instagram.com"),
            BrowserSiteTile("TikTok", "Short Videos", "https://www.tiktok.com"),
            BrowserSiteTile("X (Twitter)", "Social Clips", "https://x.com"),
            BrowserSiteTile("Reddit", "Media Threads", "https://www.reddit.com")
        )
    }

    val mediaExtRegex = remember {
        Regex(""".*\.(mp4|webm|mkv|mov|mp3|m4a|aac|flac|wav|ogg|zip|pdf|apk)(\?.*)?$""", RegexOption.IGNORE_CASE)
    }

    fun updateTab(tabId: String, transform: (BrowserTabItem) -> BrowserTabItem) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx >= 0) {
            tabs[idx] = transform(tabs[idx])
        }
    }

    fun createWebViewForTab(tabId: String, initialUrl: String): WebView {
        return WebView(context).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            }
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                settings.safeBrowsingEnabled = false
            }
            addJavascriptInterface(
                VenushanMediaJsBridge { url, title, mime ->
                    onMediaDetected(
                        DetectedMediaCandidate(
                            url = url,
                            title = title.ifBlank { "Detected Web Media" },
                            mimeType = mime.ifBlank { "video/mp4" },
                            qualityLabel = "Auto-Detected"
                        )
                    )
                },
                "VenushanBridge"
            )
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    updateTab(tabId) { it.copy(progress = newProgress) }
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    val clean = title?.trim().orEmpty()
                    if (clean.isNotBlank()) {
                        updateTab(tabId) {
                            it.copy(title = if (it.url.isBlank()) "Home" else clean.take(20))
                        }
                    }
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    if (!url.isNullOrBlank() && url != "about:blank") {
                        val hostLabel = Uri.parse(url).host?.removePrefix("www.") ?: "Page"
                        updateTab(tabId) { it.copy(url = url, title = hostLabel.take(20)) }
                        if (tabId == activeTabId) {
                            addressInput = url
                            onClearDetectedMedia()
                        }
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val u = request?.url?.toString().orEmpty()
                    if (mediaExtRegex.matches(u)) {
                        onMediaDetected(
                            DetectedMediaCandidate(
                                url = u,
                                title = u.substringAfterLast('/').substringBefore('?').ifBlank { "Downloadable File" },
                                mimeType = "application/octet-stream",
                                qualityLabel = "Direct Link"
                            )
                        )
                        showMediaSheet = true
                        return true
                    }
                    return false
                }

                override fun onLoadResource(view: WebView?, url: String?) {
                    val u = url.orEmpty()
                    if (u.length < 600 && mediaExtRegex.matches(u)) {
                        onMediaDetected(
                            DetectedMediaCandidate(
                                url = u,
                                title = u.substringAfterLast('/').substringBefore('?').ifBlank { "Detected Stream" },
                                mimeType = "video/mp4",
                                qualityLabel = "Stream Sniffed"
                            )
                        )
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (url.isNullOrBlank() || url == "about:blank") return
                    // Debounced media scan (runs once after load + throttled mutations to prevent SPA DOM storms)
                    val jsScanner = """
                        (function() {
                          try {
                            if (window.__venushanInstalled) return;
                            window.__venushanInstalled = true;
                            var seen = {};
                            var scan = function() {
                              var title = document.title || 'Web Media';
                              document.querySelectorAll('video, audio, source').forEach(function(el) {
                                var src = el.currentSrc || el.src || '';
                                if (src && src.startsWith('http') && !seen[src]) {
                                  seen[src] = true;
                                  VenushanBridge.onMediaDetected(src, title, el.tagName === 'AUDIO' ? 'audio/mp4' : 'video/mp4');
                                }
                              });
                            };
                            setTimeout(scan, 600);
                            var timer = null;
                            if (document.body) {
                              new MutationObserver(function() {
                                if (timer) return;
                                timer = setTimeout(function() { timer = null; scan(); }, 1500);
                              }).observe(document.body, { childList: true, subtree: true });
                            }
                          } catch(e) {}
                        })();
                    """.trimIndent()
                    view?.evaluateJavascript(jsScanner, null)
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    updateTab(tabId) { it.copy(rendererCrashed = true, progress = 0) }
                    webViews.remove(tabId)
                    safelyDestroyWebView(view)
                    return true
                }
            }
            setDownloadListener { url, _, _, mimeType, _ ->
                if (url.startsWith("http")) {
                    onMediaDetected(
                        DetectedMediaCandidate(
                            url = url,
                            title = url.substringAfterLast('/').substringBefore('?').ifBlank { "Web Download" },
                            mimeType = mimeType ?: "application/octet-stream",
                            qualityLabel = "Browser Download"
                        )
                    )
                    showMediaSheet = true
                }
            }
            if (initialUrl.isNotBlank()) {
                loadUrl(initialUrl)
            }
        }
    }

    fun getOrCreateWebView(tab: BrowserTabItem): WebView {
        return webViews[tab.id] ?: createWebViewForTab(tab.id, tab.url).also {
            webViews[tab.id] = it
        }
    }

    fun navigateTab(tab: BrowserTabItem, rawTarget: String) {
        val target = rawTarget.trim()
        val normalized = when {
            target.isBlank() || target == "venushan://home" -> defaultGoogleUrl
            target.startsWith("http://") || target.startsWith("https://") -> target
            target.contains(".") && !target.contains(" ") -> "https://$target"
            else -> "https://www.google.com/search?q=${Uri.encode(target)}"
        }

        addressInput = normalized
        val hostLabel = Uri.parse(normalized).host?.removePrefix("www.") ?: "Page"

        if (tab.rendererCrashed) {
            updateTab(tab.id) {
                it.copy(
                    url = normalized,
                    title = hostLabel.take(20),
                    rendererCrashed = false,
                    generation = it.generation + 1
                )
            }
            return
        }

        val existingWv = webViews[tab.id]
        updateTab(tab.id) { it.copy(url = normalized, title = hostLabel.take(20), rendererCrashed = false) }
        existingWv?.loadUrl(normalized)
    }

    fun openNewTab(initialUrl: String = defaultGoogleUrl) {
        val label = Uri.parse(initialUrl).host?.removePrefix("www.") ?: "Google"
        val newTab = BrowserTabItem(
            title = if (initialUrl == defaultGoogleUrl) "Google" else label.take(20),
            url = initialUrl
        )
        tabs.add(newTab)
        activeTabId = newTab.id
        addressInput = initialUrl
        onClearDetectedMedia()
    }

    fun closeTab(tabId: String) {
        safelyDestroyWebView(webViews.remove(tabId))
        if (tabs.size <= 1) {
            val fresh = BrowserTabItem(title = "Google", url = defaultGoogleUrl)
            tabs.clear()
            tabs.add(fresh)
            activeTabId = fresh.id
            addressInput = defaultGoogleUrl
            onClearDetectedMedia()
            return
        }
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx >= 0) {
            tabs.removeAt(idx)
            if (activeTabId == tabId) {
                val nextTab = tabs[idx.coerceAtMost(tabs.lastIndex)]
                activeTabId = nextTab.id
                addressInput = nextTab.url
                onClearDetectedMedia()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViews.values.forEach { wv -> safelyDestroyWebView(wv) }
            webViews.clear()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(tonalElevation = 2.dp, color = MaterialTheme.colorScheme.surface) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            tabs.forEachIndexed { index, tab ->
                                val isSelected = tab.id == activeTab.id
                                Surface(
                                    onClick = {
                                        activeTabId = tab.id
                                        addressInput = tab.url
                                        onClearDetectedMedia()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                    border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                    else null,
                                    modifier = Modifier.testTag("browser_tab_$index")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                                    ) {
                                        Text(
                                            text = tab.title,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (isSelected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        IconButton(
                                            onClick = { closeTab(tab.id) },
                                            modifier = Modifier
                                                .size(36.dp)
                                                .minimumInteractiveComponentSize()
                                                .testTag("close_tab_button_$index")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Close tab ${tab.title}",
                                                modifier = Modifier.size(16.dp),
                                                tint = if (isSelected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        FilledTonalIconButton(
                            onClick = { openNewTab() },
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("new_tab_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Open new browser tab"
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val activeWv = webViews[activeTab.id]
                        IconButton(
                            onClick = {
                                if (activeWv != null && activeWv.canGoBack()) {
                                    activeWv.goBack()
                                } else if (activeTab.url.isNotBlank()) {
                                    navigateTab(activeTab, "venushan://home")
                                }
                            },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                        IconButton(
                            onClick = {
                                if (activeWv != null && activeWv.canGoForward()) {
                                    activeWv.goForward()
                                }
                            },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Forward")
                        }
                        OutlinedTextField(
                            value = addressInput,
                            onValueChange = { addressInput = it },
                            placeholder = { Text("Enter URL or search...") },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(
                                onGo = { navigateTab(activeTab, addressInput) }
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("browser_url_bar")
                        )
                        IconButton(
                            onClick = {
                                if (activeTab.url.isBlank()) {
                                    navigateTab(activeTab, "venushan://home")
                                } else if (activeTab.rendererCrashed) {
                                    updateTab(activeTab.id) {
                                        it.copy(rendererCrashed = false, generation = it.generation + 1)
                                    }
                                } else {
                                    activeWv?.reload()
                                }
                            },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Reload page")
                        }
                    }

                    AnimatedVisibility(visible = activeTab.progress in 1..99) {
                        LinearProgressIndicator(
                            progress = { activeTab.progress / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                                .height(3.dp)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AssistChip(
                            onClick = { navigateTab(activeTab, defaultGoogleUrl) },
                            leadingIcon = { Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Home") }
                        )
                        siteTiles.forEach { site ->
                            AssistChip(
                                onClick = { navigateTab(activeTab, site.url) },
                                label = { Text(site.name) }
                            )
                        }
                    }
                }
            }

            when {
                activeTab.url.isBlank() -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = "Venushan Smart Browser",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Open multiple tabs, browse seamlessly, and auto-detect downloadable media links (.mp4, .m4a, .mp3, .webm, .zip, .pdf) with one tap.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 150.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 96.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(siteTiles) { site ->
                                Surface(
                                    onClick = { navigateTab(activeTab, site.url) },
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Icon(
                                            imageVector = Icons.Rounded.Public,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(site.name, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            text = site.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                activeTab.rendererCrashed -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Browser renderer was reset by system memory manager",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Button(
                                onClick = {
                                    updateTab(activeTab.id) {
                                        it.copy(rendererCrashed = false, generation = it.generation + 1)
                                    }
                                }
                            ) {
                                Text("Reload Tab")
                            }
                            if (activeTab.url.startsWith("http")) {
                                FilledTonalButton(
                                    onClick = { onDownloadCandidate(activeTab.url, null) }
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Extract Media Directly via Turbo Engine")
                                }
                            }
                        }
                    }
                }

                else -> {
                    key(activeTab.id, activeTab.generation) {
                        val activeWv = remember(activeTab.id, activeTab.generation) {
                            getOrCreateWebView(activeTab)
                        }
                        AndroidView(
                            factory = { activeWv },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                    }
                }
            }
        }

        if (detectedMedia.isNotEmpty()) {
            FloatingActionButton(
                onClick = { showMediaSheet = true },
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 18.dp, bottom = 92.dp)
                    .testTag("media_detected_fab")
            ) {
                BadgedBox(
                    badge = { Badge { Text("${detectedMedia.size}") } },
                    modifier = Modifier.padding(horizontal = 14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = "Media detected")
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Download Media", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        if (showMediaSheet) {
            ModalBottomSheet(onDismissRequest = { showMediaSheet = false }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Text("Media Links Auto-Detected", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "Want to download with Venushan Turbo Engine?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(detectedMedia, key = { it.url }) { item ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(14.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${item.qualityLabel} • ${item.mimeType}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Button(
                                        onClick = {
                                            onDownloadCandidate(item.url, item.title)
                                            showMediaSheet = false
                                        }
                                    ) {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Get")
                                    }
                                }
                            }
                        }
                    }
                    if (addressInput.startsWith("http")) {
                        Spacer(modifier = Modifier.height(12.dp))
                        FilledTonalButton(
                            onClick = {
                                onDownloadCandidate(addressInput, null)
                                showMediaSheet = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Extract & Download Current Page URL")
                        }
                    }
                    Spacer(modifier = Modifier.height(22.dp))
                }
            }
        }
    }
}
