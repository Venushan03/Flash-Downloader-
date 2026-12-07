package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DownloadEntity
import com.example.data.model.FormatUtils
import com.example.engine.NetworkSpeedTestState
import com.example.network.QrMatrixGenerator
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.JetBrainsMonoFont
import com.example.ui.theme.NeonEmerald
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Kinetic app-opening splash animation featuring the creator name "VENUSHAN"
 * with staggered spring letters, orbital cyber rings, and glowing pulse aura.
 */
@Composable
fun VenushanOpeningSplash(onSplashFinished: () -> Unit) {
    val letters = remember { "VENUSHAN".toList() }
    val letterAnims = remember { letters.map { Animatable(0f) } }
    val ringScale = remember { Animatable(0.4f) }
    val subtitleAlpha = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }

    val infinite = rememberInfiniteTransition(label = "splash_glow")
    val glowPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "glow_phase"
    )

    LaunchedEffect(Unit) {
        launch {
            ringScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
        letterAnims.forEachIndexed { index, anim ->
            launch {
                delay(index * 75L)
                anim.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
        delay(550L)
        subtitleAlpha.animateTo(1f, tween(450))
        delay(1050L)
        exitAlpha.animateTo(0f, tween(320))
        onSplashFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .alpha(exitAlpha.value)
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF0E1B38), Color(0xFF070B14)),
                    radius = 1200f
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(280.dp)
                .scale(ringScale.value)
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                brush = Brush.sweepGradient(
                    listOf(CyberCyan, NeonEmerald, CyberViolet, CyberCyan)
                ),
                radius = size.minDimension * 0.46f,
                center = center,
                style = Stroke(width = 4.dp.toPx()),
                alpha = 0.45f
            )
            drawArc(
                color = CyberCyan,
                startAngle = glowPhase,
                sweepAngle = 95f,
                useCenter = false,
                style = Stroke(width = 6.dp.toPx()),
                alpha = 0.85f
            )
            drawArc(
                color = NeonEmerald,
                startAngle = glowPhase + 180f,
                sweepAngle = 75f,
                useCenter = false,
                style = Stroke(width = 5.dp.toPx()),
                alpha = 0.8f
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                letters.forEachIndexed { idx, ch ->
                    val progress = letterAnims[idx].value
                    val yOffset = ((1f - progress) * 48f).roundToInt()
                    Text(
                        text = ch.toString(),
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 38.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp
                        ),
                        color = if (idx % 2 == 0) CyberCyan else Color.White,
                        modifier = Modifier
                            .offset { IntOffset(0, yOffset) }
                            .scale(0.6f + 0.4f * progress)
                            .alpha(progress.coerceIn(0f, 1f))
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "DOWNLOADER • TURBO ENGINE",
                style = MaterialTheme.typography.labelLarge,
                color = NeonEmerald,
                letterSpacing = 3.sp,
                modifier = Modifier.alpha(subtitleAlpha.value)
            )
        }
    }
}

/**
 * Multi-segment MDM/IDM-style parallel chunk progress visualizer.
 */
@Composable
fun SegmentedProgressVisualizer(
    segments: List<Float>,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "seg_pulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.65f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(750, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(6.dp))
    ) {
        val count = segments.size.coerceAtLeast(1)
        val gap = if (count > 1) 3.dp.toPx() else 0f
        val segWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)

        for (i in 0 until count) {
            val left = i * (segWidth + gap)
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(left, 0f),
                size = Size(segWidth, size.height),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            )
            val fillFrac = segments[i].coerceIn(0f, 1f)
            if (fillFrac > 0f) {
                val segColor = if (fillFrac >= 0.99f) secondary else primary
                drawRoundRect(
                    color = segColor.copy(alpha = if (isActive && fillFrac < 0.99f) pulse else 1f),
                    topLeft = Offset(left, 0f),
                    size = Size(segWidth * fillFrac, size.height),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
            }
        }
    }
}

/**
 * Persistent floating progress bar overlay shown across all tabs while downloads are active.
 */
