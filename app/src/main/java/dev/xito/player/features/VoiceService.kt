package dev.xito.player.features

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.xito.player.R
import dev.xito.player.data.I18n
import dev.xito.player.data.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * «Escuchar siempre»: mantiene el asistente de voz encendido aunque la app esté cerrada o la pantalla apagada,
 * con una notificación fija (Android lo exige para usar el micrófono en segundo plano).
 */
class VoiceService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var acquired = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, I18n.L("Asistente de voz"), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val stop = PendingIntent.getService(this, 41, Intent(this, VoiceService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 42, Intent(this, dev.xito.player.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(I18n.L("Te escucho: di «{0}…»", VoiceAssistant.wakeWord))
            .setContentText(I18n.L("Por ejemplo: «{0} pon…», «{0} pausa», «{0} qué suena»", VoiceAssistant.wakeWord))
            .setContentIntent(open).setOngoing(true).setSilent(true)
            .addAction(0, I18n.L("Dejar de escuchar"), stop)
            .build()
        val ok = runCatching {
            ServiceCompat.startForeground(this, ID, n, if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        }.isSuccess
        if (!ok) { stopSelf(); return }
        VoiceAssistant.init(this)
        VoiceAssistant.acquire(this); acquired = true
        // Si apagas el asistente o «Escuchar siempre» en Ajustes, se para.
        scope.launch { Prefs.settings.collectLatest { s -> if (!s.voice || !s.voiceAlways) stopSelf() } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { Prefs.update { it.copy(voiceAlways = false) }; stopSelf() }
        return START_STICKY
    }

    override fun onDestroy() {
        if (acquired) VoiceAssistant.release()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "voice_always"
        private const val ID = 8650
        private const val STOP = "dev.xito.player.VOICE_STOP"

        fun start(context: Context) {
            val s = Prefs.settings.value
            if (!s.voice || !s.voiceAlways) return
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
            runCatching { ContextCompat.startForegroundService(context, Intent(context, VoiceService::class.java)) }
        }

        fun stop(context: Context) { runCatching { context.stopService(Intent(context, VoiceService::class.java)) } }
    }
}
