package com.example.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.VenushanApp
import com.example.data.model.DownloadEntity
import com.example.data.model.DownloadStatus
import com.example.data.model.FormatUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var observerJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_ALL -> {
                (application as VenushanApp).downloadEngine.pauseAll()
                stopSelfIfIdle()
                return START_NOT_STICKY
            }
        }

        startForegroundWithInitialNotification()

        if (observerJob == null) {
            val app = application as VenushanApp
            observerJob = serviceScope.launch {
                app.database.downloadDao().observeAll().collectLatest { list ->
                    val active = list.filter {
                        it.status == DownloadStatus.DOWNLOADING ||
                            it.status == DownloadStatus.PROBING ||
                            it.status == DownloadStatus.MERGING ||
                            it.status == DownloadStatus.QUEUED
                    }
                    val serverRunning = app.wifiWebServer.serverState.value.isRunning

                    if (active.isEmpty() && !serverRunning) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        updateOngoingNotification(active, serverRunning, app.wifiWebServer.serverState.value.url)
                    }
                }
            }
        }

        return START_STICKY
    }

    private fun startForegroundWithInitialNotification() {
        val notif = buildProgressNotification(
            title = "Venushan Downloader Active",
            subtitle = "Preparing high-speed engine...",
            progress = 0,
            indeterminate = true,
            showPause = false
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID_ONGOING,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID_ONGOING, notif)
        }
    }

    private fun updateOngoingNotification(
        active: List<DownloadEntity>,
        serverRunning: Boolean,
        serverUrl: String
    ) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notif = if (active.isNotEmpty()) {
            val primary = active.firstOrNull { it.status == DownloadStatus.DOWNLOADING } ?: active.first()
            val totalSpeed = active.sumOf { it.speedBytesPerSec }
            val totalSize = active.sumOf { it.totalBytes.coerceAtLeast(0L) }
            val totalDone = active.sumOf { it.downloadedBytes }
            val pct = if (totalSize > 0L) ((totalDone * 100L) / totalSize).toInt().coerceIn(0, 100) else 0
            val title = if (active.size == 1) {
                primary.fileName
            } else {
                "Downloading ${active.size} files ($pct%)"
            }
            val sub = buildString {
                append(FormatUtils.formatSpeed(totalSpeed))
                if (primary.etaSeconds >= 0L) {
                    append(" • ")
                    append(FormatUtils.formatEta(primary.etaSeconds))
                }
                if (primary.segmentCount > 1) {
                    append(" • ${primary.segmentCount} streams")
                }
            }
            buildProgressNotification(
                title = title,
                subtitle = sub,
                progress = pct,
                indeterminate = totalSize <= 0L,
                showPause = true
            )
        } else {
            buildProgressNotification(
                title = "Venushan Wi-Fi Share Running",
                subtitle = "PIN-encrypted portal at $serverUrl",
                progress = 100,
                indeterminate = false,
                showPause = false
            )
        }
        manager.notify(NOTIFICATION_ID_ONGOING, notif)
    }

    private fun buildProgressNotification(
        title: String,
        subtitle: String,
        progress: Int,
        indeterminate: Boolean,
        showPause: Boolean
    ): android.app.Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ACTIVE)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(subtitle))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // Visible on Lock Screen!
            .setProgress(100, progress, indeterminate)

        if (showPause) {
            val pauseIntent = PendingIntent.getService(
                this,
                101,
                Intent(this, DownloadForegroundService::class.java).apply {
                    action = ACTION_PAUSE_ALL
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                android.R.drawable.ic_media_pause,
                "Pause All",
                pauseIntent
            )
        }

        return builder.build()
    }

    private fun stopSelfIfIdle() {
        serviceScope.launch {
            val app = application as VenushanApp
            val active = app.database.downloadDao().getActiveOrQueued()
            if (active.isEmpty() && !app.wifiWebServer.serverState.value.isRunning) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ACTIVE = "venushan_active_downloads"
        const val CHANNEL_COMPLETED = "venushan_completed_downloads"
        const val NOTIFICATION_ID_ONGOING = 7001
        const val ACTION_PAUSE_ALL = "com.example.action.PAUSE_ALL"

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val activeChannel = NotificationChannel(
                    CHANNEL_ACTIVE,
                    context.getString(R.string.notif_channel_downloads),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.notif_channel_downloads_desc)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                }
                val doneChannel = NotificationChannel(
                    CHANNEL_COMPLETED,
                    context.getString(R.string.notif_channel_completed),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.notif_channel_completed_desc)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(activeChannel)
                nm.createNotificationChannel(doneChannel)
            }
        }

        fun startOrUpdate(context: Context) {
            ensureChannels(context)
            val intent = Intent(context, DownloadForegroundService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun notifyDownloadCompleted(context: Context, item: DownloadEntity) {
            ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val openIntent = PendingIntent.getActivity(
                context,
                item.id.hashCode(),
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, CHANNEL_COMPLETED)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Download Complete")
                .setContentText("${item.fileName} (${FormatUtils.formatBytes(item.totalBytes)})")
                .setContentIntent(openIntent)
                .setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            nm.notify(item.id.hashCode(), notif)
        }
    }
}
