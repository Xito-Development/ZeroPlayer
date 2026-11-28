package dev.xito.player.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build

/** Recibe lo que dice el instalador de Android: pedir confirmación, terminado, cancelado o error. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        run {
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    if (confirm != null) Updater.onConfirmNeeded(context, confirm)
                }
                PackageInstaller.STATUS_SUCCESS -> Updater.onInstallEnded(context, ok = true, aborted = false, message = null)
                else -> Updater.onInstallEnded(context, ok = false, aborted = status == PackageInstaller.STATUS_FAILURE_ABORTED,
                    message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
            }
        }
    }

    companion object { const val ACTION = "dev.xito.player.INSTALL_STATUS" }
}

/** La versión nueva ya está puesta (Android cerró la app al instalar): aviso para volver a abrirla. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val v = Prefs.getString("installingVersion")
        if (v.isNullOrBlank()) return
        Prefs.putString("installingVersion", "")
        dev.xito.player.features.Notifier.updated(context, dev.xito.player.BuildConfig.VERSION_NAME)
    }
}
