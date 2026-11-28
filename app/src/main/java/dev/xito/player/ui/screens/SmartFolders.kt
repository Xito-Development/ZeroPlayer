@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.xito.player.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.xito.player.data.I18n
import dev.xito.player.data.Library
import dev.xito.player.data.MediaRepo
import dev.xito.player.ui.components.Gap

/** Tipos de carpeta inteligente, en el mismo orden que [Library.SmartFolder.type]. */
val SmartTypes = listOf("Carpeta del móvil", "Artista", "Álbum", "Contiene el texto", "Añadidas hace poco")

/** Crear una carpeta inteligente: nombre, regla y valor (con sugerencias de la biblioteca). */
@Composable
fun SmartFolderDialog(onDismiss: () -> Unit) {
    val audios by MediaRepo.audios.collectAsState()
    var name by remember { mutableStateOf("") }
    var type by remember { mutableIntStateOf(0) }
    var value by remember { mutableStateOf("") }
    var nameTouched by remember { mutableStateOf(false) }
    val suggestions = remember(type, audios) {
        when (type) {
            0 -> MediaRepo.folders(audios).sortedByDescending { it.items.size }.map { it.path to it.name }
            1 -> MediaRepo.artists(audios).sortedByDescending { it.tracks.size }.map { it.name to it.name }
            2 -> MediaRepo.albums(audios).sortedByDescending { it.tracks.size }.map { it.name to it.name }
            4 -> listOf("7" to I18n.L("7 días"), "30" to I18n.L("30 días"), "90" to I18n.L("3 meses"), "365" to I18n.L("1 año"))
            else -> emptyList()
        }.take(24)
    }
    val count = remember(type, value, audios) { if (value.isBlank()) 0 else Library.smartItems(Library.SmartFolder("", type, value), audios).size }
    fun pick(v: String, label: String) { value = v; if (!nameTouched) name = if (type == 4) I18n.L("Añadidas: {0}", label) else label }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.L("Nueva carpeta inteligente")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(I18n.L("Se llena sola con las canciones que cumplan la regla, también con las que añadas más adelante."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Gap(12.dp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmartTypes.forEachIndexed { i, t -> FilterChip(selected = type == i, onClick = { type = i; value = if (i == 4) "30" else "" }, label = { Text(I18n.L(t)) }) }
                }
                Gap(8.dp)
                if (type == 1 || type == 2 || type == 3) {
                    OutlinedTextField(value, { value = it.take(60); if (!nameTouched) name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp),
                        placeholder = { Text(I18n.L(if (type == 3) "Palabra o frase" else "Escribe o elige abajo")) })
                    Gap(6.dp)
                }
                if (suggestions.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    suggestions.forEach { (v, label) ->
                        if (value == v) FilterChip(selected = true, onClick = {}, label = { Text(label) })
                        else SuggestionChip(onClick = { pick(v, label) }, label = { Text(label) })
                    }
                }
                Gap(10.dp)
                OutlinedTextField(name, { name = it.take(40); nameTouched = true }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp), label = { Text(I18n.L("Nombre")) })
                Gap(6.dp)
                Text(I18n.L("Ahora mismo: {0} canciones", count), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        },
        confirmButton = {
            TextButton({ if (Library.addSmart(Library.SmartFolder(name, type, value))) onDismiss() }, enabled = name.isNotBlank() && value.isNotBlank()) { Text(I18n.L("Crear")) }
        },
        dismissButton = { TextButton(onDismiss) { Text(I18n.L("Cancelar")) } },
    )
}
