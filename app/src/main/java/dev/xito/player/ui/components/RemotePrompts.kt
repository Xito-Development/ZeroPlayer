package dev.xito.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.xito.player.data.I18n
import dev.xito.player.features.WebRemote
import kotlinx.coroutines.delay

/**
 * Un navegador quiere entrar en el mando por internet con tu código: se pregunta aquí (además de la notificación).
 * Si no lo aceptas, no entra aunque haya acertado el código.
 */
@Composable
fun WebPairDialog() {
    val ask by WebRemote.pairAsk.collectAsState()
    val a = ask ?: return
    // Pasados 2 minutos y medio el navegador deja de esperar.
    LaunchedEffect(a.pid) { delay((150_000L - (System.currentTimeMillis() - a.at)).coerceAtLeast(0)); if (WebRemote.pairAsk.value?.pid == a.pid) WebRemote.pairAsk.value = null }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = {},
        icon = { Icon(Icons.Rounded.Devices, null) },
        title = { Text(I18n.L("¿Dejar entrar a este navegador?")) },
        text = { Text(I18n.L("{0} quiere usar el mando por internet. Si no has sido tú, recházalo.", a.ua)) },
        confirmButton = { androidx.compose.material3.TextButton({ WebRemote.decidePair(a.pid, true) }) { Text(I18n.L("Aceptar")) } },
        dismissButton = { androidx.compose.material3.TextButton({ WebRemote.decidePair(a.pid, false) }) { Text(I18n.L("Rechazar")) } },
    )
}

/**
 * Al abrir la app: si el control remoto web se apagó solo por no usarse, una tarjetita para volver a encenderlo
 * con un toque. Se va sola a los 15 s (y no vuelve a salir hasta que se apague otra vez).
 */
@Composable
fun RemoteRestartPopup(bottom: androidx.compose.ui.unit.Dp = 104.dp) {
    val context = LocalContext.current
    var show by remember { mutableStateOf(false) }
    val what = remember { WebRemote.idleOff }
    LaunchedEffect(Unit) {
        if (what.isBlank()) return@LaunchedEffect
        delay(1800) // que pase la animación de arranque
        show = true
        delay(15_000)
        if (show) { show = false; WebRemote.clearIdleOff() }
    }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = bottom), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(show, enter = slideInVertically(spring(0.7f, 380f)) { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            Column(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().shadow(12.dp, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Devices, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(I18n.L("¿Volver a activar el control remoto web?"), style = MaterialTheme.typography.titleSmall)
                        Text(I18n.L("Se apagó solo por no usarse. Actívalo para seguir manejando la música desde el Web Player."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Gap(12.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExpressiveTextButton(I18n.L("Ahora no"), null, { show = false; WebRemote.clearIdleOff() }, Modifier.weight(1f), primary = false, height = 44.dp)
                    ExpressiveTextButton(I18n.L("Activar"), Icons.Rounded.Check, { show = false; WebRemote.restartAfterIdle(context) }, Modifier.weight(1f), height = 44.dp)
                }
            }
        }
    }
}
