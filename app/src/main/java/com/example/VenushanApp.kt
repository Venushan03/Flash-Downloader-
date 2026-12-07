package com.example

import android.app.Application
import android.os.Environment
import com.example.data.db.AppDatabase
import com.example.data.prefs.SettingsRepository
import com.example.engine.MediaConverterEngine
import com.example.engine.NetworkSpeedTester
import com.example.engine.SegmentedDownloadEngine
import com.example.engine.UrlProbeAndExtractor
import com.example.network.LocalWifiWebServer
import com.example.network.SmbLanClient
import com.example.service.DownloadForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File

class VenushanApp : Application() {
    private val appScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    lateinit var database: AppDatabase
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var probeExtractor: UrlProbeAndExtractor
        private set
    lateinit var downloadEngine: SegmentedDownloadEngine
        private set
    lateinit var networkSpeedTester: NetworkSpeedTester
        private set
    lateinit var converterEngine: MediaConverterEngine
        private set
    lateinit var wifiWebServer: LocalWifiWebServer
        private set
    lateinit var smbLanClient: SmbLanClient
        private set

    override fun onCreate() {
        super.onCreate()
        // Ensure any leftover temporary browser cache/cookies from a prior closed session are wiped on cold start
        wipeStaleBrowserStorageOnLaunch()

        DownloadForegroundService.ensureChannels(this)

        database = AppDatabase.getInstance(this)
        settingsRepository = SettingsRepository(this)
        probeExtractor = UrlProbeAndExtractor()
        downloadEngine = SegmentedDownloadEngine(
            context = this,
            downloadDao = database.downloadDao(),
            probeExtractor = probeExtractor
        )
        networkSpeedTester = NetworkSpeedTester(this)
        converterEngine = MediaConverterEngine()

        val receiveDir = File(
            getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir,
            "VenushanVault/WiFi_Received"
        ).apply { mkdirs() }

        wifiWebServer = LocalWifiWebServer(
            context = this,
            downloadDao = database.downloadDao(),
            transferLogDao = database.transferLogDao(),
            receiveDir = receiveDir
        )
        smbLanClient = SmbLanClient(database.transferLogDao())

        appScope.launch {
            settingsRepository.settingsFlow.collectLatest { settings ->
                downloadEngine.updateSettings(settings)
            }
        }
    }

    private fun wipeStaleBrowserStorageOnLaunch() {
        runCatching {
            File(cacheDir, "WebView").deleteRecursively()
            File(filesDir.parentFile, "app_webview").deleteRecursively()
        }
    }
}
