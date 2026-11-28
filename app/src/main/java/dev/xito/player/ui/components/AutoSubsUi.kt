package dev.xito.player.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.xito.player.data.I18n
import dev.xito.player.features.AutoSubs
import dev.xito.player.features.VoiceAssistant
import dev.xito.player.playback.Player

/** Los subtítulos automáticos encima del vídeo (suben un poco si se ven los controles). */
@Composable
fun AutoSubsOverlay(lifted: Boolean, small: Boolean, modifier: Modifier = Modifier) {
    val lang by AutoSubs.lang.collectAsState()
    if (lang == null) return
    val cues by AutoSubs.cues.collectAsState()
    val status by AutoSubs.status.collectAsState()
    val pos by Player.position.collectAsState()
    val cue by remember(cues) { derivedStateOf { cues.lastOrNull { it.start <= pos && pos <= it.end } } }
    val bottom by animateDpAsState(if (lifted) 150.dp else if (small) 8.dp else 36.dp, tween(250), label = "subsLift")
    Box(modifier.fillMaxWidth().padding(bottom = bottom, start = 24.dp, end = 24.dp), contentAlignment = Alignment.BottomCenter) {
        AnimatedContent(cue to status, transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(120)) }, label = "subs") { (c, st) ->
            val text = c?.let { it.translated ?: it.text } ?: st
            if (text != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text,
                    Modifier.widthIn(max = 640.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = if (c != null) 0.62f else 0.45f)).padding(horizontal = 10.dp, vertical = 4.dp),
                    color = if (c != null) Color.White else Color.White.copy(alpha = 0.8f),
                    fontSize = if (small) 12.sp else if (c != null) 19.sp else 14.sp,
                    fontWeight = if (c != null) FontWeight.Medium else FontWeight.Normal,
                    textAlign = TextAlign.Center, lineHeight = if (small) 15.sp else 25.sp,
                )
            }
        }
    }
}

/** En la hoja de "Audio y subtítulos": encender los automáticos, el idioma que se habla y traducir. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoSubsSection() {
    val context = LocalContext.current
    val lang by AutoSubs.lang.collectAsState()
    val translate by AutoSubs.translate.collectAsState()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(I18n.L("Subtítulos automáticos"), style = MaterialTheme.typography.titleSmall)
                Text(I18n.L("El móvil escucha el vídeo y lo pasa a texto, sin conexión"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(lang != null, { on -> if (on) AutoSubs.start(context, AutoSubs.lastLang()) else AutoSubs.stop() })
        }
        if (lang != null) {
            Text(I18n.L("Idioma que se habla en el vídeo"), Modifier.padding(top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VoiceAssistant.speechLangs.forEach { (code, name) -> FilterChip(lang == code, { if (lang != code) AutoSubs.start(context, code) }, label = { Text(name) }) }
            }
            if (lang != I18n.code) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.L("Traducir a mi idioma"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(translate, { AutoSubs.translate.value = it; lang?.let { l -> AutoSubs.start(context, l) } })
            }
            Text(I18n.L("Es aproximado: funciona mejor con voz clara y poca música."), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
