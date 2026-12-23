package com.yumikata.app.ui

import android.widget.LinearLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.yumikata.app.Prefs
import com.yumikata.app.R
import com.yumikata.app.recursos.Kind
import com.yumikata.app.recursos.Resource
import com.yumikata.app.recursos.ResourceManager
import com.yumikata.app.recursos.State
import com.yumikata.app.translation.llm.OnDeviceLlmDownloader
import com.yumikata.app.translation.llm.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** «Preparar para viajar»: lo que hace falta para el par elegido, lo que ya hay
 *  en el teléfono y la prueba real de que funciona sin conexión. */
class ResourcesActivity : PageActivity() {

    override val pageTitle = "Preparar para viajar"

    private val prefs by lazy { Prefs(this) }
    private var pair: List<Resource> = emptyList()
    private var others: List<Resource> = emptyList()
    private var storage = ""
    private var checking = false
    private var checkMessage: String? = null
    private val stateLabels = HashMap<String, android.widget.TextView>()

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                load()
                var before = emptyMap<String, Any>()
                ResourceManager.states.collect { states ->
                    // El avance solo cambia un texto; lo demás cambia botones y se redibuja.
                    val shape = states.mapValues { it.value::class as Any }
                    if (shape != before) {
                        before = shape
                        load()
                    } else {
                        states.forEach { (id, state) -> stateLabels[id]?.text = describe(state) }
                    }
                }
            }
        }
    }

    private suspend fun load() {
        pair = ResourceManager.forPair(this, prefs.sourceLangId, prefs.targetLang)
        others = ResourceManager.installed(this).filter { r -> pair.none { it.id == r.id } }
        ResourceManager.refresh(this, pair + others)
        storage = humanSize(this, withContext(Dispatchers.IO) { ResourceManager.storageUsed(this@ResourcesActivity) })
        redraw()
    }

    override fun content(page: Page) = with(page) {
        stateLabels.clear()
        val states = ResourceManager.states.value
        val source = prefs.sourceLangId
        section("${source.displayName()} → ${Choices.languageName(prefs.targetLang)}")
        val verified = prefs.offlineVerifiedAt(source.code, prefs.targetLang)
        row(
            when {
                checking -> "Probando…"
                verified > 0 -> "Listo sin conexión"
                else -> "Sin comprobar"
            },
            checkMessage ?: if (verified > 0) {
                "Comprobado el ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(verified))} " +
                    "con una lectura y una traducción reales."
            } else {
                "La prueba lee una frase de muestra y la traduce en el teléfono. Solo entonces se marca como listo."
            },
        )
        if (!checking) {
            button("Descargar lo que falta y probar") { prepare() }
            button("Solo probar", primary = false) { check() }
        }

        for ((kind, title) in GROUPS) {
            val group = pair.filter { it.kind == kind }
            if (group.isEmpty()) continue
            section(title)
            group.forEach { resource(it, states[it.id] ?: State.NotInstalled) }
        }
        if (others.isNotEmpty()) {
            section("Otros modelos instalados")
            others.forEach { resource(it, states[it.id] ?: State.Installed) }
        }
        note("Espacio usado: $storage. Mantén Traductor abierto mientras se descarga; si se corta, se reanuda donde quedó.")
    }

    private fun Page.resource(r: Resource, state: State) {
        val blocked = ResourceManager.incompatibility(r)
        val size = if (r.sizeBytes > 0) humanSize(this@ResourcesActivity, r.sizeBytes) + " · " else ""
        val row = row(r.name, "${r.description}\n$size${r.licence}" + (blocked?.let { "\nNo disponible: $it" } ?: ""), describe(state)) {
            actions(r, state, blocked != null)
        }
        stateLabels[r.id] = (row as LinearLayout).getChildAt(row.childCount - 1) as android.widget.TextView
    }

    private fun describe(state: State): String = when (state) {
        State.NotInstalled -> "Descargar"
        State.Waiting -> "En cola"
        is State.Downloading ->
            if (state.total > 0) "${state.received * 100 / state.total} %" else "Descargando…"
        State.Checking -> "Comprobando…"
        is State.Failed -> "Error: ${state.message}"
        State.Installed -> "Instalado"
    }

    private fun actions(r: Resource, state: State, blocked: Boolean) {
        when (state) {
            State.Installed -> pick(r.name, listOf(1 to "Comprobar integridad", 2 to "Eliminar"), null) { action ->
                if (action == 1) verify(r) else confirm(
                    "¿Eliminar ${r.name}?", "Para volver a usarlo habrá que descargarlo otra vez.", "Eliminar",
                ) { lifecycleScope.launch { ResourceManager.delete(this@ResourcesActivity, r); load() } }
            }
            State.Waiting, State.Checking, is State.Downloading ->
                confirm("¿Cancelar la descarga?", "Lo ya descargado se conserva para reanudar.", "Cancelar descarga") {
                    ResourceManager.cancel(r)
                }
            State.NotInstalled, is State.Failed ->
                if (blocked) toast("Este teléfono no puede usar ese modelo") else downloadAll(listOf(r))
        }
    }

    private fun verify(r: Resource) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { ResourceManager.verify(this@ResourcesActivity, r) }
            if (ok) toast("${r.name}: correcto")
            else confirm("${r.name} está dañado", "Hay que eliminarlo y descargarlo de nuevo.", "Reparar") {
                lifecycleScope.launch {
                    ResourceManager.delete(this@ResourcesActivity, r)
                    ResourceManager.download(this@ResourcesActivity, r)
                }
            }
        }
    }

    private fun prepare() = lifecycleScope.launch {
        val missing = ResourceManager.missingFor(this@ResourcesActivity, prefs.sourceLangId, prefs.targetLang)
        if (missing.isEmpty()) check() else downloadAll(missing) { check() }
    }

    private fun downloadAll(resources: List<Resource>, then: () -> Unit = {}) {
        val start: () -> Unit = {
            lifecycleScope.launch {
                resources.map { ResourceManager.download(this@ResourcesActivity, it) }.forEach { it.join() }
                if (resources.all { ResourceManager.states.value[it.id] == State.Installed }) then()
            }
        }
        val total = resources.sumOf { it.sizeBytes }
        if (OnDeviceLlmDownloader.isMetered(this)) {
            confirm("Estás usando datos móviles", "Se descargarán unos ${humanSize(this, total)}.", "Descargar igual") { start() }
        } else start()
    }

    private fun check() {
        checking = true
        redraw()
        lifecycleScope.launch {
            val result = try {
                ResourceManager.checkPair(this@ResourcesActivity, prefs.sourceLangId, prefs.targetLang)
            } finally {
                checking = false
            }
            checkMessage = result.message
            redraw()
        }
    }

    private companion object {
        val GROUPS = listOf(
            Kind.TRANSLATION to "Traducción", Kind.OCR to "Lectura de texto", Kind.ADVANCED to "Traducción avanzada (opcional)",
        )
    }
}
