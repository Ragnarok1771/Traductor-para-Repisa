package com.yumikata.app.ui

import android.content.Context
import android.content.Intent
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yumikata.app.Prefs
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.language.translationCode
import com.yumikata.app.recursos.Direction
import com.yumikata.app.recursos.Directions
import com.yumikata.app.recursos.Kind
import com.yumikata.app.recursos.Readiness
import com.yumikata.app.recursos.Resource
import com.yumikata.app.recursos.ResourceManager
import com.yumikata.app.recursos.State
import com.yumikata.app.translation.llm.OnDeviceLlmDownloader
import com.yumikata.app.translation.llm.humanSize
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * «Preparar para viajar»: qué idiomas funcionan sin conexión y qué les falta.
 * Sin [EXTRA_LANGUAGE] es la lista de idiomas; con él, los recursos de uno.
 */
class ResourcesActivity : PageActivity() {

    private val language by lazy { SourceLangId.fromCode(intent.getStringExtra(EXTRA_LANGUAGE)) }
    override val pageTitle get() = language?.displayName() ?: "Preparar para viajar"

    private val prefs by lazy { Prefs(this) }
    private var target = ""
    private var directions: Map<SourceLangId, Direction> = emptyMap()
    /** Del idioma de destino hacia cada uno; vacío si el destino no se puede leer. */
    private var reverse: Map<SourceLangId, Direction> = emptyMap()
    private var resources: List<Resource> = emptyList()
    private var others: List<Resource> = emptyList()
    private var storage = ""
    private var working: String? = null
    private var outcome: String? = null
    private var summary: TextView? = null
    private val stateLabels = HashMap<String, TextView>()

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        target = savedInstanceState?.getString(EXTRA_TARGET) ?: intent.getStringExtra(EXTRA_TARGET) ?: Prefs(this).targetLang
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
                        states.forEach { (id, state) -> stateLabels[id]?.show(describe(state)) }
                        summary?.show(progress(states))
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: android.os.Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_TARGET, target)
    }

    private suspend fun load() {
        val ctx: Context = this
        withContext(Dispatchers.Default) {
            val shown = language?.let(::listOf) ?: Choices(ctx).sources().map { it.first }
            val back = SourceLangId.fromCode(target)
            val forward = shown.filter { it.translationCode != target }.associateWith { Directions.of(ctx, it, target) }
            val backward = if (back == null) emptyMap()
                else forward.keys.associateWith { Directions.of(ctx, back, it.translationCode) }
            val all = ResourceManager.installed(ctx)
            val mine = language?.let { l ->
                (ResourceManager.forPair(ctx, l, target) + (back?.let { ResourceManager.forPair(ctx, it, l.translationCode) }.orEmpty())
                    .filter { it.kind == Kind.TRANSLATION }).distinctBy { it.id }.filter { it.kind != Kind.ADVANCED }
            } ?: ResourceManager.forPair(ctx, SourceLangId.EN, target).filter { it.kind == Kind.ADVANCED }
            val covered = if (language != null) emptySet() else shown.flatMapTo(HashSet()) { l ->
                (ResourceManager.forPair(ctx, l, target) + back?.let { ResourceManager.forPair(ctx, it, l.translationCode) }.orEmpty()).map { it.id }
            }
            val rest = if (language != null) emptyList() else all.filter { it.id !in covered }
            ResourceManager.refresh(ctx, mine + rest)
            val used = humanSize(ctx, ResourceManager.storageUsed(ctx))
            val free = humanSize(ctx, noBackupFilesDir.usableSpace)
            withContext(Dispatchers.Main) {
                directions = forward
                reverse = backward
                resources = mine
                others = rest
                storage = "Los modelos ocupan $used; quedan $free libres."
                redraw()
            }
        }
    }

    override fun content(page: Page) = with(page) {
        stateLabels.clear()
        val states = ResourceManager.states.value
        status(states)
        val one = language
        if (one == null) languages(states) else details(one, states)
        note("$storage Mantén Traductor abierto mientras se descarga; si se corta, se reanuda donde quedó.")
    }

    // ── Lista de idiomas ─────────────────────────────────────────────────

    private fun Page.languages(states: Map<String, State>) {
        section("Traducir a")
        choice("Idioma de destino", "Solo para preparar: no cambia lo que usas ahora.", Choices(this@ResourcesActivity).targets().filter { '-' !in it.first }, target) {
            target = it
            lifecycleScope.launch { load() }
        }
        if (working == null && busy(states).isEmpty()) {
            button("Elegir idiomas y descargar…") { chooseLanguages() }
        }
        section("Idiomas")
        val order = directions.keys.toList()
        MAIN.forEach { if (it in directions || it.translationCode == target) languageRow(it) }
        section("Otros idiomas")
        (order - MAIN.toSet()).forEach { languageRow(it) }
        section("Traducción avanzada (opcional)")
        resources.forEach { resource(it, states[it.id] ?: State.NotInstalled) }
        if (others.isNotEmpty()) {
            section("Otros modelos instalados")
            others.forEach { resource(it, states[it.id] ?: State.Installed) }
        }
        note("La identificación del idioma y la lectura con ML Kit vienen dentro de Traductor: no necesitan descarga.")
    }

    private fun Page.languageRow(l: SourceLangId) {
        val to = directions[l]
        if (to == null) {
            row(l.displayName(), "Es el idioma de destino elegido.", "Destino")
            return
        }
        val back = reverse[l]
        val name = Choices.languageName(target).lowercase()
        row(
            l.displayName(),
            "Al $name: ${to.explain()}\n" + if (back == null) "Desde el $name: no se puede leer en pantalla" else "Desde el $name: ${back.explain()}",
            when {
                to.readiness == Readiness.READY && back?.readiness == Readiness.READY -> "Origen y destino"
                to.readiness == Readiness.READY -> "Solo origen"
                back?.readiness == Readiness.READY -> "Solo destino"
                else -> "Ver"
            },
        ) { startActivity(Intent(this@ResourcesActivity, ResourcesActivity::class.java).putExtra(EXTRA_LANGUAGE, l.code).putExtra(EXTRA_TARGET, target)) }
    }

    private fun Direction.explain() = readiness.label.lowercase() +
        if (missing.isEmpty()) "" else " (${humanSize(this@ResourcesActivity, missing.sumOf { it.sizeBytes })})"

    private fun chooseLanguages() {
        val options = directions.values.filter { it.readiness != Readiness.NO_READER && it.readiness != Readiness.NO_DIRECTION }
        val chosen = BooleanArray(options.size) { options[it].source == prefs.sourceLangId }
        MaterialAlertDialogBuilder(this)
            .setTitle("Traducir a ${Choices.languageName(target).lowercase()} desde")
            .setMultiChoiceItems(
                options.map { "${it.source.displayName()} · ${it.explain()}" }.toTypedArray(), chosen,
            ) { _, i, on -> chosen[i] = on }
            .setPositiveButton("Preparar") { _, _ -> prepare(options.filterIndexed { i, _ -> chosen[i] }) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ── Un idioma ────────────────────────────────────────────────────────

    private fun Page.details(l: SourceLangId, states: Map<String, State>) {
        listOfNotNull(directions[l], reverse[l]).forEach { d ->
            section("De ${d.source.displayName()} a ${Choices.languageName(d.target)}")
            val verified = prefs.offlineVerifiedAt(d.source.code, d.target)
            row(
                d.readiness.label,
                when (d.readiness) {
                    Readiness.READY -> "Probado el ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(verified))} " +
                        "con una lectura y una traducción reales."
                    Readiness.UNTESTED -> "La prueba lee una frase de muestra y la traduce en la consola. Solo entonces se marca como listo."
                    Readiness.PENDING, Readiness.INCOMPLETE ->
                        "Falta: ${d.missing.joinToString(", ") { it.name }}. Lo que ya tienes no se vuelve a bajar."
                    Readiness.DAMAGED -> "Hay un archivo que no coincide con el original. Tócalo abajo para repararlo."
                    Readiness.NO_READER -> "Ningún lector de Traductor reconoce este idioma en pantalla."
                    Readiness.NO_DIRECTION -> "Ningún motor local traduce en este sentido."
                },
            )
            if (working == null && busy(states).isEmpty()) when (d.readiness) {
                Readiness.PENDING, Readiness.INCOMPLETE -> button("Descargar y probar") { prepare(listOf(d)) }
                Readiness.UNTESTED, Readiness.READY -> button("Probar ahora", primary = false) { prepare(listOf(d)) }
                else -> {}
            }
        }
        val needed = setOfNotNull(directions[l], reverse[l])
            .flatMapTo(HashSet()) { d -> ResourceManager.requiredFor(this@ResourcesActivity, d.source, d.target).map { it.id } }
        listOf(
            "Recursos recomendados" to resources.filter { it.id in needed },
            "Alternativas" to resources.filter { it.id !in needed },
        ).forEach { (title, group) ->
            if (group.isEmpty()) return@forEach
            section(title)
            group.forEach { resource(it, states[it.id] ?: State.NotInstalled) }
        }
    }

    // ── Recursos ─────────────────────────────────────────────────────────

    /** El avance va arriba: en una pantalla apaisada la lista queda fuera de la vista. */
    private fun Page.status(states: Map<String, State>) {
        summary = null
        val busy = busy(states)
        when {
            busy.isNotEmpty() -> {
                section("Descargando")
                val row = row(busy.joinToString("\n") { it.name }, null, progress(states))
                summary = row.getChildAt(row.childCount - 1) as TextView
                val cancellable = busy.filter(ResourceManager::canCancel)
                if (cancellable.isEmpty()) note(ML_KIT_RUNNING)
                else button("Cancelar las descargas", primary = false) { cancellable.forEach(ResourceManager::cancel) }
            }
            working != null -> {
                section("Comprobando")
                row(working!!)
            }
            outcome != null -> {
                section("Resultado")
                row(outcome!!)
            }
        }
    }

    /** El avance llega con cada bloque: solo se redibuja si el texto cambia. */
    private fun TextView.show(value: String) {
        if (text.toString() != value) text = value
    }

    private fun busy(states: Map<String, State>): List<Resource> =
        states.filterValues { it is State.Waiting || it is State.Downloading || it is State.Checking }.keys
            .mapNotNull { ResourceManager.resource(this, it) }

    private fun progress(states: Map<String, State>): String {
        val sizes = busy(states).associateWith { (states[it.id] as? State.Downloading)?.received ?: 0L }
        val total = sizes.keys.sumOf { it.sizeBytes }
        return if (total > 0) "${(sizes.values.sum() * 100 / total).coerceAtMost(100)} %" else "…"
    }

    private fun Page.resource(r: Resource, state: State) {
        val blocked = ResourceManager.incompatibility(r)
        val size = if (r.sizeBytes > 0) humanSize(this@ResourcesActivity, r.sizeBytes) + " · " else ""
        val row = row(r.name, "${r.description}\n$size${r.licence}" + (blocked?.let { "\nNo disponible: $it" } ?: ""), describe(state)) {
            actions(r, state, blocked != null)
        }
        stateLabels[r.id] = row.getChildAt(row.childCount - 1) as TextView
    }

    private fun describe(state: State): String = when (state) {
        State.NotInstalled -> "Descargar"
        State.Waiting -> "En cola"
        is State.Downloading ->
            if (state.total > 0) "${state.received * 100 / state.total} %" else "Descargando…"
        State.Checking -> "Comprobando…"
        is State.Failed -> "Error: ${state.message}"
        State.Installed -> "Instalado"
        State.Damaged -> "Dañado: reparar"
    }

    private fun actions(r: Resource, state: State, blocked: Boolean) {
        when (state) {
            State.Installed -> pick(r.name, listOf(1 to "Comprobar integridad", 2 to "Eliminar"), null) { action ->
                if (action == 1) verify(r) else delete(r)
            }
            State.Damaged -> repair(r)
            State.Waiting, State.Checking, is State.Downloading ->
                if (!ResourceManager.canCancel(r)) toast(ML_KIT_RUNNING) else confirm("¿Cancelar la descarga?", "Lo ya descargado se conserva para reanudar.", "Cancelar descarga") {
                    ResourceManager.cancel(r)
                }
            State.NotInstalled, is State.Failed ->
                if (blocked) toast("Este aparato no puede usar ese modelo") else download(listOf(r)) {}
        }
    }

    private fun delete(r: Resource) {
        lifecycleScope.launch {
            val lost = withContext(Dispatchers.Default) { Directions.lostWithout(this@ResourcesActivity, r) }
                .map { (from, to) -> "${Choices.languageName(from)} → ${Choices.languageName(to)}" }
            confirm(
                "¿Eliminar ${r.name}?",
                (if (lost.isEmpty()) "" else "Dejarán de funcionar sin conexión:\n" + lost.take(8).joinToString("\n") { "• $it" } +
                    (if (lost.size > 8) "\n… y ${lost.size - 8} más" else "") + "\n\n") +
                    "Para volver a usarlo habrá que descargarlo otra vez.",
                "Eliminar",
            ) { lifecycleScope.launch { ResourceManager.delete(this@ResourcesActivity, r); load() } }
        }
    }

    private fun verify(r: Resource) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { ResourceManager.verify(this@ResourcesActivity, r) }
            if (ok) toast("${r.name}: correcto") else repair(r)
        }
    }

    private fun repair(r: Resource) = confirm("${r.name} está dañado", "Hay que eliminarlo y descargarlo de nuevo.", "Reparar") {
        lifecycleScope.launch {
            ResourceManager.delete(this@ResourcesActivity, r)
            ResourceManager.download(this@ResourcesActivity, r)
        }
    }

    // ── Descargar y probar ───────────────────────────────────────────────

    /** Baja lo que falte para todo lo elegido, una sola vez lo compartido, y prueba cada sentido. */
    private fun prepare(chosen: List<Direction>) {
        if (chosen.isEmpty()) return
        val missing = chosen.flatMap { it.missing }.distinctBy { it.id }
        if (missing.isEmpty()) check(chosen) else download(missing) { check(chosen) }
    }

    private fun download(resources: List<Resource>, then: () -> Unit) {
        val total = resources.sumOf { it.sizeBytes }
        val free = noBackupFilesDir.usableSpace
        if (total > free) return confirm(
            "No hay espacio suficiente",
            "Hacen falta unos ${humanSize(this, total)} y quedan ${humanSize(this, free)}. Elimina algún modelo o libera espacio.",
            "Entendido",
        ) {}
        confirm(
            "Preparar traducción",
            "Se descargarán aproximadamente ${humanSize(this, total)}:\n" + resources.joinToString("\n") { "• ${it.name}" } +
                if (OnDeviceLlmDownloader.isMetered(this)) "\n\nEstás usando datos móviles." else "",
            "Descargar",
        ) {
            outcome = null
            lifecycleScope.launch {
                resources.map { ResourceManager.download(this@ResourcesActivity, it) }.joinAll()
                if (resources.all { ResourceManager.states.value[it.id] == State.Installed }) then()
            }
        }
    }

    private fun check(chosen: List<Direction>) {
        lifecycleScope.launch {
            val results = try {
                chosen.map { d ->
                    val name = "${d.source.displayName()} → ${Choices.languageName(d.target)}"
                    working = "$name: archivos, lectura y traducción…"
                    redraw()
                    val broken = withContext(Dispatchers.IO) {
                        val needed = ResourceManager.requiredFor(this@ResourcesActivity, d.source, d.target)
                        ResourceManager.refresh(this@ResourcesActivity, needed)
                        needed.filter { ResourceManager.states.value[it.id].let { s -> s == State.Installed || s == State.Damaged } }
                            .firstOrNull { !ResourceManager.verify(this@ResourcesActivity, it) }
                    }
                    "$name\n" + if (broken != null) "${broken.name} está dañado."
                        else ResourceManager.checkPair(this@ResourcesActivity, d.source, d.target).message
                }
            } finally {
                working = null
            }
            outcome = results.joinToString("\n\n")
            load()
        }
    }

    private companion object {
        const val EXTRA_LANGUAGE = "language"
        const val EXTRA_TARGET = "target"
        const val ML_KIT_RUNNING = "Google termina sola la descarga de ML Kit: no se puede cancelar."
        val MAIN = listOf(
            SourceLangId.ES, SourceLangId.EN, SourceLangId.JA, SourceLangId.FR, SourceLangId.DE, SourceLangId.IT,
            SourceLangId.KO, SourceLangId.ZH, SourceLangId.ZH_HANT,
        )
    }
}
