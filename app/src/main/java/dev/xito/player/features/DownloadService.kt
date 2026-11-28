package dev.xito.player.features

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
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.xito.player.MainActivity
import dev.xito.player.R
import dev.xito.player.data.I18n
import dev.xito.player.data.MediaRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/** Las descargas siguen aunque salgas de la app: notificación con el progreso y aviso al terminar. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val active = AtomicInteger(0)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, I18n.L("Descargas"), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        ServiceCompat.startForeground(this, ID, build(I18n.L("Preparando la descarga…"), 0f, true), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        watcher = scope.launch {
            Resolver.downloads.collectLatest { list ->
                val running = list.filter { !it.done && !it.failed }
                if (running.isEmpty()) return@collectLatest
                val avg = running.map { it.progress }.average().toFloat()
                val title = if (running.size == 1) running[0].title else I18n.L("{0} descargas", running.size)
                nm.notify(ID, build(title, avg, avg <= 0f))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val url = intent?.getStringExtra(EXTRA_URL) ?: return START_NOT_STICKY.also { if (active.get() == 0) stopSelf() }
        val audio = intent.getBooleanExtra(EXTRA_AUDIO, false)
        active.incrementAndGet()
        scope.launch {
            val uri = Resolver.download(applicationContext, url, audio)
            val nm = getSystemService(NotificationManager::class.java)
            val last = Resolver.downloads.value.lastOrNull { it.done || it.failed }
            if (dev.xito.player.data.Prefs.settings.value.notifyDownloads) nm.notify((System.currentTimeMillis() % 100000).toInt() + 1000, NotificationCompat.Builder(this@DownloadService, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(if (uri != null) I18n.L("Descarga terminada") else I18n.L("No se pudo descargar"))
                .setContentText(last?.title ?: url)
                .setContentIntent(openApp())
                .setAutoCancel(true).build())
            if (uri != null) MediaRepo.refresh(applicationContext)
            if (active.decrementAndGet() <= 0) { ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun openApp() = PendingIntent.getActivity(this, 7, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun build(title: String, progress: Float, indeterminate: Boolean) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(title)
        .setContentText(if (indeterminate) I18n.L("Descargando…") else I18n.L("Descargando… {0} %", (progress * 100).toInt()))
        .setProgress(100, (progress * 100).toInt(), indeterminate)
        .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
        // Android 16 / One UI 8: aparece como "actualización en directo" en la Now Bar y en la barra de estado.
        .setRequestPromotedOngoing(true)
        .setShortCriticalText(if (indeterminate) "…" else "${(progress * 100).toInt()} %")
        .setContentIntent(openApp())
        .build()

    companion object {
        private const val CHANNEL = "downloads"
        private const val ID = 4242
        private const val EXTRA_URL = "url"
        private const val EXTRA_AUDIO = "audio"
        fun start(context: Context, url: String, audio: Boolean) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java).putExtra(EXTRA_URL, url).putExtra(EXTRA_AUDIO, audio))
        }
    }
}
