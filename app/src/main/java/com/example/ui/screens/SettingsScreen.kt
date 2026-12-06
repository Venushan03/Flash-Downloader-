package com.example.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentPasteSearch
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppSettings

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onToggleDarkMode: (Boolean) -> Unit,
    onSetMaxSegments: (Int) -> Unit,
    onSetMaxConcurrent: (Int) -> Unit,
    onToggleTurboMode: (Boolean) -> Unit,
    onSetSpeedLimit: (Int) -> Unit,
    onToggleOvenBell: (Boolean) -> Unit,
    onTestOvenBell: () -> Unit,
    onToggleClipboardDetect: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleSha256: (Boolean) -> Unit,
    onToggleExportPublic: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(22.dp))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Appearance & Sound", style = MaterialTheme.typography.titleLarge)

                        SettingsToggleRow(
                            icon = Icons.Rounded.DarkMode,
                            title = "Dark Mode",
                            subtitle = "Cyber-Obsidian high-contrast interface",
                            checked = settings.darkMode,
                            onCheckedChange = onToggleDarkMode,
                            testTag = "dark_mode_switch"
                        )

                        SettingsToggleRow(
                            icon = Icons.Rounded.NotificationsActive,
                            title = "Oven Bell Completion Sound",
                            subtitle = "Play crisp oven ding chime when downloads finish",
                            checked = settings.ovenBellEnabled,
                            onCheckedChange = onToggleOvenBell,
                            testTag = "oven_bell_switch"
                        )

                        FilledTonalButton(
                            onClick = onTestOvenBell,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("test_oven_bell_button")
                        ) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Test Oven Bell Sound")
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(22.dp))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("MDM Turbo Download Engine", style = MaterialTheme.typography.titleLarge)

                        SettingsToggleRow(
                            icon = Icons.Rounded.Bolt,
                            title = "Multi-Segment Turbo Mode",
                            subtitle = "Split files into parallel byte-range connections",
                            checked = settings.turboMode,
                            onCheckedChange = onToggleTurboMode,
                            testTag = "turbo_mode_switch"
                        )

                        Text("Parallel Streams Per File: ${settings.maxSegments}", style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(4, 8, 16, 32).forEach { seg ->
                                FilterChip(
                                    selected = settings.maxSegments == seg,
                                    onClick = { onSetMaxSegments(seg) },
                                    label = { Text("${seg}x") }
                                )
                            }
                        }

                        Text("Active Queue Concurrency: ${settings.maxConcurrentDownloads}", style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(1, 2, 3, 4, 6).forEach { c ->
                                FilterChip(
                                    selected = settings.maxConcurrentDownloads == c,
                                    onClick = { onSetMaxConcurrent(c) },
                                    label = { Text("$c files") }
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Bandwidth Cap", style = MaterialTheme.typography.labelLarge)
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val caps = listOf(
                                0 to "Unlimited",
                                512 to "512 KB/s",
                                2048 to "2 MB/s",
                                5120 to "5 MB/s",
                                10240 to "10 MB/s"
                            )
                            caps.forEach { (kbps, label) ->
                                FilterChip(
                                    selected = settings.speedLimitKbps == kbps,
                                    onClick = { onSetSpeedLimit(kbps) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(22.dp))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Smart Automation & Security", style = MaterialTheme.typography.titleLarge)

                        SettingsToggleRow(
                            icon = Icons.Rounded.ContentPasteSearch,
                            title = "Auto-Detect Clipboard Media Links",
                            subtitle = "Prompt to download copied URLs on app focus",
                            checked = settings.clipboardAutoDetect,
                            onCheckedChange = onToggleClipboardDetect,
                            testTag = "clipboard_detect_switch"
                        )

                        SettingsToggleRow(
                            icon = Icons.Rounded.Wifi,
                            title = "Wi-Fi Only Downloads",
                            subtitle = "Pause cellular downloads to save mobile data",
                            checked = settings.wifiOnlyDownloads,
                            onCheckedChange = onToggleWifiOnly,
                            testTag = "wifi_only_switch"
                        )

                        SettingsToggleRow(
                            icon = Icons.Rounded.Security,
                            title = "Auto SHA-256 Integrity Check",
                            subtitle = "Verify checksum after download merge",
                            checked = settings.autoComputeSha256,
                            onCheckedChange = onToggleSha256,
                            testTag = "sha256_switch"
                        )

                        SettingsToggleRow(
                            icon = Icons.Rounded.DownloadForOffline,
                            title = "Export Copy to Device Downloads",
                            subtitle = "Save files in Downloads/Venushan Downloader",
                            checked = settings.exportToPublicDownloads,
                            onCheckedChange = onToggleExportPublic,
                            testTag = "export_downloads_switch"
                        )
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "Venushan Downloader",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Created by Venushan • Ad-Free High-Speed Multi-Segment Engine, Media Extractor, Format Converter & ChaCha20 E2EE LAN/SMB Share.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
