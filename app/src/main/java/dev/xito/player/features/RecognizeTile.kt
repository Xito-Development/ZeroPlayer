package dev.xito.player.features

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import dev.xito.player.MainActivity

/** Mosaico de Ajustes rápidos «¿Qué suena?» (como en Echo Music): abre ZeroPlayer escuchando. */
class RecognizeTile : TileService() {
    override fun onClick() {
        super.onClick()
        val open = Intent(this, MainActivity::class.java).putExtra("zp.open", "recognize").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 7, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(open)
        }
    }
}
