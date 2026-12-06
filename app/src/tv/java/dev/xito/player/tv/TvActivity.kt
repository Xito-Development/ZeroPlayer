package dev.xito.player.tv

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.MediaRepo
import dev.xito.player.playback.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * ZeroPlayer TV: la app para Android TV, Google TV y Fire TV. Comparte el motor y las bibliotecas con la del móvil,
 * pero la interfaz está hecha para el mando (todo se mueve con las flechas y se elige con el botón central).
 */
class TvActivity : ComponentActivity() {
    private val perms: Array<String>
        get() = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        lifecycleScope.launch { MediaRepo.refresh(this@TvActivity) }
    }

    private fun hasPerms() = perms.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Player.init(this)
        if (TvReceiver.always) TvReceiverService.start(this) else TvReceiver.start(this)
        if (hasPerms()) lifecycleScope.launch { MediaRepo.refresh(this@TvActivity) } else runCatching { permLauncher.launch(perms) }
        handle(intent)
        setContent { TvTheme { TvApp(openPlayer) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        TvReceiver.foreground = true
        TvReceiver.start(this) // por si ha cambiado la dirección (otra wifi)
        // Algo llegó del móvil con la app cerrada: al abrirla, directamente al reproductor.
        if (TvReceiver.pendingShow) { TvReceiver.pendingShow = false; if (Player.state.value.current != null) openPlayer.value = true }
        if (hasPerms()) lifecycleScope.launch { MediaRepo.refresh(this@TvActivity) }
    }

    override fun onPause() {
        super.onPause()
        TvReceiver.foreground = false
    }

    /** Mientras suena un vídeo, la tele no se apaga ni pone el salvapantallas. */
    fun keepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun handle(i: Intent?) {
        if (i == null) return
        if (i.getBooleanExtra("player", false)) openPlayer.value = true
        if (i.action == Intent.ACTION_VIEW) {
            val uri = i.data ?: return
            // Nada de archivos internos de la propia app que otra app intente pasar.
            if (uri.scheme == "file" && uri.path?.startsWith(applicationInfo.dataDir) != false) return
            val name = MediaRepo.displayName(this, uri)
            val video = i.type?.startsWith("audio") != true && !MediaEntry.isAudioName(name)
            Player.externalQueue = false
            Player.playQueue(listOf(MediaEntry.external(uri, name, video)), 0)
            openPlayer.value = true
        }
    }

    companion object {
        /** Pide abrir el reproductor (algo ha empezado a sonar). */
        val openPlayer = MutableStateFlow(false)
    }
}