@Composable
fun FloatingProgressOverlay(
    activeDownloads: List<DownloadEntity>,
    totalSpeed: Long,
    onPauseAll: () -> Unit,
    onTapOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier
) {
    var cachedDownloads by remember { mutableStateOf<List<DownloadEntity>>(emptyList()) }
    if (activeDownloads.isNotEmpty()) {
        cachedDownloads = activeDownloads
    }

    AnimatedVisibility(
        visible = activeDownloads.isNotEmpty(),
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier
    ) {
        val displayList = activeDownloads.ifEmpty { cachedDownloads }
        val primary = displayList.firstOrNull() ?: return@AnimatedVisibility
        val totalBytes = displayList.sumOf { it.totalBytes.coerceAtLeast(0L) }
        val doneBytes = displayList.sumOf { it.downloadedBytes }
        val pct = if (totalBytes > 0L) ((doneBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)) else 0.4f

        Surface(
            onClick = onTapOpenDownloads,
            shape = RoundedCornerShape(18.dp),
            tonalElevation = 8.dp,
            shadowElevation = 10.dp,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                .testTag("floating_progress_overlay")
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = "Active speed",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (displayList.size == 1) primary.fileName
                            else "${displayList.size} Active High-Speed Downloads",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${FormatUtils.formatSpeed(totalSpeed)} • ${FormatUtils.formatEta(primary.etaSeconds)} • ${(pct * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    IconButton(
                        onClick = onPauseAll,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("overlay_pause_all_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Pause,
                            contentDescription = "Pause all active downloads",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                SegmentedProgressVisualizer(
                    segments = primary.segmentProgressList,
                    isActive = true
                )
            }
        }
    }
}

/**
 * Animated packet transfer bridge shown across devices during LAN/SMB/Wi-Fi transfers.
 */
@Composable
fun AnimatedTransferBridge(
    isActive: Boolean,
    label: String,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "lan_bridge")
    val flowOffset by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing)),
        label = "flow"
    )
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = "Encrypted transfer",
                tint = secondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
        ) {
            val y = size.height / 2f
            drawLine(
                color = primary.copy(alpha = 0.25f),
                start = Offset(12f, y),
                end = Offset(size.width - 12f, y),
                strokeWidth = 4.dp.toPx()
            )
            val packets = 5
            for (i in 0 until packets) {
                val t = ((flowOffset + i / packets.toFloat()) % 1f)
                val x = 16f + t * (size.width - 32f)
                drawCircle(
                    color = if (isActive) secondary else primary.copy(alpha = 0.65f),
                    radius = if (isActive) 6.dp.toPx() else 4.dp.toPx(),
                    center = Offset(x, y)
                )
            }
        }
    }
}

/**
 * Pure Canvas QR Code Renderer for sharing Local Wi-Fi URL across devices.
 */
