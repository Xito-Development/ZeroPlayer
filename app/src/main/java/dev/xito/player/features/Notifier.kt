package dev.xito.player.features

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.xito.player.MainActivity
import dev.xito.player.R
import dev.xito.player.data.I18n
import dev.xito.player.data.Prefs
import dev.xito.player.data.Updater
import java.util.concurrent.TimeUnit

/**
 * Avisos de ZeroPlayer (cada tipo se puede apagar en Ajustes → Notificaciones):
 * versión nueva, actualización lista para instalar, vídeos y canciones nuevos en el teléfono
 * y "Sigue viendo" para un vídeo que dejaste a medias. Una tarea en segundo plano los revisa cada pocas horas.
 */
object Notifier {
    const val CH_UPDATES = "updates"
    const val CH_LIBRARY = "library"
    const val CH_REMINDERS = "reminders"
    private const val ID_UPDATE = 4100
    private const val ID_MEDIA = 4200
    private const val ID_CONTINUE = 4300
    private const val WORK = "zeroplayer-background-check"

    fun channels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_UPDATES, I18n.L("Actualizaciones"), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_LIBRARY, I18n.L("Vídeos y música nuevos"), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_REMINDERS, I18n.L("Sigue viendo"), NotificationManager.IMPORTANCE_LOW))
    }

    /** Programa la revisión en segundo plano (cada 6 horas, solo si hay batería suficiente). */
    fun schedule(context: Context) {
        channels(context)
        val req = PeriodicWorkRequestBuilder<CheckWorker>(6, TimeUnit.HOURS, 1, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .setInitialDelay(2, TimeUnit.HOURS)
            .build()
        runCatching { WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req) }
    }

    private fun allowed(context: Context) =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(context: Context, code: Int, extra: String? = null) = PendingIntent.getActivity(
        context, code,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).apply { if (extra != null) putExtra("zp.open", extra) },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun post(context: Context, id: Int, channel: String, title: String, text: String, open: String? = null, big: String? = null) {
        if (!allowed(context)) return
        channels(context)
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF19C37D.toInt())
            .setContentTitle(title).setContentText(text)
            .apply { if (big != null) setStyle(NotificationCompat.BigTextStyle().bigText(big)) }
            .setContentIntent(openApp(context, id, open))
            .setAutoCancel(true)
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(id, n) }
    }

    fun cancelUpdate(context: Context) = runCatching { context.getSystemService(NotificationManager::class.java).cancel(ID_UPDATE) }

    /** Versión nueva (una sola vez por versión). */
    fun updateAvailable(context: Context, version: String, notes: String) {
        if (!Prefs.settings.value.notifyUpdates || Prefs.getString("notifiedUpdate") == version) return
        Prefs.putString("notifiedUpdate", version)
        val (title, items) = Updater.notesFor(notes)
        post(context, ID_UPDATE, CH_UPDATES, I18n.L("ZeroPlayer {0} disponible", version),
            title.ifBlank { I18n.L("Toca para ver las novedades y decidir si actualizar") },
            open = "update", big = (listOf(title) + items.take(4).map { "• $it" }).filter { it.isNotBlank() }.joinToString("\n"))
    }

    /** La actualización terminó de bajar mientras la app estaba en segundo plano. */
    fun updateReady(context: Context, version: String) {
        if (!Prefs.settings.value.notifyUpdates) return
        post(context, ID_UPDATE, CH_UPDATES, I18n.L("ZeroPlayer {0} descargada", version), I18n.L("Toca para decidir si instalarla ahora"), open = "update")
    }

    /** Recién actualizada desde la propia app (Android la cierra al instalar). */
    fun updated(context: Context, version: String) {
        cancelUpdate(context)
        post(context, ID_UPDATE, CH_UPDATES, I18n.L("ZeroPlayer actualizado a {0}", version), I18n.L("Toca para abrirlo y ver las novedades"))
    }

    /** Cuenta vídeos y canciones añadidos al teléfono desde la última vez que se abrió la app. */
    private fun newMedia(context: Context) {
        if (!Prefs.settings.value.notifyNewMedia) return
        val since = Prefs.getString("mediaSeenAt")?.toLongOrNull() ?: run { markMediaSeen(); return }
        val already = Prefs.getString("mediaNotifiedAt")?.toLongOrNull() ?: 0
        val from = maxOf(since, already)
        fun count(uri: android.net.Uri, extra: String? = null): Int = runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.DATE_ADDED} > ?" + (extra?.let { " AND $it" } ?: ""), arrayOf(from.toString()), null)?.use { it.count } ?: 0
        }.getOrDefault(0)
        val v = count(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        val a = count(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "${MediaStore.Audio.Media.IS_MUSIC} != 0")
        if (v + a == 0) return
        Prefs.putString("mediaNotifiedAt", (System.currentTimeMillis() / 1000).toString())
        val text = when {
            v > 0 && a > 0 -> I18n.L("{0} vídeos y {1} canciones nuevos", v, a)
            v == 1 -> I18n.L("1 vídeo nuevo")
            v > 1 -> I18n.L("{0} vídeos nuevos", v)
            a == 1 -> I18n.L("1 canción nueva")
            else -> I18n.L("{0} canciones nuevas", a)
        }
        post(context, ID_MEDIA, CH_LIBRARY, I18n.L("Novedades en tu biblioteca"), text, open = if (v > 0) "videos" else "music")
    }

    /** La app guarda cuándo se vio la biblioteca por última vez (lo nuevo se cuenta desde ahí). */
    fun markMediaSeen() = Prefs.putString("mediaSeenAt", (System.currentTimeMillis() / 1000).toString())

    /** "Sigue viendo": un vídeo a medias que dejaste hace más de un día (una vez por vídeo). */
    private fun continueWatching(context: Context) {
        if (!Prefs.settings.value.notifyContinue) return
        val (title, frac, at) = Prefs.lastVideoInfo() ?: return
        val age = System.currentTimeMillis() - at
        if (at == 0L || frac !in 0.05f..0.92f || age < 20 * 3600_000L || age > 7 * 24 * 3600_000L) return
        val key = Prefs.lastVideoKey()
        if (Prefs.getString("remindedVideo") == key) return
        Prefs.putString("remindedVideo", key)
        post(context, ID_CONTINUE, CH_REMINDERS, I18n.L("Sigue viendo"), I18n.L("{0} · te quedaste en el {1} %", title, (frac * 100).toInt()), open = "continue")
    }

    class CheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val ctx = applicationContext
            Prefs.init(ctx)
            runCatching {
                if (Prefs.settings.value.autoUpdate && Prefs.settings.value.notifyUpdates) {
                    Updater.check(manual = false, minGapMs = 3 * 3600_000L)
                    // Solo se avisa: descargar e instalar lo confirma el usuario dentro de la app.
                    (Updater.state.value as? Updater.State.Available)?.let { updateAvailable(ctx, it.version, it.notes) }
                }
            }
            runCatching { newMedia(ctx) }
            runCatching { continueWatching(ctx) }
            return Result.success()
        }
    }
}
