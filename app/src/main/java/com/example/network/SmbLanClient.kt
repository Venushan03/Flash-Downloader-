package com.example.network

import com.example.data.db.TransferLogDao
import com.example.data.model.TransferLogEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.TimeUnit

data class LanDevice(
    val hostIp: String,
    val name: String,
    val type: LanDeviceType,
    val port: Int,
    val smbDialect: String = ""
)

enum class LanDeviceType {
    SMB_SERVER,
    VENUSHAN_PEER
}

data class SmbProbeResult(
    val reachable: Boolean,
    val dialect: String,
    val message: String
)

data class PeerRemoteFile(
    val id: String,
    val name: String,
    val size: Long,
    val mime: String
)

class SmbLanClient(
    private val transferLogDao: TransferLogDao
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _discoveredDevices = MutableStateFlow<List<LanDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<LanDevice>> = _discoveredDevices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _transferTelemetry = MutableStateFlow(ActiveTransferTelemetry())
    val transferTelemetry: StateFlow<ActiveTransferTelemetry> = _transferTelemetry.asStateFlow()

    suspend fun scanLocalNetwork(localIp: String) = withContext(Dispatchers.IO) {
        if (_isScanning.value) return@withContext
        _isScanning.value = true
        try {
            val found = linkedMapOf<String, LanDevice>()

            // 1. Listen briefly for UDP Venushan Peer broadcasts on port 48787
            runCatching {
                DatagramSocket(48787).use { socket ->
                    socket.soTimeout = 900
                    val buf = ByteArray(512)
                    val end = System.currentTimeMillis() + 1000L
                    while (System.currentTimeMillis() < end) {
                        val pkt = DatagramPacket(buf, buf.size)
                        runCatching {
                            socket.receive(pkt)
                            val msg = String(pkt.data, 0, pkt.length)
                            if (msg.startsWith("VENUSHAN_PEER|")) {
                                val parts = msg.split("|")
                                if (parts.size >= 4) {
                                    val model = parts[1]
                                    val ip = parts[2]
                                    val port = parts[3].toIntOrNull() ?: 8787
                                    if (ip != localIp) {
                                        found["peer_$ip"] = LanDevice(ip, model, LanDeviceType.VENUSHAN_PEER, port)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Scan /24 subnet concurrently for SMB (445) & Venushan Share (8787)
            val prefix = localIp.substringBeforeLast('.', "")
            if (prefix.isNotBlank() && prefix != "127.0.0") {
                val hosts = (1..254).map { "$prefix.$it" }.filter { it != localIp }
                hosts.chunked(32).forEach { batch ->
                    coroutineScope {
                        batch.map { host ->
                            async {
                                if (isTcpOpen(host, 8787, 180)) {
                                    synchronized(found) {
                                        found["peer_$host"] = LanDevice(
                                            hostIp = host,
                                            name = "Venushan Peer ($host)",
                                            type = LanDeviceType.VENUSHAN_PEER,
                                            port = 8787
                                        )
                                    }
                                }
                                if (isTcpOpen(host, 445, 180)) {
                                    val smb = probeSmb2Negotiate(host, 445)
                                    if (smb.reachable) {
                                        synchronized(found) {
                                            found["smb_$host"] = LanDevice(
                                                hostIp = host,
                                                name = "SMB Share ($host)",
                                                type = LanDeviceType.SMB_SERVER,
                                                port = 445,
                                                smbDialect = smb.dialect
                                            )
                                        }
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }
            }

            _discoveredDevices.value = found.values.toList()
        } finally {
            _isScanning.value = false
        }
    }

    /**
     * Performs a real SMB2 NEGOTIATE packet exchange over TCP port 445 (NetBIOS Session Service header + SMB2 header).
     */
    suspend fun probeSmb2Negotiate(host: String, port: Int = 445): SmbProbeResult = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 1500)
                socket.soTimeout = 2000

                val smb2Header = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).apply {
                    put(0xFE.toByte()); put('S'.code.toByte()); put('M'.code.toByte()); put('B'.code.toByte())
                    putShort(64)        // StructureSize
                    putShort(0)         // CreditCharge
                    putInt(0)           // Status
                    putShort(0)         // Command: SMB2_NEGOTIATE (0x0000)
                    putShort(1)         // CreditRequest
                    putInt(0)           // Flags
                    putInt(0)           // NextCommand
                    putLong(1)          // MessageId
                    putInt(0)           // Reserved
                    putInt(0)           // TreeId
                    putLong(0)          // SessionId
                    put(ByteArray(16))  // Signature
                }.array()

                // Dialects: 0x0202 (SMB 2.0.2), 0x0210 (SMB 2.1), 0x0300 (SMB 3.0)
                val negotiateBody = ByteBuffer.allocate(42).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putShort(36)        // StructureSize
                    putShort(3)         // DialectCount
                    putShort(1)         // SecurityMode (Signing enabled)
                    putShort(0)         // Reserved
                    putInt(0)           // Capabilities
                    put(ByteArray(16))  // ClientGuid
                    putInt(0)           // NegotiateContextOffset
                    putShort(0)         // NegotiateContextCount
                    putShort(0)         // Reserved2
                    putShort(0x0202)
                    putShort(0x0210)
                    putShort(0x0300)
                }.array()

                val smbPayload = smb2Header + negotiateBody
                val netbiosLen = smbPayload.size
                val frame = ByteArray(4 + netbiosLen)
                frame[0] = 0x00
                frame[1] = ((netbiosLen ushr 16) and 0xFF).toByte()
                frame[2] = ((netbiosLen ushr 8) and 0xFF).toByte()
                frame[3] = (netbiosLen and 0xFF).toByte()
                System.arraycopy(smbPayload, 0, frame, 4, netbiosLen)

                socket.getOutputStream().write(frame)
                socket.getOutputStream().flush()

                val respBuf = ByteArray(512)
                val read = socket.getInputStream().read(respBuf)
                if (read >= 72 &&
                    respBuf[4] == 0xFE.toByte() &&
                    respBuf[5] == 'S'.code.toByte() &&
                    respBuf[6] == 'M'.code.toByte() &&
                    respBuf[7] == 'B'.code.toByte()
                ) {
                    val dialectCode = ((respBuf[73].toInt() and 0xFF) shl 8) or (respBuf[72].toInt() and 0xFF)
                    val dialectName = when (dialectCode) {
                        0x0202 -> "SMB 2.0.2"
                        0x0210 -> "SMB 2.1"
                        0x0300 -> "SMB 3.0"
                        0x0302 -> "SMB 3.0.2"
                        0x0311 -> "SMB 3.1.1"
                        0x02FF -> "SMB 2.x Multi"
                        else -> "SMB2 (0x${dialectCode.toString(16)})"
                    }
                    SmbProbeResult(true, dialectName, "SMB2 handshake verified ($dialectName)")
                } else {
                    SmbProbeResult(false, "", "Host responded on 445, not SMB2")
                }
            }
        }.getOrElse {
            SmbProbeResult(false, "", it.message ?: "SMB connection failed")
        }
    }

    /**
     * Connects to a peer Venushan Downloader instance on the same Wi-Fi using its IP and 6-digit PIN,
     * authenticates via PBKDF2 + HMAC-SHA256, and fetches its shared file list.
     */
    suspend fun fetchPeerFiles(peerIp: String, port: Int, pin: String): Result<Pair<String, List<PeerRemoteFile>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val baseUrl = "http://$peerIp:$port"
                val html = httpClient.newCall(Request.Builder().url(baseUrl).build()).execute().use {
                    it.body?.string().orEmpty()
                }
                val salt = Regex("""const SALT_HEX = "([0-9a-fA-F]+)";""").find(html)?.groupValues?.getOrNull(1)
                    ?: throw IllegalStateException("Peer is not running Venushan Wi-Fi Share")
                val challenge = Regex("""const CHALLENGE = "([0-9a-fA-F]+)";""").find(html)?.groupValues?.getOrNull(1)
                    ?: throw IllegalStateException("Missing auth challenge")

                val key = VenushanCrypto.deriveKey256(pin, salt)
                val proof = VenushanCrypto.hmacSha256Hex(key, challenge)

                val authReq = Request.Builder()
                    .url("$baseUrl/api/auth")
                    .post(
                        RequestBody.create(
                            "application/json".toMediaType(),
                            JSONObject().put("proof", proof).toString()
                        )
                    )
                    .build()

                val token = httpClient.newCall(authReq).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("Invalid PIN for $peerIp")
                    JSONObject(resp.body?.string().orEmpty()).getString("token")
                }

                val filesReq = Request.Builder()
                    .url("$baseUrl/api/files?token=${URLEncoder.encode(token, "UTF-8")}")
                    .build()
                val list = httpClient.newCall(filesReq).execute().use { resp ->
                    val arr = JSONArray(resp.body?.string().orEmpty())
                    (0 until arr.length()).map { idx ->
                        val o = arr.getJSONObject(idx)
                        PeerRemoteFile(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            size = o.getLong("size"),
                            mime = o.optString("mime", "application/octet-stream")
                        )
                    }
                }
                token to list
            }
        }

    suspend fun downloadFromPeerEncrypted(
        peerIp: String,
        port: Int,
        pin: String,
        token: String,
        remoteFile: PeerRemoteFile,
        destDir: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = "http://$peerIp:$port"
            val html = httpClient.newCall(Request.Builder().url(baseUrl).build()).execute().use {
                it.body?.string().orEmpty()
            }
            val salt = Regex("""const SALT_HEX = "([0-9a-fA-F]+)";""").find(html)?.groupValues?.getOrNull(1)!!
            val key = VenushanCrypto.deriveKey256(pin, salt)

            val req = Request.Builder()
                .url("$baseUrl/api/download?id=${URLEncoder.encode(remoteFile.id, "UTF-8")}&token=${URLEncoder.encode(token, "UTF-8")}")
                .build()

            destDir.mkdirs()
            val outFile = File(destDir, remoteFile.name)
            val startMs = System.currentTimeMillis()
            var received = 0L

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Download failed: HTTP ${resp.code}")
                val nonceHex = resp.header("X-Venushan-Nonce").orEmpty()
                val nonce = if (nonceHex.length == 24) VenushanCrypto.hexToBytes(nonceHex) else ByteArray(0)
                val total = resp.body?.contentLength()?.takeIf { it > 0 } ?: remoteFile.size
                var counter = 1
                val input = resp.body!!.byteStream()
                val buf = ByteArray(64 * 1024)

                FileOutputStream(outFile).use { fos ->
                    val carry = ByteArrayOutputStream()
                    while (true) {
                        val r = input.read(buf)
                        if (r == -1) break
                        carry.write(buf, 0, r)
                        // Process 64-byte ChaCha20 block-aligned chunks cleanly
                        val bytes = carry.toByteArray()
                        val fullBlocksLen = (bytes.size / 64) * 64
                        if (fullBlocksLen > 0) {
                            val plain = if (nonce.isNotEmpty()) {
                                val dec = VenushanCrypto.chacha20Xor(key, nonce, counter, bytes, fullBlocksLen)
                                counter += fullBlocksLen / 64
                                dec
                            } else {
                                bytes.copyOf(fullBlocksLen)
                            }
                            fos.write(plain)
                            carry.reset()
                            if (bytes.size > fullBlocksLen) {
                                carry.write(bytes, fullBlocksLen, bytes.size - fullBlocksLen)
                            }
                        }
                        received += r
                        val elapsed = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
                        val speed = (received / elapsed).toLong()
                        val eta = if (speed > 0 && total > 0) ((total - received).coerceAtLeast(0L)) / speed else -1L
                        _transferTelemetry.value = ActiveTransferTelemetry(
                            fileName = remoteFile.name,
                            direction = "RECEIVE",
                            transferredBytes = received,
                            totalBytes = total,
                            speedBytesPerSec = speed,
                            etaSeconds = eta,
                            isActive = true
                        )
                    }
                    val tail = carry.toByteArray()
                    if (tail.isNotEmpty()) {
                        val plainTail = if (nonce.isNotEmpty()) {
                            VenushanCrypto.chacha20Xor(key, nonce, counter, tail, tail.size)
                        } else tail
                        fos.write(plainTail)
                    }
                    fos.flush()
                }
            }

            _transferTelemetry.value = _transferTelemetry.value.copy(isActive = false)
            val elapsed = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
            transferLogDao.insert(
                TransferLogEntity(
                    id = UUID.randomUUID().toString(),
                    fileName = remoteFile.name,
                    direction = "RECEIVE",
                    protocol = "WIFI_PEER",
                    peerAddress = peerIp,
                    sizeBytes = outFile.length(),
                    avgSpeedBytesPerSec = (outFile.length() / elapsed).toLong(),
                    encrypted = true
                )
            )
            outFile
        }
    }

    suspend fun sendFileToPeerEncrypted(
        peerIp: String,
        port: Int,
        pin: String,
        token: String,
        file: File
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = "http://$peerIp:$port"
            val html = httpClient.newCall(Request.Builder().url(baseUrl).build()).execute().use {
                it.body?.string().orEmpty()
            }
            val salt = Regex("""const SALT_HEX = "([0-9a-fA-F]+)";""").find(html)?.groupValues?.getOrNull(1)!!
            val key = VenushanCrypto.deriveKey256(pin, salt)
            val nonceHex = VenushanCrypto.randomHex(12)
            val nonce = VenushanCrypto.hexToBytes(nonceHex)
            val total = file.length()
            val startMs = System.currentTimeMillis()

            val body = object : RequestBody() {
                override fun contentType() = "application/octet-stream".toMediaType()
                override fun contentLength() = total
                override fun writeTo(sink: BufferedSink) {
                    val buf = ByteArray(64 * 1024)
                    var sent = 0L
                    var counter = 1
                    FileInputStream(file).use { fis ->
                        while (true) {
                            val r = fis.read(buf)
                            if (r == -1) break
                            val slice = if (r == buf.size) buf else buf.copyOf(r)
                            val enc = VenushanCrypto.chacha20Xor(key, nonce, counter, slice, r)
                            counter += (r + 63) / 64
                            sink.write(enc, 0, r)
                            sent += r
                            val elapsed = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
                            val speed = (sent / elapsed).toLong()
                            val eta = if (speed > 0 && total > 0) ((total - sent).coerceAtLeast(0L)) / speed else -1L
                            _transferTelemetry.value = ActiveTransferTelemetry(
                                fileName = file.name,
                                direction = "SEND",
                                transferredBytes = sent,
                                totalBytes = total,
                                speedBytesPerSec = speed,
                                etaSeconds = eta,
                                isActive = sent < total
                            )
                        }
                    }
                }
            }

            val req = Request.Builder()
                .url("$baseUrl/api/upload?token=${URLEncoder.encode(token, "UTF-8")}&name=${URLEncoder.encode(file.name, "UTF-8")}&nonce=$nonceHex")
                .post(body)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Send failed: HTTP ${resp.code}")
            }

            _transferTelemetry.value = _transferTelemetry.value.copy(isActive = false)
            val elapsed = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
            transferLogDao.insert(
                TransferLogEntity(
                    id = UUID.randomUUID().toString(),
                    fileName = file.name,
                    direction = "SEND",
                    protocol = "WIFI_PEER",
                    peerAddress = peerIp,
                    sizeBytes = total,
                    avgSpeedBytesPerSec = (total / elapsed).toLong(),
                    encrypted = true
                )
            )
        }
    }

    private fun isTcpOpen(host: String, port: Int, timeoutMs: Int): Boolean {
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        }.getOrDefault(false)
    }
}
