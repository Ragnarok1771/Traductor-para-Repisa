package com.yumikata.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.util.DisplayMetrics
import android.widget.LinearLayout
import androidx.lifecycle.lifecycleScope
import com.yumikata.app.CaptureService
import com.yumikata.app.PanelState
import com.yumikata.app.Prefs
import com.yumikata.app.RegionEntry
import com.yumikata.app.capture.CaptureLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Qué partes de la pantalla del juego se leen y cuáles nunca. Cada cambio se guarda al soltar. */
class RegionsActivity : PageActivity() {

    private val prefs by lazy { Prefs(this) }
    private val choices by lazy { Choices(this) }
    private val gameDisplay by lazy { choices.display }
    private lateinit var view: ZonesView
    private var selected: String? = null
    private var image: Bitmap? = null

    override val pageTitle = "Regiones"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val service = CaptureService.instance ?: return
        lifecycleScope.launch {
            // Mientras no se pida otra, vale la última captura que ya se tradujo.
            val last = (service.panelState.value as? PanelState.Result)?.result?.screenshotPath
            if (last != null) show(withContext(Dispatchers.IO) { BitmapFactory.decodeFile(last) })
            service.preview.collect(::show)
        }
    }

    override fun onDestroy() {
        CaptureService.instance?.preview?.value = null
        super.onDestroy()
    }

    private fun show(frame: Bitmap?) {
        image = frame ?: return
        if (::view.isInitialized) view.preview = frame
    }

    override fun content(page: Page) = with(page) {
        val excluding = ::view.isInitialized && view.drawsExcluded
        view = ZonesView(this@RegionsActivity, aspect(), ::select, ::edited).apply {
            preview = image
            drawsExcluded = excluding
            selected = this@RegionsActivity.selected
            zones = prefs.translationZones(gameDisplay).map { ZonesView.Shown(it, false) } +
                prefs.exclusionZones(gameDisplay).map { ZonesView.Shown(it, true) }
        }
        note(
            "Arrastra en un hueco para dibujar. Toca una región para moverla o ajustarla por los bordes. Se guarda sola.",
        )
        add(LinearLayout(this@RegionsActivity).apply {
            fun mode(text: String, value: Boolean) = addView(
                pillButton(text, primary = excluding == value) { view.drawsExcluded = value; redraw() }
                    .apply { isSelected = excluding == value },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (value) marginStart = dp(8) },
            )
            mode("Dibujar qué traducir", false)
            mode("Dibujar qué excluir", true)
        })
        add(view)
        button(if (image == null) "Ver la pantalla del juego" else "Actualizar la vista", primary = false) {
            if (!CapturePermission.granted(this@RegionsActivity)) CapturePermission.ask(this@RegionsActivity)
            else CaptureLifecycle.startCaptureService(this@RegionsActivity, CaptureService.ACTION_PREVIEW)
        }

        val zones = prefs.translationZones(gameDisplay)
        section("Regiones de traducción")
        if (zones.none { it.enabled }) row("Pantalla completa", "Sin regiones activas se lee toda la pantalla.")
        zones.forEach { zone(it, excluded = false) }
        row("Añadir una región predefinida") {
            pick("Región", Prefs.DEFAULT_REGION_LIST.drop(1).map { it to it.label }, null) {
                save(false, zones + it.copy(id = java.util.UUID.randomUUID().toString()))
            }
        }
        if (zones.any { it.enabled }) row("Volver a pantalla completa", "Las regiones se conservan, desactivadas.") {
            save(false, zones.map { it.copy(enabled = false) })
        }

        section("Regiones excluidas")
        val exclusions = prefs.exclusionZones(gameDisplay)
        if (exclusions.isEmpty()) row("Ninguna", "Tapa contadores de FPS, relojes o iconos que no deban leerse nunca.")
        exclusions.forEach { zone(it, excluded = true) }
    }

    private fun Page.zone(zone: RegionEntry, excluded: Boolean) {
        val name = zone.label.ifEmpty { "Región" }
        switch(
            name, "%d × %d %% de la pantalla".format(
                ((zone.right - zone.left) * 100).toInt(), ((zone.bottom - zone.top) * 100).toInt(),
            ), zone.enabled,
        ) { on -> replace(zone.copy(enabled = on)) }
        if (zone.id != selected) {
            row("Ajustar «$name»") { select(zone.id) }
            return
        }
        // Lo mismo que con el dedo, para el mando.
        fun edge(title: String, value: Float, range: IntRange, change: (Float) -> RegionEntry) =
            slider(title, null, range, (value * 100).toInt().coerceIn(range), { "$it %" }) { replace(change(it / 100f)) }
        edge("Izquierda", zone.left, 0..(zone.right * 100).toInt() - 2) { zone.copy(left = it) }
        edge("Derecha", zone.right, (zone.left * 100).toInt() + 2..100) { zone.copy(right = it) }
        edge("Arriba", zone.top, 0..(zone.bottom * 100).toInt() - 2) { zone.copy(top = it) }
        edge("Abajo", zone.bottom, (zone.top * 100).toInt() + 2..100) { zone.copy(bottom = it) }
        row("Cambiar el nombre de «$name»") {
            askText("Nombre de la región", zone.label) { replace(zone.copy(label = it.trim().ifEmpty { name })) }
        }
        row("Eliminar «$name»") { save(excluded, stored(excluded) - zone) }
    }

    private fun stored(excluded: Boolean) =
        if (excluded) prefs.exclusionZones(gameDisplay) else prefs.translationZones(gameDisplay)

    private fun select(id: String?) {
        selected = id
        view.selected = id
        view.whenFree { redraw() }
    }

    private fun edited(zone: RegionEntry) {
        selected = zone.id
        if (stored(true).any { it.id == zone.id } || stored(false).any { it.id == zone.id }) return replace(zone)
        val excluded = view.drawsExcluded
        val list = stored(excluded)
        val number = generateSequence(1) { it + 1 }.first { n -> list.none { it.label.endsWith(" $n") } }
        save(excluded, list + zone.copy(label = if (excluded) "Excluida $number" else "Región $number"))
    }

    private fun replace(zone: RegionEntry) {
        val excluded = stored(true).any { it.id == zone.id }
        save(excluded, stored(excluded).map { if (it.id == zone.id) zone else it })
    }

    private fun save(excluded: Boolean, zones: List<RegionEntry>) {
        if (excluded) prefs.setExclusionZones(gameDisplay, zones) else prefs.setTranslationZones(gameDisplay, zones)
        choices.regionsChanged()
        redraw()
    }

    /** La proporción de la pantalla del juego, que suele ser otra. */
    @Suppress("DEPRECATION")
    private fun aspect(): Float {
        val size = DisplayMetrics()
        getSystemService(DisplayManager::class.java).getDisplay(gameDisplay)?.getRealMetrics(size)
        return if (size.heightPixels > 0) size.widthPixels.toFloat() / size.heightPixels else 16f / 9f
    }
}
