package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.VenushanApp
import com.example.data.model.ConversionFormat
import com.example.data.model.DetectedMediaCandidate
import com.example.data.model.DownloadEntity
import com.example.data.model.DownloadStatus
import com.example.data.model.MediaCategory
import com.example.data.model.ProbedMediaInfo
import com.example.data.model.TransferLogEntity
import com.example.data.prefs.AppSettings
import com.example.engine.NetworkSpeedTestState
import com.example.engine.OvenBellSoundPlayer
import com.example.network.LanDevice
import com.example.network.PeerRemoteFile
import com.example.network.SmbProbeResult
import com.example.network.WifiServerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

sealed class ProbeUiState {
    data object Idle : ProbeUiState()
    data class Probing(val url: String) : ProbeUiState()
    data class Ready(val info: ProbedMediaInfo) : ProbeUiState()
    data class Error(val message: String) : ProbeUiState()
}

data class PeerSessionState(
    val peerIp: String = "",
    val port: Int = 8787,
    val pin: String = "",
    val token: String = "",
    val files: List<PeerRemoteFile> = emptyList(),
    val statusMessage: String = ""
)

data class BrowserTabItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Google",
    val url: String = DEFAULT_BROWSER_URL,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val rendererCrashed: Boolean = false,
    val generation: Int = 0
) {
    companion object {
        const val DEFAULT_BROWSER_URL = "https://www.google.com"
    }
}

class VenushanViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as VenushanApp

    val downloads: StateFlow<List<DownloadEntity>> = app.database.downloadDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val transferLogs: StateFlow<List<TransferLogEntity>> = app.database.transferLogDao().observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AppSettings> = app.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val totalActiveSpeed: StateFlow<Long> = app.downloadEngine.totalActiveSpeed
    val speedTestState: StateFlow<NetworkSpeedTestState> = app.networkSpeedTester.state
    val wifiServerState: StateFlow<WifiServerState> = app.wifiWebServer.serverState
    val discoveredDevices: StateFlow<List<LanDevice>> = app.smbLanClient.discoveredDevices
    val isScanningLan: StateFlow<Boolean> = app.smbLanClient.isScanning
    val peerTelemetry = app.smbLanClient.transferTelemetry

    private val _probeState = MutableStateFlow<ProbeUiState>(ProbeUiState.Idle)
    val probeState: StateFlow<ProbeUiState> = _probeState.asStateFlow()

    private val _clipboardDetectedUrl = MutableStateFlow<String?>(null)
    val clipboardDetectedUrl: StateFlow<String?> = _clipboardDetectedUrl.asStateFlow()

    private val _browserDetectedMedia = MutableStateFlow<List<DetectedMediaCandidate>>(emptyList())
    val browserDetectedMedia: StateFlow<List<DetectedMediaCandidate>> = _browserDetectedMedia.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _conversionBusy = MutableStateFlow(false)
    val conversionBusy: StateFlow<Boolean> = _conversionBusy.asStateFlow()

    private val _smbProbeResult = MutableStateFlow<SmbProbeResult?>(null)
    val smbProbeResult: StateFlow<SmbProbeResult?> = _smbProbeResult.asStateFlow()

    private val _peerSession = MutableStateFlow(PeerSessionState())
    val peerSession: StateFlow<PeerSessionState> = _peerSession.asStateFlow()

    // Temporary in-memory browser session preserved while switching app screens; wiped on app close
    private val initialBrowserTab = BrowserTabItem(title = "Google", url = BrowserTabItem.DEFAULT_BROWSER_URL)
    private val _browserTabs = MutableStateFlow(listOf(initialBrowserTab))
    val browserTabs: StateFlow<List<BrowserTabItem>> = _browserTabs.asStateFlow()

    private val _activeBrowserTabId = MutableStateFlow(initialBrowserTab.id)
    val activeBrowserTabId: StateFlow<String> = _activeBrowserTabId.asStateFlow()

    val browserWebViews: MutableMap<String, WebView> = mutableMapOf()

    private var lastHandledClipboard: String? = null

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    // Network Speed Test controls
    fun toggleSpeedTest() = app.networkSpeedTester.toggleStartStop()
    fun refreshNetworkInfo() = app.networkSpeedTester.refreshNetworkInfo()

    // Browser session controls (preserved across bottom-tab navigation, removed on app close)
    fun setActiveBrowserTab(tabId: String) {
        _activeBrowserTabId.value = tabId
        clearBrowserDetectedMedia()
    }

    fun updateBrowserTab(tabId: String, transform: (BrowserTabItem) -> BrowserTabItem) {
        _browserTabs.value = _browserTabs.value.map { tab ->
            if (tab.id == tabId) transform(tab) else tab
        }
    }

    fun openNewBrowserTab(initialUrl: String = BrowserTabItem.DEFAULT_BROWSER_URL): BrowserTabItem {
        val label = Uri.parse(initialUrl).host?.removePrefix("www.") ?: "Google"
        val newTab = BrowserTabItem(
            title = if (initialUrl == BrowserTabItem.DEFAULT_BROWSER_URL) "Google" else label.take(20),
            url = initialUrl
        )
        _browserTabs.value = _browserTabs.value + newTab
        _activeBrowserTabId.value = newTab.id
        clearBrowserDetectedMedia()
        return newTab
    }

    fun closeBrowserTab(tabId: String) {
        destroySingleWebView(browserWebViews.remove(tabId))
        val current = _browserTabs.value
        if (current.size <= 1) {
            val fresh = BrowserTabItem(title = "Google", url = BrowserTabItem.DEFAULT_BROWSER_URL)
            _browserTabs.value = listOf(fresh)
            _activeBrowserTabId.value = fresh.id
            clearBrowserDetectedMedia()
            return
        }
        val idx = current.indexOfFirst { it.id == tabId }
        if (idx >= 0) {
            val remaining = current.toMutableList().apply { removeAt(idx) }
            _browserTabs.value = remaining
            if (_activeBrowserTabId.value == tabId) {
                _activeBrowserTabId.value = remaining[idx.coerceAtMost(remaining.lastIndex)].id
                clearBrowserDetectedMedia()
            }
        }
    }

    fun detachAllWebViewsFromParents() {
        browserWebViews.values.forEach { wv ->
            runCatching { (wv.parent as? ViewGroup)?.removeView(wv) }
        }
    }

    fun destroySingleWebView(webView: WebView?) {
        if (webView == null) return
        runCatching {
            webView.stopLoading()
            webView.removeJavascriptInterface("VenushanBridge")
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.clearHistory()
            webView.clearFormData()
            webView.clearCache(true)
            webView.destroy()
        }
    }

    fun clearBrowserSessionAndCacheOnClose() {
        browserWebViews.values.toList().forEach { wv -> destroySingleWebView(wv) }
        browserWebViews.clear()
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
        runCatching {
            WebStorage.getInstance().deleteAllData()
        }
        val fresh = BrowserTabItem(title = "Google", url = BrowserTabItem.DEFAULT_BROWSER_URL)
        _browserTabs.value = listOf(fresh)
        _activeBrowserTabId.value = fresh.id
        clearBrowserDetectedMedia()
    }

    override fun onCleared() {
        app.networkSpeedTester.stopSpeedTest()
        clearBrowserSessionAndCacheOnClose()
        super.onCleared()
    }

    fun inspectUrlForPrompt(rawUrl: String) {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            _probeState.value = ProbeUiState.Probing(trimmed)
            runCatching {
                app.probeExtractor.probeUrl(trimmed)
            }.onSuccess { info ->
                _probeState.value = ProbeUiState.Ready(info)
            }.onFailure { err ->
                _probeState.value = ProbeUiState.Error(err.message ?: "Failed to inspect URL")
            }
        }
    }

    fun dismissProbePrompt() {
        _probeState.value = ProbeUiState.Idle
    }

    fun confirmAndStartDownload(
        url: String,
        customFileName: String? = null,
        segments: Int? = null,
        customUserAgent: String = "",
        customReferer: String = ""
    ) {
        viewModelScope.launch {
            app.downloadEngine.enqueueDownload(
                rawUrl = url,
                preferredFileName = customFileName,
                segmentOverride = segments,
                customUserAgent = customUserAgent,
                customReferer = customReferer
            )
            _probeState.value = ProbeUiState.Idle
            _statusBanner.value = "Download started with high-speed multi-segment engine"
        }
    }

    fun onClipboardTextChecked(text: String?) {
        if (!settings.value.clipboardAutoDetect) return
        val candidate = text?.trim().orEmpty()
        if (candidate.isNotBlank() &&
            candidate != lastHandledClipboard &&
            app.probeExtractor.isLikelyUrl(candidate)
        ) {
            lastHandledClipboard = candidate
            _clipboardDetectedUrl.value = candidate
        }
    }

    fun dismissClipboardPrompt() {
        _clipboardDetectedUrl.value = null
    }

    fun reportBrowserDetectedMedia(candidate: DetectedMediaCandidate) {
        val current = _browserDetectedMedia.value
        if (current.none { it.url == candidate.url }) {
            _browserDetectedMedia.value = (listOf(candidate) + current).take(12)
        }
    }

    fun clearBrowserDetectedMedia() {
        _browserDetectedMedia.value = emptyList()
    }

    fun pauseDownload(id: String) = app.downloadEngine.pauseDownload(id)
    fun resumeDownload(id: String) = app.downloadEngine.resumeDownload(id)
    fun pauseAllDownloads() = app.downloadEngine.pauseAll()
    fun deleteDownload(id: String) = app.downloadEngine.cancelAndDelete(id, deleteFile = true)

    fun clearCompletedDownloads() {
        viewModelScope.launch {
            app.database.downloadDao().clearCompleted()
        }
    }

    fun convertFile(entity: DownloadEntity, format: ConversionFormat, quality: Int = 92) {
        if (entity.localPath.isBlank()) {
            _statusBanner.value = "File path unavailable for conversion."
            return
        }
        viewModelScope.launch {
            _conversionBusy.value = true
            val src = File(entity.localPath)
            val outDir = app.downloadEngine.getCategoryDir(
                when (format) {
                    ConversionFormat.AUDIO_M4A -> MediaCategory.AUDIO
                    ConversionFormat.IMAGE_PNG, ConversionFormat.IMAGE_JPEG, ConversionFormat.IMAGE_WEBP -> MediaCategory.IMAGE
                    ConversionFormat.ARCHIVE_ZIP -> MediaCategory.ARCHIVE
                    ConversionFormat.UNZIP_ARCHIVE -> MediaCategory.OTHER
                }
            )
            val res = app.converterEngine.convert(src, format, outDir, quality)
            _conversionBusy.value = false
            res.onSuccess { conv ->
                if (conv.outputFile.isFile) {
                    val mime = app.probeExtractor.guessMimeFromName(conv.outputFile.name)
                    val newEntity = DownloadEntity(
                        id = UUID.randomUUID().toString(),
                        url = "local://converted/${entity.id}",
                        fileName = conv.outputFile.name,
                        mimeType = mime,
                        category = com.example.data.model.FormatUtils.categorize(conv.outputFile.name, mime),
                        totalBytes = conv.outputFile.length(),
                        downloadedBytes = conv.outputFile.length(),
                        status = DownloadStatus.COMPLETED,
                        segmentCount = 1,
                        localPath = conv.outputFile.absolutePath,
                        sha256 = conv.sha256,
                        sourcePlatform = "Format Converter",
                        completedAt = System.currentTimeMillis()
                    )
                    app.database.downloadDao().upsert(newEntity)
                }
                if (settings.value.ovenBellEnabled) {
                    OvenBellSoundPlayer.playBell()
                }
                _statusBanner.value = "${conv.summary} (Saved in Vault)"
            }.onFailure { e ->
                _statusBanner.value = "Conversion failed: ${e.message}"
            }
        }
    }

    fun openFileWithSystemApp(entity: DownloadEntity): Intent? {
        val file = File(entity.localPath)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(
            app,
            "${app.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, entity.mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    // Wi-Fi Share & SMB Controls
    fun toggleWifiShareServer() {
        if (wifiServerState.value.isRunning) {
            app.wifiWebServer.stopServer()
        } else {
            app.wifiWebServer.startServer()
        }
    }

    fun regenerateSharePin() = app.wifiWebServer.regeneratePin()

    fun addPickedUriToShareAndVault(uri: Uri) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val resolver = app.contentResolver
                val name = resolveUriName(uri) ?: "shared_${System.currentTimeMillis()}"
                val dir = app.downloadEngine.getCategoryDir(MediaCategory.OTHER)
                val dest = File(dir, name)
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { out ->
                        input.copyTo(out, 32 * 1024)
                    }
                }
                if (dest.exists()) {
                    app.wifiWebServer.addCustomSharedFile(dest)
                    val mime = resolver.getType(uri) ?: app.probeExtractor.guessMimeFromName(name)
                    app.database.downloadDao().upsert(
                        DownloadEntity(
                            id = UUID.randomUUID().toString(),
                            url = "local://picked/$name",
                            fileName = name,
                            mimeType = mime,
                            category = com.example.data.model.FormatUtils.categorize(name, mime),
                            totalBytes = dest.length(),
                            downloadedBytes = dest.length(),
                            status = DownloadStatus.COMPLETED,
                            segmentCount = 1,
                            localPath = dest.absolutePath,
                            sourcePlatform = "Device Import",
                            completedAt = System.currentTimeMillis()
                        )
                    )
                    _statusBanner.value = "Added $name to Wi-Fi Share & Vault"
                }
            }
        }
    }

    private fun resolveUriName(uri: Uri): String? {
        app.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) return cursor.getString(idx)
        }
        return uri.lastPathSegment
    }

    fun scanLanDevices() {
        viewModelScope.launch {
            val ip = app.wifiWebServer.resolveLocalWifiIp()
            app.smbLanClient.scanLocalNetwork(ip)
        }
    }

    fun probeSmbHost(hostIp: String, port: Int = 445) {
        viewModelScope.launch {
            _smbProbeResult.value = null
            _smbProbeResult.value = app.smbLanClient.probeSmb2Negotiate(hostIp.trim(), port)
        }
    }

    fun connectToVenushanPeer(peerIp: String, port: Int, pin: String) {
        viewModelScope.launch {
            _peerSession.value = PeerSessionState(peerIp = peerIp, port = port, pin = pin, statusMessage = "Authenticating...")
            app.smbLanClient.fetchPeerFiles(peerIp.trim(), port, pin.trim())
                .onSuccess { (token, files) ->
                    _peerSession.value = PeerSessionState(
                        peerIp = peerIp.trim(),
                        port = port,
                        pin = pin.trim(),
                        token = token,
                        files = files,
                        statusMessage = "Connected (${files.size} files, E2EE)"
                    )
                }
                .onFailure { e ->
                    _peerSession.value = PeerSessionState(
                        peerIp = peerIp.trim(),
                        port = port,
                        pin = pin.trim(),
                        statusMessage = "Failed: ${e.message}"
                    )
                }
        }
    }

    fun downloadFromConnectedPeer(file: PeerRemoteFile) {
        val sess = _peerSession.value
        if (sess.token.isBlank()) return
        viewModelScope.launch {
            val destDir = app.downloadEngine.getCategoryDir(MediaCategory.OTHER)
            app.smbLanClient.downloadFromPeerEncrypted(
                peerIp = sess.peerIp,
                port = sess.port,
                pin = sess.pin,
                token = sess.token,
                remoteFile = file,
                destDir = destDir
            ).onSuccess { saved ->
                val mime = app.probeExtractor.guessMimeFromName(saved.name)
                app.database.downloadDao().upsert(
                    DownloadEntity(
                        id = UUID.randomUUID().toString(),
                        url = "wifi://${sess.peerIp}/${saved.name}",
                        fileName = saved.name,
                        mimeType = mime,
                        category = com.example.data.model.FormatUtils.categorize(saved.name, mime),
                        totalBytes = saved.length(),
                        downloadedBytes = saved.length(),
                        status = DownloadStatus.COMPLETED,
                        segmentCount = 1,
                        localPath = saved.absolutePath,
                        sourcePlatform = "Wi-Fi E2EE Share",
                        completedAt = System.currentTimeMillis()
                    )
                )
                if (settings.value.ovenBellEnabled) OvenBellSoundPlayer.playBell()
                _statusBanner.value = "Received ${saved.name} (Encrypted Wi-Fi)"
            }.onFailure { e ->
                _statusBanner.value = "Transfer failed: ${e.message}"
            }
        }
    }

    fun sendLocalFileToPeer(entity: DownloadEntity) {
        val sess = _peerSession.value
        if (sess.token.isBlank() || entity.localPath.isBlank()) return
        val file = File(entity.localPath)
        if (!file.exists()) return
        viewModelScope.launch {
            app.smbLanClient.sendFileToPeerEncrypted(
                peerIp = sess.peerIp,
                port = sess.port,
                pin = sess.pin,
                token = sess.token,
                file = file
            ).onSuccess {
                _statusBanner.value = "Sent ${file.name} to ${sess.peerIp} (E2EE)"
            }.onFailure { e ->
                _statusBanner.value = "Send failed: ${e.message}"
            }
        }
    }

    // Settings mutations
    fun setDarkMode(v: Boolean) = viewModelScope.launch { app.settingsRepository.setDarkMode(v) }
    fun setMaxSegments(n: Int) = viewModelScope.launch { app.settingsRepository.setMaxSegments(n) }
    fun setMaxConcurrent(n: Int) = viewModelScope.launch { app.settingsRepository.setMaxConcurrent(n) }
    fun setTurboMode(v: Boolean) = viewModelScope.launch { app.settingsRepository.setTurboMode(v) }
    fun setSpeedLimitKbps(k: Int) = viewModelScope.launch { app.settingsRepository.setSpeedLimitKbps(k) }
    fun setOvenBellEnabled(v: Boolean) = viewModelScope.launch { app.settingsRepository.setOvenBellEnabled(v) }
    fun setClipboardAutoDetect(v: Boolean) = viewModelScope.launch { app.settingsRepository.setClipboardAutoDetect(v) }
    fun setWifiOnly(v: Boolean) = viewModelScope.launch { app.settingsRepository.setWifiOnly(v) }
    fun setAutoSha256(v: Boolean) = viewModelScope.launch { app.settingsRepository.setAutoSha256(v) }
    fun setExportPublic(v: Boolean) = viewModelScope.launch { app.settingsRepository.setExportToPublicDownloads(v) }
    fun testOvenBellSound() = OvenBellSoundPlayer.playBell()
}
