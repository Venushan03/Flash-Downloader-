package com.example.network

import android.content.Context
import android.net.wifi.WifiManager
import com.example.data.db.DownloadDao
import com.example.data.db.TransferLogDao
import com.example.data.model.DownloadStatus
import com.example.data.model.MediaCategory
import com.example.data.model.TransferLogEntity
import com.example.service.DownloadForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class ActiveTransferTelemetry(
    val fileName: String = "",
    val direction: String = "SEND",
    val transferredBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val isActive: Boolean = false
)

data class WifiServerState(
    val isRunning: Boolean = false,
    val ipAddress: String = "0.0.0.0",
    val port: Int = 8787,
    val pin: String = "000000",
    val url: String = "",
    val connectedPeersCount: Int = 0,
    val transferTelemetry: ActiveTransferTelemetry = ActiveTransferTelemetry()
)

class LocalWifiWebServer(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val transferLogDao: TransferLogDao,
    private val receiveDir: File
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var beaconJob: Job? = null

    private var saltHex = VenushanCrypto.randomHex(16)
    private var challenge = VenushanCrypto.randomHex(16)
    private var derivedKey = ByteArray(32)
    private val activeTokens = ConcurrentHashMap.newKeySet<String>()
    private val customSharedFiles = ConcurrentHashMap<String, File>()

    private val _serverState = MutableStateFlow(WifiServerState())
    val serverState: StateFlow<WifiServerState> = _serverState.asStateFlow()

    fun startServer() {
        if (_serverState.value.isRunning) return
        val newPin = VenushanCrypto.generateSixDigitPin()
        saltHex = VenushanCrypto.randomHex(16)
        challenge = VenushanCrypto.randomHex(16)
        derivedKey = VenushanCrypto.deriveKey256(newPin, saltHex)
        activeTokens.clear()

        scope.launch {
            val socket = bindAvailableSocket() ?: return@launch
            serverSocket = socket
            val ip = resolveLocalWifiIp()
            val port = socket.localPort
            _serverState.value = WifiServerState(
                isRunning = true,
                ipAddress = ip,
                port = port,
                pin = newPin,
                url = "http://$ip:$port"
            )
            DownloadForegroundService.startOrUpdate(context)

            acceptJob = launch {
                while (isActive && !socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            }

            beaconJob = launch {
                runCatching {
                    DatagramSocket().use { udp ->
                        udp.broadcast = true
                        while (isActive && _serverState.value.isRunning) {
                            val payload = "VENUSHAN_PEER|${android.os.Build.MODEL}|$ip|$port".toByteArray()
                            val packet = DatagramPacket(
                                payload,
                                payload.size,
                                InetAddress.getByName("255.255.255.255"),
                                48787
                            )
                            runCatching { udp.send(packet) }
                            delay(2500)
                        }
                    }
                }
            }
        }
    }

    fun regeneratePin() {
        val newPin = VenushanCrypto.generateSixDigitPin()
        saltHex = VenushanCrypto.randomHex(16)
        challenge = VenushanCrypto.randomHex(16)
        derivedKey = VenushanCrypto.deriveKey256(newPin, saltHex)
        activeTokens.clear()
        _serverState.value = _serverState.value.copy(pin = newPin, connectedPeersCount = 0)
    }

    fun addCustomSharedFile(file: File) {
        customSharedFiles[file.absolutePath.hashCode().toString()] = file
    }

    fun stopServer() {
        acceptJob?.cancel()
        beaconJob?.cancel()
        runCatching { serverSocket?.close() }
        serverSocket = null
        activeTokens.clear()
        _serverState.value = WifiServerState(isRunning = false)
        DownloadForegroundService.startOrUpdate(context)
    }

    private fun bindAvailableSocket(): ServerSocket? {
        for (port in 8787..8799) {
            val s = runCatching { ServerSocket(port) }.getOrNull()
            if (s != null) return s
        }
        return runCatching { ServerSocket(0) }.getOrNull()
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { sock ->
            val input = BufferedInputStream(sock.getInputStream(), 32 * 1024)
            val output = sock.getOutputStream()

            val headerBytes = readHeaderBlock(input) ?: return
            val headerText = String(headerBytes, Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            if (lines.isEmpty()) return

            val requestLine = lines[0].split(" ")
            if (requestLine.size < 2) return
            val method = requestLine[0].uppercase()
            val fullTarget = requestLine[1]
            val path = fullTarget.substringBefore('?')
            val queryParams = parseQuery(fullTarget.substringAfter('?', ""))
            val headers = mutableMapOf<String, String>()
            for (i in 1 until lines.size) {
                val colon = lines[i].indexOf(':')
                if (colon > 0) {
                    headers[lines[i].substring(0, colon).trim().lowercase()] =
                        lines[i].substring(colon + 1).trim()
                }
            }
            val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
            val peerIp = sock.inetAddress?.hostAddress ?: "LAN Peer"

            when {
                method == "GET" && path == "/" -> {
                    val html = WebShareHtmlTemplate.buildHtml(saltHex, challenge).toByteArray(Charsets.UTF_8)
                    writeResponse(output, 200, "text/html; charset=utf-8", html)
                }

                method == "POST" && path == "/api/auth" -> {
                    val bodyBytes = readFixedBytes(input, contentLength.toInt().coerceAtMost(8192))
                    val json = runCatching { JSONObject(String(bodyBytes, Charsets.UTF_8)) }.getOrNull()
                    val clientProof = json?.optString("proof").orEmpty()
                    val expected = VenushanCrypto.hmacSha256Hex(derivedKey, challenge)
                    if (clientProof.equals(expected, ignoreCase = true)) {
                        val token = VenushanCrypto.randomHex(24)
                        activeTokens.add(token)
                        _serverState.value = _serverState.value.copy(connectedPeersCount = activeTokens.size)
                        val resp = JSONObject().put("token", token).toString().toByteArray()
                        writeResponse(output, 200, "application/json", resp)
                    } else {
                        val resp = JSONObject().put("error", "Wrong PIN").toString().toByteArray()
                        writeResponse(output, 401, "application/json", resp)
                    }
                }

                method == "GET" && path == "/api/files" -> {
                    val token = queryParams["token"].orEmpty()
                    if (!activeTokens.contains(token)) {
                        writeResponse(output, 401, "application/json", """{"error":"Unauthorized"}""".toByteArray())
                        return
                    }
                    val list = getShareableFiles()
                    val arr = JSONArray()
                    list.forEach { entry ->
                        arr.put(
                            JSONObject()
                                .put("id", entry.id)
                                .put("name", entry.file.name)
                                .put("size", entry.file.length())
                                .put("mime", entry.mime)
                        )
                    }
                    writeResponse(output, 200, "application/json", arr.toString().toByteArray())
                }

                method == "GET" && path == "/api/download" -> {
                    val token = queryParams["token"].orEmpty()
                    val id = queryParams["id"].orEmpty()
                    val rawMode = queryParams["raw"] == "1"
                    if (!activeTokens.contains(token)) {
                        writeResponse(output, 401, "text/plain", "Unauthorized".toByteArray())
                        return
                    }
                    val entry = getShareableFiles().firstOrNull { it.id == id }
                    if (entry == null || !entry.file.exists()) {
                        writeResponse(output, 404, "text/plain", "File not found".toByteArray())
                        return
                    }
                    streamFileToBrowser(output, entry.file, rawMode, peerIp)
                }

                method == "POST" && path == "/api/upload" -> {
                    val token = queryParams["token"].orEmpty()
                    if (!activeTokens.contains(token)) {
                        writeResponse(output, 401, "application/json", """{"error":"Unauthorized"}""".toByteArray())
                        return
                    }
                    val fileName = URLDecoder.decode(queryParams["name"] ?: "shared_file.bin", "UTF-8")
                        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    val nonceHex = queryParams["nonce"].orEmpty()
                    receiveUploadedFile(input, contentLength, fileName, nonceHex, peerIp)
                    writeResponse(output, 200, "application/json", """{"ok":true}""".toByteArray())
                }

                else -> {
                    writeResponse(output, 404, "text/plain", "Not Found".toByteArray())
                }
            }
        }
    }

    private suspend fun streamFileToBrowser(
        output: OutputStream,
        file: File,
        rawMode: Boolean,
        peerIp: String
    ) {
        val totalSize = file.length()
        val nonceHex = if (!rawMode) VenushanCrypto.randomHex(12) else ""
        val nonceBytes = if (!rawMode) VenushanCrypto.hexToBytes(nonceHex) else ByteArray(0)

        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/octet-stream\r\n")
            append("Content-Length: $totalSize\r\n")
            append("Content-Disposition: attachment; filename=\"${file.name}\"\r\n")
            if (!rawMode) {
                append("X-Venushan-Nonce: $nonceHex\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.ISO_8859_1))

        val buf = ByteArray(64 * 1024)
        var sent = 0L
        var counter = 1
        val startMs = System.currentTimeMillis()
        var lastUiMs = startMs

        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buf)
                if (read == -1) break
                val toWrite = if (!rawMode) {
                    // Encrypt exact block-aligned chunk using ChaCha20
                    val chunk = if (read == buf.size) buf else buf.copyOf(read)
                    val enc = VenushanCrypto.chacha20Xor(derivedKey, nonceBytes, counter, chunk, read)
                    counter += (read + 63) / 64
                    enc
                } else {
                    buf
                }
                output.write(toWrite, 0, read)
                sent += read

                val now = System.currentTimeMillis()
                if (now - lastUiMs > 200 || sent >= totalSize) {
                    val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000.0
                    val speed = (sent / elapsedSec).toLong()
                    val eta = if (speed > 0L) ((totalSize - sent).coerceAtLeast(0L)) / speed else -1L
                    _serverState.value = _serverState.value.copy(
                        transferTelemetry = ActiveTransferTelemetry(
                            fileName = file.name,
                            direction = "SEND",
                            transferredBytes = sent,
                            totalBytes = totalSize,
                            speedBytesPerSec = speed,
                            etaSeconds = eta,
                            isActive = sent < totalSize
                        )
                    )
                    lastUiMs = now
                }
            }
        }
        output.flush()
        val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
        transferLogDao.insert(
            TransferLogEntity(
                id = UUID.randomUUID().toString(),
                fileName = file.name,
                direction = "SEND",
                protocol = "LAN_E2EE_WEB",
                peerAddress = peerIp,
                sizeBytes = totalSize,
                avgSpeedBytesPerSec = (totalSize / elapsedSec).toLong(),
                encrypted = !rawMode
            )
        )
    }

    private suspend fun receiveUploadedFile(
        input: BufferedInputStream,
        contentLength: Long,
        fileName: String,
        nonceHex: String,
        peerIp: String
    ) {
        receiveDir.mkdirs()
        val outFile = File(receiveDir, fileName)
        val hasE2ee = nonceHex.length == 24
        val nonce = if (hasE2ee) VenushanCrypto.hexToBytes(nonceHex) else ByteArray(0)
        var counter = 1
        var received = 0L
        val startMs = System.currentTimeMillis()
        var lastUiMs = startMs
        val buf = ByteArray(64 * 1024)

        FileOutputStream(outFile).use { fos ->
            while (received < contentLength) {
                val maxRead = minOf(buf.size.toLong(), contentLength - received).toInt()
                val read = input.read(buf, 0, maxRead)
                if (read == -1) break
                val chunk = if (hasE2ee) {
                    val slice = if (read == buf.size) buf else buf.copyOf(read)
                    val dec = VenushanCrypto.chacha20Xor(derivedKey, nonce, counter, slice, read)
                    counter += (read + 63) / 64
                    dec
                } else {
                    buf
                }
                fos.write(chunk, 0, read)
                received += read

                val now = System.currentTimeMillis()
                if (now - lastUiMs > 200 || received >= contentLength) {
                    val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000.0
                    val speed = (received / elapsedSec).toLong()
                    val eta = if (speed > 0L) ((contentLength - received).coerceAtLeast(0L)) / speed else -1L
                    _serverState.value = _serverState.value.copy(
                        transferTelemetry = ActiveTransferTelemetry(
                            fileName = fileName,
                            direction = "RECEIVE",
                            transferredBytes = received,
                            totalBytes = contentLength,
                            speedBytesPerSec = speed,
                            etaSeconds = eta,
                            isActive = received < contentLength
                        )
                    )
                    lastUiMs = now
                }
            }
            fos.flush()
        }

        val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
        transferLogDao.insert(
            TransferLogEntity(
                id = UUID.randomUUID().toString(),
                fileName = fileName,
                direction = "RECEIVE",
                protocol = "LAN_E2EE_WEB",
                peerAddress = peerIp,
                sizeBytes = received,
                avgSpeedBytesPerSec = (received / elapsedSec).toLong(),
                encrypted = hasE2ee
            )
        )
    }

    private suspend fun getShareableFiles(): List<ShareFileEntry> {
        val dbFiles = downloadDao.observeAll().first()
            .filter { it.status == DownloadStatus.COMPLETED && it.localPath.isNotBlank() }
            .mapNotNull { item ->
                val f = File(item.localPath)
                if (f.exists()) ShareFileEntry(item.id, f, item.mimeType) else null
            }

        val custom = customSharedFiles.entries.mapNotNull { (k, f) ->
            if (f.exists()) ShareFileEntry("c_$k", f, "application/octet-stream") else null
        }

        val received = receiveDir.listFiles()?.filter { it.isFile }?.map { f ->
            ShareFileEntry("r_${f.name.hashCode()}", f, "application/octet-stream")
        }.orEmpty()

        return (custom + dbFiles + received).distinctBy { it.file.absolutePath }
    }

    private fun writeResponse(output: OutputStream, code: Int, contentType: String, body: ByteArray) {
        val status = when (code) {
            200 -> "200 OK"
            401 -> "401 Unauthorized"
            404 -> "404 Not Found"
            else -> "$code Error"
        }
        val headers = "HTTP/1.1 $status\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        output.write(headers.toByteArray(Charsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    private fun readHeaderBlock(input: BufferedInputStream): ByteArray? {
        val bytes = ArrayList<Byte>(1024)
        var state = 0
        while (bytes.size < 32_768) {
            val b = input.read()
            if (b == -1) return null
            bytes.add(b.toByte())
            state = when {
                (state == 0 && b == 13) -> 1
                (state == 1 && b == 10) -> 2
                (state == 2 && b == 13) -> 3
                (state == 3 && b == 10) -> return bytes.toByteArray()
                (b == 13) -> 1
                else -> 0
            }
        }
        return null
    }

    private fun readFixedBytes(input: BufferedInputStream, len: Int): ByteArray {
        val out = ByteArray(len)
        var off = 0
        while (off < len) {
            val r = input.read(out, off, len - off)
            if (r == -1) break
            off += r
        }
        return if (off == len) out else out.copyOf(off)
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split("&").mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) pair.substring(0, eq) to pair.substring(eq + 1) else null
        }.toMap()
    }

    fun resolveLocalWifiIp(): String {
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress ?: continue
                    }
                }
            }
        }
        @Suppress("DEPRECATION")
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val ipInt = wm?.connectionInfo?.ipAddress ?: 0
        if (ipInt != 0) {
            return String.format(
                "%d.%d.%d.%d",
                ipInt and 0xff,
                ipInt shr 8 and 0xff,
                ipInt shr 16 and 0xff,
                ipInt shr 24 and 0xff
            )
        }
        return "127.0.0.1"
    }

    private data class ShareFileEntry(
        val id: String,
        val file: File,
        val mime: String
    )
}
