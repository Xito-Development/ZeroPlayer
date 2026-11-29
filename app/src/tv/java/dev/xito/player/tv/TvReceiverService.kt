package dev.xito.player.tv

import android.app.Notification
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
import androidx.core.content.ContextCompat
import dev.xito.player.R
import dev.xito.player.data.I18n

/** Mantiene la tele lista para recibir del móvil aunque salgas de la app (las teles cierran las apps en segundo plano). */
class TvReceiverService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("tv_receiver", I18n.L("Recibir del móvil"), NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, TvActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, "tv_receiver")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(I18n.L("Lista para recibir del móvil"))
            .setContentText(TvReceiver.name)
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) else startForeground(7, n)
        }
        TvReceiver.start(this)
        return START_STICKY
    }

    companion object {
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, TvReceiverService::class.java)) }
                .onFailure { TvReceiver.start(context) } // si Android no deja el servicio, al menos mientras la app esté abierta
        }
        fun stop(context: Context) { runCatching { context.stopService(Intent(context, TvReceiverService::class.java)) } }
    }
}

/** Al encender la tele (o al actualizar la app), vuelve a quedar lista para recibir. */
class TvBoot : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        dev.xito.player.data.Prefs.init(context)
        if (TvReceiver.always) TvReceiverService.start(context)
    }
}
