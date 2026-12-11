package dev.xito.player.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import dev.xito.player.R

/**
 * Iconos de la app a elegir (Ajustes › Apariencia). Cada uno es un alias del manifiesto (`.IconClasico`,
 * `.IconMar`…) que abre la app; se deja activo solo el elegido. El launcher tarda unos segundos en cambiarlo.
 */
object AppIcons {
    data class Variant(val id: String, val name: String, val icon: Int)

    val all = listOf(
        Variant("clasico", "Clásico", R.mipmap.ic_launcher),
        Variant("medianoche", "Medianoche", R.mipmap.ic_launcher_medianoche),
        Variant("mar", "Mar", R.mipmap.ic_launcher_mar),
        Variant("atardecer", "Atardecer", R.mipmap.ic_launcher_atardecer),
        Variant("uva", "Uva", R.mipmap.ic_launcher_uva),
        Variant("neon", "Neón", R.mipmap.ic_launcher_neon),
        Variant("papel", "Papel", R.mipmap.ic_launcher_papel),
        Variant("oro", "Oro", R.mipmap.ic_launcher_oro),
        Variant("arcoiris", "Arcoíris", R.mipmap.ic_launcher_arcoiris),
        Variant("retro", "Retro", R.mipmap.ic_launcher_retro),
    )

    private fun component(ctx: Context, id: String) =
        ComponentName(ctx.packageName, "dev.xito.player.Icon" + id.replaceFirstChar { it.uppercase() })

    /** El icono que se ve ahora en el inicio. */
    fun current(ctx: Context): String {
        val pm = ctx.packageManager
        return all.firstOrNull { v ->
            val st = runCatching { pm.getComponentEnabledSetting(component(ctx, v.id)) }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED || (st == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && v.id == "clasico")
        }?.id ?: "clasico"
    }

    /** Cambia el icono: primero activa el nuevo y luego apaga los demás (así nunca se queda sin icono). */
    fun set(ctx: Context, id: String): Boolean = runCatching {
        val pm = ctx.packageManager
        pm.setComponentEnabledSetting(component(ctx, id), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        all.filter { it.id != id }.forEach {
            pm.setComponentEnabledSetting(component(ctx, it.id), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
        // Los atajos de mantener pulsado el icono van con el icono activo: se vuelven a poner.
        Shortcuts.publishAppShortcuts(ctx)
        true
    }.getOrDefault(false)
}
