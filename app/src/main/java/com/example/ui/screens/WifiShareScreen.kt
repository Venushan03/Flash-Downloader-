package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.DownloadEntity
import com.example.data.model.DownloadStatus
import com.example.data.model.FormatUtils
import com.example.data.model.TransferLogEntity
import com.example.network.ActiveTransferTelemetry
import com.example.network.LanDevice
import com.example.network.LanDeviceType
import com.example.network.PeerRemoteFile
import com.example.network.SmbProbeResult
import com.example.network.WifiServerState
import com.example.ui.PeerSessionState
import com.example.ui.components.AnimatedTransferBridge
import com.example.ui.components.QrCodeCanvas

@Composable
fun WifiShareScreen(
    serverState: WifiServerState,
    discoveredDevices: List<LanDevice>,
    isScanning: Boolean,
    smbProbeResult: SmbProbeResult?,
    peerSession: PeerSessionState,
    peerTelemetry: ActiveTransferTelemetry,
    completedDownloads: List<DownloadEntity>,
    transferLogs: List<TransferLogEntity>,
    onToggleServer: () -> Unit,
    onRegeneratePin: () -> Unit,
    onPickFileToShare: (Uri) -> Unit,
    onScanNetwork: () -> Unit,
    onProbeSmbHost: (String) -> Unit,
    onConnectPeer: (String, Int, String) -> Unit,
    onDownloadPeerFile: (PeerRemoteFile) -> Unit,
    onSendToPeer: (DownloadEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var targetIpInput by rememberSaveable { mutableStateOf("") }
    var targetPinInput by rememberSaveable { mutableStateOf("") }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onPickFileToShare(uri) }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onPickFileToShare(uri) }

    val activeTelemetry = if (serverState.transferTelemetry.isActive) {
        serverState.transferTelemetry
    } else {
        peerTelemetry
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Encrypted Wi-Fi PIN Web Portal Card
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(24.dp))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Rounded.WifiTethering,
                                    contentDescription = "Wi-Fi Share",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text("Encrypted Wi-Fi AirShare", style = MaterialTheme.typography.titleLarge)
                                    Text(
                                        text = "PIN-locked E2EE • Animated Venushan Web Portal",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (serverState.isRunning) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = if (serverState.isRunning) "LIVE" else "OFF",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (serverState.isRunning) MaterialTheme.colorScheme.secondary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        if (!serverState.isRunning) {
                            Image(
                                painter = painterResource(id = R.drawable.img_wifi_share_1796549304054),
                                contentDescription = "Encrypted Wi-Fi Sharing",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(155.dp)
                                    .clip(RoundedCornerShape(16.dp))
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Start the local Wi-Fi portal to share or receive files across any PC, iPhone, or Android browser on the same Wi-Fi using a 6-digit E2EE PIN and live transfer ETA.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = onToggleServer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("toggle_wifi_server_button")
                            ) {
                                Icon(Icons.Rounded.Wifi, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Start PIN-Encrypted Wi-Fi Share")
                            }
                        } else {
                            AnimatedTransferBridge(
                                isActive = activeTelemetry.isActive,
                                label = "ChaCha20-256 + PBKDF2 End-to-End Encrypted Tunnel"
                            )

                            Spacer(modifier = Modifier.height(14.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                QrCodeCanvas(content = serverState.url)

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Open in Any Browser:",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = serverState.url,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "6-Digit Access PIN:",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = serverState.pin,
                                            style = MaterialTheme.typography.headlineMedium.copy(
                                                letterSpacing = 4.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.testTag("wifi_share_pin_text")
                                        )
                                        IconButton(onClick = onRegeneratePin, modifier = Modifier.size(44.dp)) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh PIN")
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        IconButton(
                                            onClick = { clipboard.setText(AnnotatedString(serverState.url)) },
                                            modifier = Modifier.size(44.dp)
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy URL")
                                        }
                                        OutlinedButton(
                                            onClick = onToggleServer,
                                            modifier = Modifier.height(44.dp)
                                        ) {
                                            Text("Stop")
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = {
                                        mediaPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    Icon(Icons.Rounded.PermMedia, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Share Media")
                                }
                                FilledTonalButton(
                                    onClick = { docPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    Icon(Icons.Rounded.FolderShared, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add File")
                                }
                            }
                        }

                        AnimatedVisibility(visible = activeTelemetry.isActive) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    val pct = if (activeTelemetry.totalBytes > 0) {
                                        (activeTelemetry.transferredBytes.toFloat() / activeTelemetry.totalBytes.toFloat()).coerceIn(0f, 1f)
                                    } else 0.5f
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${activeTelemetry.direction}: ${activeTelemetry.fileName}",
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "${(pct * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    LinearProgressIndicator(
                                        progress = { pct },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(7.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = FormatUtils.formatSpeed(activeTelemetry.speedBytesPerSec),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = FormatUtils.formatEta(activeTelemetry.etaSeconds),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. SMB2 & Local Wi-Fi Peer Scanner Card
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(22.dp))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Computer, contentDescription = "SMB & LAN", tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text("LAN SMB2 & Wi-Fi Peers", style = MaterialTheme.typography.titleLarge)
                                    Text(
                                        text = "Discover SMB shares (445) & Venushan peers",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = onScanNetwork,
                                enabled = !isScanning,
                                modifier = Modifier.height(44.dp)
                            ) {
                                if (isScanning) {
                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                } else {
                                    Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isScanning) "Scanning" else "Scan")
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = targetIpInput,
                                onValueChange = { targetIpInput = it },
                                label = { Text("Device / SMB IP") },
                                placeholder = { Text("192.168.1.50") },
                                singleLine = true,
                                modifier = Modifier.weight(1.3f)
                            )
                            OutlinedTextField(
                                value = targetPinInput,
                                onValueChange = { targetPinInput = it },
                                label = { Text("Peer PIN") },
                                placeholder = { Text("123456") },
                                singleLine = true,
                                modifier = Modifier.weight(0.9f)
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { if (targetIpInput.isNotBlank()) onProbeSmbHost(targetIpInput) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                            ) {
                                Text("SMB2 Handshake")
                            }
                            Button(
                                onClick = {
                                    if (targetIpInput.isNotBlank() && targetPinInput.isNotBlank()) {
                                        onConnectPeer(targetIpInput, 8787, targetPinInput)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                            ) {
                                Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Connect Peer")
                            }
                        }

                        smbProbeResult?.let { probe ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = probe.message,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (probe.reachable) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                            )
                        }

                        if (discoveredDevices.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            discoveredDevices.forEach { dev ->
                                Surface(
                                    onClick = { targetIpInput = dev.hostIp },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (dev.type == LanDeviceType.SMB_SERVER) Icons.Rounded.Computer else Icons.Rounded.Devices,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(dev.name, style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                text = if (dev.smbDialect.isNotBlank()) "${dev.hostIp}:${dev.port} • ${dev.smbDialect}"
                                                else "${dev.hostIp}:${dev.port} • Venushan Peer",
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                        Text("Tap IP", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }

                        if (peerSession.statusMessage.isNotBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = peerSession.statusMessage,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        if (peerSession.token.isNotBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("Remote Peer Files:", style = MaterialTheme.typography.titleMedium)
                            peerSession.files.forEach { rf ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(rf.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(FormatUtils.formatBytes(rf.size), style = MaterialTheme.typography.labelSmall)
                                    }
                                    FilledTonalButton(onClick = { onDownloadPeerFile(rf) }) {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Receive")
                                    }
                                }
                            }

                            if (completedDownloads.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Push File from Vault to ${peerSession.peerIp}:", style = MaterialTheme.typography.titleMedium)
                                completedDownloads.take(5).forEach { localItem ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = localItem.fileName,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(onClick = { onSendToPeer(localItem) }) {
                                            Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Send")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (transferLogs.isNotEmpty()) {
                item {
                    Text("Encrypted Transfer History", style = MaterialTheme.typography.titleLarge)
                }
                items(transferLogs, key = { it.id }) { log ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Encrypted",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(log.fileName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${log.direction} • ${log.protocol} • ${log.peerAddress} • ${FormatUtils.formatBytes(log.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = FormatUtils.formatSpeed(log.avgSpeedBytesPerSec),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}