@Composable
fun QrCodeCanvas(
    content: String,
    modifier: Modifier = Modifier
) {
    val matrix = remember(content) { QrMatrixGenerator.generate(content) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        modifier = modifier.padding(4.dp)
    ) {
        Canvas(
            modifier = Modifier
                .padding(12.dp)
                .size(156.dp)
        ) {
            val n = matrix.size
            val cell = size.minDimension / n.toFloat()
            for (r in 0 until n) {
                for (c in 0 until n) {
                    if (matrix[r][c]) {
                        drawRect(
                            color = Color(0xFF070B14),
                            topLeft = Offset(c * cell, r * cell),
                            size = Size(cell + 0.5f, cell + 0.5f)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact animated network speed odometer card shown below the Downloads header.
 * Detects connected network/server and runs continuous speed tests with Start/Stop control.
 */
@Composable
fun CompactSpeedOdometerCard(
    state: NetworkSpeedTestState,
    onToggleStartStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Non-linear scale so both 1–10 Mbps and 50–200 Mbps fill the odometer expressively
    val targetRatio = if (state.currentMbps <= 0.01f) 0f else {
        (ln(1.0 + state.currentMbps.toDouble()) / ln(1.0 + 180.0)).toFloat().coerceIn(0.03f, 1f)
    }

    val animatedRatio by animateFloatAsState(
        targetValue = targetRatio,
        animationSpec = spring(
            dampingRatio = 0.68f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "odometer_needle"
    )

    val animatedSpeed by animateFloatAsState(
        targetValue = state.currentMbps,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "odometer_digits"
    )

    val infinite = rememberInfiniteTransition(label = "odometer_pulse")
    val sweepShimmer by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
        label = "sweep_shimmer"
    )

    val buttonContainer by animateColorAsState(
        targetValue = if (state.isRunning) MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
        else MaterialTheme.colorScheme.primaryContainer,
        label = "speed_btn_bg"
    )
    val buttonContent by animateColorAsState(
        targetValue = if (state.isRunning) MaterialTheme.colorScheme.error
        else MaterialTheme.colorScheme.primary,
        label = "speed_btn_fg"
    )

    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val needleGlowColor = if (state.isRunning) NeonEmerald else CyberCyan

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (state.isRunning) NeonEmerald.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                RoundedCornerShape(18.dp)
            )
            .testTag("speed_odometer_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            // Compact Animated Odometer Gauge
            Box(
                contentAlignment = Alignment.BottomCenter,
                modifier = Modifier.size(width = 86.dp, height = 68.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val startAngle = 145f
                    val totalSweep = 250f
                    val strokeW = 6.dp.toPx()
                    val pad = strokeW / 2f + 3.dp.toPx()
                    val diameter = (size.minDimension - pad * 2f).coerceAtLeast(10f)
                    val arcTopLeft = Offset((size.width - diameter) / 2f, 4.dp.toPx())
                    val arcSize = Size(diameter, diameter)
                    val center = Offset(arcTopLeft.x + diameter / 2f, arcTopLeft.y + diameter / 2f)
                    val radius = diameter / 2f

                    // Outer ambient sweep when running
                    if (state.isRunning) {
                        drawArc(
                            color = NeonEmerald.copy(alpha = 0.30f),
                            startAngle = startAngle + sweepShimmer * (totalSweep - 45f),
                            sweepAngle = 45f,
                            useCenter = false,
                            topLeft = Offset(arcTopLeft.x - 4.dp.toPx(), arcTopLeft.y - 4.dp.toPx()),
                            size = Size(diameter + 8.dp.toPx(), diameter + 8.dp.toPx()),
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }

                    // Background arc
                    drawArc(
                        color = trackColor,
                        startAngle = startAngle,
                        sweepAngle = totalSweep,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )

                    // Active colored speed arc
                    val activeSweep = (totalSweep * animatedRatio).coerceAtLeast(if (state.isRunning) 8f else 0f)
                    if (activeSweep > 0f) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                listOf(CyberCyan, NeonEmerald, CyberViolet, CyberCyan)
                            ),
                            startAngle = startAngle,
                            sweepAngle = activeSweep,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                    }

                    // Calibrated odometer ticks
                    val tickCount = 10
                    for (i in 0..tickCount) {
                        val frac = i / tickCount.toFloat()
                        val deg = startAngle + frac * totalSweep
                        val rad = deg * (PI / 180.0)
                        val innerR = radius - 10.dp.toPx()
                        val outerR = radius - 6.dp.toPx()
                        drawLine(
                            color = if (frac <= animatedRatio) needleGlowColor else trackColor.copy(alpha = 0.9f),
                            start = Offset(
                                center.x + (cos(rad) * innerR).toFloat(),
                                center.y + (sin(rad) * innerR).toFloat()
                            ),
                            end = Offset(
                                center.x + (cos(rad) * outerR).toFloat(),
                                center.y + (sin(rad) * outerR).toFloat()
                            ),
                            strokeWidth = if (i % 2 == 0) 2.dp.toPx() else 1.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // Animated needle
                    val needleDeg = startAngle + animatedRatio * totalSweep
                    val needleRad = needleDeg * (PI / 180.0)
                    val needleLen = radius - 9.dp.toPx()
                    val tip = Offset(
                        center.x + (cos(needleRad) * needleLen).toFloat(),
                        center.y + (sin(needleRad) * needleLen).toFloat()
                    )
                    drawLine(
                        color = needleGlowColor,
                        start = center,
                        end = tip,
                        strokeWidth = 2.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawCircle(color = needleGlowColor, radius = 4.dp.toPx(), center = center)
                    drawCircle(color = Color.White, radius = 1.8.dp.toPx(), center = center)
                }

                // Mini digital odometer pill
                Text(
                    text = String.format("%.1f", animatedSpeed),
                    fontFamily = JetBrainsMonoFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = if (state.isRunning) NeonEmerald else MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            // Network & Connected Server Details
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Wifi,
                        contentDescription = null,
                        tint = if (state.isRunning) NeonEmerald else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${state.networkType} • ${if (state.pingMs > 0) "${state.pingMs}ms" else state.statusLabel}",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = if (state.isRunning) NeonEmerald else MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = "Server: ${state.detectedServer}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = if (state.isRunning) {
                        "${String.format("%.1f", animatedSpeed)} Mbps • Peak ${String.format("%.1f", state.peakMbps)}"
                    } else if (state.peakMbps > 0f) {
                        "Stopped • Last Peak ${String.format("%.1f", state.peakMbps)} Mbps"
                    } else {
                        "0.0 Mbps • Tap Start for live test"
                    },
                    fontFamily = JetBrainsMonoFont,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Start / Stop Continuous Speed Test Button
            FilledTonalButton(
                onClick = onToggleStartStop,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = buttonContainer,
                    contentColor = buttonContent
                ),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .height(44.dp)
                    .testTag("speed_test_toggle_button")
            ) {
                Icon(
                    imageVector = if (state.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = if (state.isRunning) "Stop speed test" else "Start speed test",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (state.isRunning) "Stop" else "Start",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

