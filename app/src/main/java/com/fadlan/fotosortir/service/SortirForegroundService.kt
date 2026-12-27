package com.fadlan.fotosortir.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.fadlan.fotosortir.sorter.FotoSorterEngine
import com.fadlan.fotosortir.sorter.ProgressSortir
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class SortirForegroundService : Service() {

    private var job: Job? = null
    private var stopRequested = false

    companion object {
        const val CHANNEL_ID = "sortir_progress_channel"
        const val NOTIF_ID = 101
        const val ACTION_START = "com.fadlan.fotosortir.START"
        const val ACTION_STOP = "com.fadlan.fotosortir.STOP"
        const val ACTION_PROGRESS = "com.fadlan.fotosortir.PROGRESS"
        const val EXTRA_URI = "extra_uri"
        const val EXTRA_DRY_RUN = "extra_dry_run"
        const val EXTRA_PROGRESS = "extra_progress"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRequested = true
                job?.cancel()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val uriStr = intent?.getStringExtra(EXTRA_URI) ?: return START_NOT_STICKY
                val dryRun = intent.getBooleanExtra(EXTRA_DRY_RUN, false)
                val uri = Uri.parse(uriStr)

                createChannel()
                startForeground(NOTIF_ID, buildNotification(0, "Menyiapkan sortir..."))

                stopRequested = false
                job?.cancel()
                job = CoroutineScope(Dispatchers.IO).launch {
                    val engine = FotoSorterEngine(applicationContext)
                    engine.prosesFolder(
                        treeUri = uri,
                        dryRun = dryRun,
                        shouldStop = { stopRequested },
                        onProgress = { progress ->
                            updateNotification(progress)
                            sendProgressBroadcast(progress)
                        }
                    )
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    private fun sendProgressBroadcast(progress: ProgressSortir) {
        val broadcast = Intent(ACTION_PROGRESS).apply {
            setPackage(packageName)
            putExtra(EXTRA_PROGRESS, progress)
        }
        sendBroadcast(broadcast)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Proses Sortir Foto",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(percent: Int, text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Foto Sortir Offline ($percent%)")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_sort_alphabetically)
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(progress: ProgressSortir) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val text = if (progress.isDone) {
            "Selesai memproses ${progress.total} foto."
        } else {
            "${progress.current}/${progress.total}: ${progress.namaFile}"
        }
        manager.notify(NOTIF_ID, buildNotification(progress.percent, text))
    }

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
    }
}
