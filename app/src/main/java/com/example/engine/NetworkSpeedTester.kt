package com.example.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.util.concurrent.TimeUnit

data class NetworkSpeedTestState(
    val isRunning: Boolean = false,
    val networkType: String = "Checking...",
    val detectedServer: String = "Detecting server...",
    val currentMbps: Float = 0f,
    val peakMbps: Float = 0f,
    val pingMs: Int = 0,
    val statusLabel: String = "Stopped"
)

class NetworkSpeedTester(private val context: Context) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var testJob: Job? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val testEndpoints = listOf(
        "speed.cloudflare.com" to "https://speed.cloudflare.com/__down?bytes=5000000",
        "cachefly.net" to "https://cachefly.cachefly.net/10mb.test",
        "proof.ovh.net" to "https://proof.ovh.net/files/1Mb.dat"
    )

    private val _state = MutableStateFlow(NetworkSpeedTestState())
    val state: StateFlow<NetworkSpeedTestState> = _state.asStateFlow()

    init {
        refreshNetworkInfo()
    }

    fun refreshNetworkInfo() {
        val detected = detectActiveConnection()
        _state.value = _state.value.copy(
            networkType = detected.networkType,
            detectedServer = detected.serverInfo
        )
    }

    fun toggleStartStop() {
        if (_state.value.isRunning) {
            stopSpeedTest()
        } else {
            startSpeedTest()
        }
    }

    fun startSpeedTest() {
        if (testJob?.isActive == true) return
        val netInfo = detectActiveConnection()
        if (!netInfo.isConnected) {
            _state.value = NetworkSpeedTestState(
                isRunning = false,
                networkType = "Offline",
                detectedServer = "No active network",
                currentMbps = 0f,
                peakMbps = _state.value.peakMbps,
                pingMs = 0,
                statusLabel = "No Connection"
            )
            return
        }

        _state.value = _state.value.copy(
            isRunning = true,
            networkType = netInfo.networkType,
            detectedServer = netInfo.serverInfo,
            currentMbps = 0f,
            peakMbps = 0f,
            statusLabel = "Connecting..."
        )

        testJob = scope.launch {
            try {
                while (isActive && _state.value.isRunning) {
                    val liveConn = detectActiveConnection()
                    if (!liveConn.isConnected) {
                        _state.value = _state.value.copy(
                            isRunning = false,
                            networkType = "Offline",
                            detectedServer = "Connection lost",
                            currentMbps = 0f,
                            statusLabel = "Offline"
                        )
                        break
                    }

                    var anySuccess = false
                    for ((hostLabel, endpointUrl) in testEndpoints) {
                        if (!isActive || !_state.value.isRunning) break
                        val ranOk = runCatching {
                            measureSinglePass(hostLabel, endpointUrl, liveConn.networkType, liveConn.gatewayIp)
                        }.getOrDefault(false)
                        if (ranOk) {
                            anySuccess = true
                            break
                        }
                    }

                    if (!anySuccess && isActive && _state.value.isRunning) {
                        _state.value = _state.value.copy(
                            currentMbps = 0f,
                            statusLabel = "Retrying server..."
                        )
                        delay(700)
                    } else if (isActive && _state.value.isRunning) {
                        delay(120)
                    }
                }
            } catch (_: CancellationException) {
                // Clean user stop
            } finally {
                if (!_state.value.isRunning) {
                    _state.value = _state.value.copy(currentMbps = 0f, statusLabel = "Stopped")
                }
            }
        }
    }

    fun stopSpeedTest() {
        testJob?.cancel()
        testJob = null
        val conn = detectActiveConnection()
        _state.value = _state.value.copy(
            isRunning = false,
            networkType = conn.networkType,
            detectedServer = conn.serverInfo,
            currentMbps = 0f,
            statusLabel = "Stopped"
        )
    }

    private suspend fun measureSinglePass(
        hostLabel: String,
        endpointUrl: String,
        networkType: String,
        gatewayIp: String
    ): Boolean {
        val serverSummary = if (gatewayIp.isNotBlank()) "$hostLabel ($gatewayIp)" else hostLabel
        val pingStart = System.nanoTime()
        val req = Request.Builder()
            .url(endpointUrl)
            .get()
            .header("Cache-Control", "no-store, no-cache")
            .header("User-Agent", "VenushanDownloader/2.0")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return false
            val body = resp.body ?: return false
            val ttfbMs = ((System.nanoTime() - pingStart) / 1_000_000L).toInt().coerceIn(1, 999)
            _state.value = _state.value.copy(
                networkType = networkType,
                detectedServer = serverSummary,
                pingMs = ttfbMs,
                statusLabel = "Live Speed Test"
            )

            val buffer = ByteArray(16 * 1024)
            val stream = body.byteStream()
            var windowBytes = 0L
            var windowStartNs = System.nanoTime()
            var smoothMbps = _state.value.currentMbps
            val passStartNs = System.nanoTime()

            stream.use { input ->
                while (currentCoroutineContext().isActive && _state.value.isRunning) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    windowBytes += read.toLong()
                    val nowNs = System.nanoTime()
                    val windowSec = (nowNs - windowStartNs) / 1_000_000_000.0
                    if (windowSec >= 0.25) {
                        val instantMbps = ((windowBytes * 8.0) / (windowSec * 1_000_000.0)).toFloat()
                        smoothMbps = if (smoothMbps <= 0.1f) instantMbps else (0.45f * instantMbps + 0.55f * smoothMbps)
                        val peak = maxOf(_state.value.peakMbps, smoothMbps)
                        _state.value = _state.value.copy(
                            currentMbps = smoothMbps,
                            peakMbps = peak,
                            statusLabel = "Live • ${ttfbMs}ms"
                        )
                        windowBytes = 0L
                        windowStartNs = nowNs
                    }
                    // Keep individual request chunks ~2.5s so loop stays responsive to stop & updates ping
                    if ((nowNs - passStartNs) > 2_500_000_000L) break
                }
            }
        }
        return true
    }

    private data class DetectedConnection(
        val isConnected: Boolean,
        val networkType: String,
        val gatewayIp: String,
        val serverInfo: String
    )

    private fun detectActiveConnection(): DetectedConnection {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return DetectedConnection(false, "Offline", "", "Unavailable")
            val active = cm.activeNetwork
                ?: return DetectedConnection(false, "Offline", "", "No active network")
            val caps = cm.getNetworkCapabilities(active)
                ?: return DetectedConnection(false, "Offline", "", "No capabilities")

            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val transport = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                else -> "Network"
            }

            val linkProps = cm.getLinkProperties(active)
            val dnsOrGateway = linkProps?.dnsServers
                ?.firstOrNull { it is Inet4Address }?.hostAddress
                ?: linkProps?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
                ?: ""

            val serverInfo = if (dnsOrGateway.isNotBlank()) {
                "speed.cloudflare.com • $dnsOrGateway"
            } else {
                "speed.cloudflare.com"
            }

            DetectedConnection(
                isConnected = hasInternet,
                networkType = if (hasInternet) transport else "Offline",
                gatewayIp = dnsOrGateway,
                serverInfo = if (hasInternet) serverInfo else "Disconnected"
            )
        }.getOrElse {
            DetectedConnection(false, "Unknown", "", "Unavailable")
        }
    }
}
