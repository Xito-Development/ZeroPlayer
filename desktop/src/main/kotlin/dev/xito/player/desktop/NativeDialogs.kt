package dev.xito.player.desktop

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.util.nfd.NFDFilterItem
import org.lwjgl.util.nfd.NativeFileDialog.NFD_FreePath
import org.lwjgl.util.nfd.NativeFileDialog.NFD_Init
import org.lwjgl.util.nfd.NativeFileDialog.NFD_OKAY
import org.lwjgl.util.nfd.NativeFileDialog.NFD_OpenDialog
import org.lwjgl.util.nfd.NativeFileDialog.NFD_OpenDialogMultiple
import org.lwjgl.util.nfd.NativeFileDialog.NFD_PathSet_Free
import org.lwjgl.util.nfd.NativeFileDialog.NFD_PathSet_FreePath
import org.lwjgl.util.nfd.NativeFileDialog.NFD_PathSet_GetCount
import org.lwjgl.util.nfd.NativeFileDialog.NFD_PathSet_GetPath
import org.lwjgl.util.nfd.NativeFileDialog.NFD_PickFolder
import org.lwjgl.util.nfd.NativeFileDialog.NFD_Quit
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/**
 * Ventanas para elegir archivos y carpetas: las de Windows (las mismas que el Explorador, con accesos rápidos,
 * vista previa…) en vez de las de Java. Si por lo que sea no se pueden abrir, se usan las de antes.
 */
object NativeDialogs {
    /** Grupos de tipos para el desplegable de la ventana. */
    val MEDIA = listOf(
        t("Vídeos y música", "Videos and music") to (Library.VIDEO + Library.AUDIO).joinToString(","),
        t("Vídeos", "Videos") to Library.VIDEO.joinToString(","),
        t("Música", "Music") to Library.AUDIO.joinToString(","),
    )
    val SUBTITLES = listOf(t("Subtítulos", "Subtitles") to "srt,ass,ssa,vtt,sub")

    private val windows = System.getProperty("os.name").orEmpty().lowercase().contains("win")

    private fun <T> nfd(block: (MemoryStack) -> T): T {
        NFD_Init()
        try { MemoryStack.stackPush().use { return block(it) } } finally { NFD_Quit() }
    }

    private fun filters(stack: MemoryStack, list: List<Pair<String, String>>): NFDFilterItem.Buffer? {
        if (list.isEmpty()) return null
        val buf = NFDFilterItem.malloc(list.size, stack)
        list.forEachIndexed { i, (name, spec) -> buf.get(i).name(stack.UTF8(name)).spec(stack.UTF8(spec)) }
        return buf
    }

    /** Elegir uno o varios archivos. Vacío si se cancela. */
    fun openFiles(multiple: Boolean, types: List<Pair<String, String>> = emptyList()): List<File> {
        if (windows) runCatching {
            return nfd { stack ->
                val out = stack.mallocPointer(1)
                val f = filters(stack, types)
                if (!multiple) {
                    if (NFD_OpenDialog(out, f, null as CharSequence?) != NFD_OKAY) return@nfd emptyList()
                    val path = out.getStringUTF8(0); NFD_FreePath(out.get(0))
                    listOf(File(path))
                } else {
                    if (NFD_OpenDialogMultiple(out, f, null as CharSequence?) != NFD_OKAY) return@nfd emptyList()
                    val set = out.get(0)
                    val count = stack.mallocInt(1)
                    NFD_PathSet_GetCount(set, count)
                    val files = (0 until count.get(0)).mapNotNull { i ->
                        val p = stack.mallocPointer(1)
                        if (NFD_PathSet_GetPath(set, i, p) != NFD_OKAY) null
                        else File(MemoryUtil.memUTF8(p.get(0))).also { NFD_PathSet_FreePath(p.get(0)) }
                    }
                    NFD_PathSet_Free(set)
                    files
                }
            }
        }
        // Antes (o si falla lo de Windows): la ventana de Java.
        val d = FileDialog(null as Frame?, t("Abrir", "Open"), FileDialog.LOAD).apply { isMultipleMode = multiple; isVisible = true }
        return d.files.toList()
    }

    /** Elegir una carpeta. Null si se cancela. */
    fun openFolder(): File? {
        if (windows) runCatching {
            return nfd { stack ->
                val out = stack.mallocPointer(1)
                if (NFD_PickFolder(out, null as CharSequence?) != NFD_OKAY) return@nfd null
                File(out.getStringUTF8(0)).also { NFD_FreePath(out.get(0)) }
            }
        }
        val c = javax.swing.JFileChooser().apply { fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY; dialogTitle = t("Elegir carpeta", "Choose folder") }
        return if (c.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) c.selectedFile else null
    }
}
