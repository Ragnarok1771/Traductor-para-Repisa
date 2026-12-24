package com.yumikata.app.ui

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.yumikata.app.CaptureService
import com.yumikata.app.CaptureService.RegionEdit
import com.yumikata.app.Prefs
import com.yumikata.app.RegionEntry
import com.yumikata.app.capture.CaptureBackendResolver
import kotlinx.coroutines.launch

/** Qué partes de la pantalla del juego se traducen y cuáles nunca. El recuadro se ajusta sobre el propio juego. */
class RegionsActivity : PageActivity() {

    private val prefs by lazy { Prefs(this) }
    private val choices by lazy { Choices(this) }
    private val gameDisplay get() = choices.regionDisplay
    private val service get() = CaptureService.instance

    override val pageTitle = "Regiones"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch { service?.regionEdit?.collect { redraw() } }
    }

    /** Salir de aquí con el editor abierto es cancelarlo. */
    override fun onDestroy() {
        if (isFinishing) service?.finishRegionEdit(save = false)
        super.onDestroy()
    }

    override fun content(page: Page) = with(page) {
        val edit = service?.regionEdit?.value
        if (edit != null) editing(edit) else lists()
    }

    private fun Page.lists() {
        note("El recuadro aparece sobre el juego: blanco lo que se traduce, rojo y rayado lo que no. Las excluidas mandan sobre las demás.")
        service?.nothingToRead(gameDisplay)?.let { note(it, com.yumikata.app.R.attr.ptText) }

        val zones = stored(false)
        section("Regiones de traducción")
        if (zones.none { it.enabled }) row("Pantalla completa", "Sin regiones activas se traduce toda la pantalla.")
        zones.forEach { zone(it, excluded = false) }
        row("Añadir una región") { edit(new(excluded = false), excluded = false) }
        row("Añadir una región predefinida") {
            pick("Región", Prefs.DEFAULT_REGION_LIST.drop(1).map { it to it.label }, null) {
                save(false, stored(false) + it.copy(id = java.util.UUID.randomUUID().toString()))
            }
        }
        if (zones.any { it.enabled }) row("Volver a pantalla completa", "Las regiones se conservan, desactivadas.") {
            save(false, stored(false).map { it.copy(enabled = false) })
        }
        if (zones.isNotEmpty()) row("Eliminar todas las regiones de traducción") {
            confirm("¿Eliminar las regiones de traducción?", "Se borran las ${zones.size} de este perfil y se vuelve a pantalla completa. Las excluidas se conservan.", "Eliminar") {
                save(false, emptyList())
            }
        }

        section("Regiones excluidas")
        val exclusions = stored(true)
        if (exclusions.isEmpty()) row("Ninguna", "Tapa contadores de FPS, relojes o iconos que no deban traducirse nunca.")
        exclusions.forEach { zone(it, excluded = true) }
        row("Añadir una región excluida") { edit(new(excluded = true), excluded = true) }
        if (exclusions.isNotEmpty()) row("Eliminar todas las regiones excluidas") {
            confirm("¿Eliminar las regiones excluidas?", "Se borran las ${exclusions.size} de este perfil. Las de traducción se conservan.", "Eliminar") {
                save(true, emptyList())
            }
        }
    }

    private fun Page.zone(zone: RegionEntry, excluded: Boolean) {
        val name = zone.displayName(this@RegionsActivity)
        switch(
            name, "%d × %d %% de la pantalla".format(
                ((zone.right - zone.left) * 100).toInt(), ((zone.bottom - zone.top) * 100).toInt(),
            ), zone.enabled,
        ) { on -> replace(zone.copy(enabled = on), excluded) }
        actions(
            "Editar" to { edit(zone, excluded) },
            "Renombrar" to {
                askText("Nombre de la región", zone.label) { replace(zone.copy(label = it.trim().ifEmpty { name }), excluded) }
            },
            "Eliminar" to { save(excluded, stored(excluded).filter { it.id != zone.id }) },
            about = name,
        )
    }

    /** Lo mismo que con el dedo, para el mando. */
    private fun Page.editing(edit: RegionEdit) {
        val zone = edit.zone
        note(
            if (edit.excluded) "Ajusta sobre el juego lo que NO se debe traducir. La traducción sigue activa y vuelve al terminar."
            else "Ajusta sobre el juego lo que se debe traducir. La traducción sigue activa y vuelve al terminar.",
        )
        section(zone.displayName(this@RegionsActivity))
        fun edge(title: String, value: Float, range: IntRange, change: (Float) -> RegionEntry) =
            slider(title, null, range, Math.round(value * 100).coerceIn(range), { "$it %" }) { service?.moveRegionEdit(change(it / 100f)) }
        fun percent(v: Float) = Math.round(v * 100)
        edge("Izquierda", zone.left, 0..(percent(zone.right) - STEP).coerceAtLeast(0)) { zone.copy(left = it) }
        edge("Derecha", zone.right, (percent(zone.left) + STEP).coerceAtMost(100)..100) { zone.copy(right = it) }
        edge("Arriba", zone.top, 0..(percent(zone.bottom) - STEP).coerceAtLeast(0)) { zone.copy(top = it) }
        edge("Abajo", zone.bottom, (percent(zone.top) + STEP).coerceAtMost(100)..100) { zone.copy(bottom = it) }
        button("Guardar") { service?.finishRegionEdit(save = true) }
        button("Cancelar", primary = false) { service?.finishRegionEdit(save = false) }
    }

    private fun edit(zone: RegionEntry, excluded: Boolean) {
        if (!CapturePermission.granted(this)) return CapturePermission.ask(this)
        CaptureBackendResolver.reresolve(this)
        val opened = service?.editRegion(gameDisplay, zone.copy(enabled = true), excluded) == true
        if (!opened) return toast("No se pudo abrir el editor sobre el juego. El motivo está en Diagnóstico.").let {}
        // En una consola de una sola pantalla esta página taparía el juego.
        @Suppress("DEPRECATION")
        if (window.decorView.display?.displayId == gameDisplay) moveTaskToBack(true)
    }

    private fun new(excluded: Boolean): RegionEntry {
        val list = stored(excluded)
        val name = if (excluded) "Excluida" else "Región"
        val number = generateSequence(1) { it + 1 }.first { n -> list.none { it.label == "$name $n" } }
        return RegionEntry("$name $number", .3f, .7f, .25f, .75f)
    }

    private fun stored(excluded: Boolean) =
        if (excluded) prefs.exclusionZones(gameDisplay) else prefs.translationZones(gameDisplay)

    private fun replace(zone: RegionEntry, excluded: Boolean) =
        save(excluded, stored(excluded).map { if (it.id == zone.id) zone else it })

    private fun save(excluded: Boolean, zones: List<RegionEntry>) {
        if (excluded) prefs.setExclusionZones(gameDisplay, zones) else prefs.setTranslationZones(gameDisplay, zones)
        choices.regionsChanged()
        redraw()
    }

    private companion object {
        /** Lo mínimo entre dos bordes, en tanto por ciento. */
        const val STEP = 4
    }
}
