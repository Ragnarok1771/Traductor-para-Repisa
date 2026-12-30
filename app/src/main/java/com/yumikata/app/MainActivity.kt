package com.yumikata.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yumikata.app.CaptureService.SessionState
import com.yumikata.app.capture.CaptureBackendResolver
import com.yumikata.app.capture.CaptureLifecycle
import com.yumikata.app.language.translationCode
import com.yumikata.app.recursos.Resource
import com.yumikata.app.recursos.ResourceManager
import com.yumikata.app.recursos.State
import com.yumikata.app.translation.LingvaBackend
import com.yumikata.app.translation.bergamot.BergamotModelManager
import com.yumikata.app.ui.CapturePermission
import com.yumikata.app.ui.Choices
import com.yumikata.app.ui.HistoryActivity
import com.yumikata.app.ui.PrepareDialog
import com.yumikata.app.ui.RegionsActivity
import com.yumikata.app.ui.ResourcesActivity
import com.yumikata.app.ui.SettingsActivity
import com.yumikata.app.ui.confirm
import com.yumikata.app.ui.dp
import com.yumikata.app.ui.focusBackground
import com.yumikata.app.ui.iconButton
import com.yumikata.app.ui.label
import com.yumikata.app.ui.open
import com.yumikata.app.ui.padForSystemBars
import com.yumikata.app.ui.pick
import com.yumikata.app.ui.pillButton
import com.yumikata.app.ui.toast
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Centro de control: pensado para la pantalla inferior de una consola de dos
 *  pantallas, con el juego en la otra. Sirve igual a pantalla partida. */
class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var choices: Choices

    private lateinit var status: TextView
    private lateinit var statusDot: GradientDrawable
    private lateinit var alert: LinearLayout
    private lateinit var start: TextView
    private lateinit var source: TextView
    private lateinit var target: TextView
    private lateinit var auto: TextView
    private lateinit var tiles: Map<Tile, TextView>
    private lateinit var translation: TextView
    private lateinit var original: TextView
    private lateinit var origin: TextView
    private lateinit var resultBody: LinearLayout
    private lateinit var resultToggle: TextView
    private lateinit var resultPending: TextView

    /** Desplazamiento propio del resultado; nulo cuando comparte el de la pantalla. */
    private var resultScroll: ScrollView? = null
    private var shown: PanelState? = null

    private var service: CaptureService? = null
    private var observing: Job? = null
    private var session = SessionState.STOPPED
    private var missing: List<Resource> = emptyList()
    /** Motor local que contestaría ahora; nulo si falta descargarlo. */
    private var engine: String? = null

    private enum class Tile(val title: String) {
        OCR("Lectura (OCR)"), ENGINE("Traducción"), DISPLAY("Pantalla"),
        REGION("Regiones"), PRESENTATION("Se muestra"), GAME("Juego"), PERFORMANCE("Rendimiento"),
        MODE("Modo de lectura"),
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val connected = (binder as CaptureService.LocalBinder).getService()
            service = connected
            // Con esta pantalla tapada no hay nada que redibujar, aunque la traducción siga.
            observing = lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { connected.panelState.collect { updateResult(it) } }
                combine(connected.sessionState, ResourceManager.states, connected.liveProblem, connected.regionEdit) { s, _, _, _ -> s }.collect {
                    session = it
                    refresh()
                }
            } }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            observing?.cancel()
            service = null
            session = SessionState.STOPPED
            refresh()
        }
    }

    /** Lo que se estaba iniciando al pedir el permiso; el servicio se niega y lo explica si no se concede. */
    private var afterNotifications: () -> Unit = {}
    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { afterNotifications() }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = refresh()
        override fun onDisplayRemoved(id: Int) = refresh()
        override fun onDisplayChanged(id: Int) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applyTheme(this)
        applyEdgeToEdge(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) com.yumikata.app.diagnostics.LiveStats.opened()
        prefs = Prefs(this)
        choices = Choices(this)
        buildLayout()
        MainActivity.isInMultiWindowMode = isInMultiWindowMode
        bindService(Intent(this, CaptureService::class.java), connection, Context.BIND_AUTO_CREATE)
        getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
    }

    override fun onResume() {
        super.onResume()
        isInForeground = true
        updateResult(currentPanel())
        @Suppress("DEPRECATION")
        foregroundDisplayId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display.displayId
            else com.yumikata.app.overlay.OwnWindows.managerOf(this).defaultDisplay.displayId
        CaptureBackendResolver.reresolve(this)
        service?.updateForegroundState()
        refresh()
        lifecycleScope.launch {
            missing = ResourceManager.missingFor(this@MainActivity, prefs.sourceLangId, prefs.targetLang)
            engine = ResourceManager.localEngineFor(prefs.sourceLangId, prefs.targetLang)
            refresh()
        }
    }

    override fun onPause() {
        super.onPause()
        isInForeground = false
        foregroundDisplayId = null
        service?.updateForegroundState()
    }

    override fun onDestroy() {
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
        observing?.cancel()
        unbindService(connection)
        MainActivity.isInMultiWindowMode = false
        super.onDestroy()
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        MainActivity.isInMultiWindowMode = isInMultiWindowMode
        service?.onMultiWindowChanged()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        buildLayout()
        refresh()
    }

    // ── Sesión ───────────────────────────────────────────────────────────

    private fun toggle() {
        if (session == SessionState.STOPPED) ready(::startNow) else stop()
    }

    private fun once() = ready {
        val service = service ?: return@ready
        service.configureSavedIfNeeded(choices.display)
        CaptureLifecycle.startCaptureService(this, CaptureService.ACTION_TRANSLATE_NOW)
    }

    /** Va a una carpeta que ven otras aplicaciones, así que la primera vez se dice antes. */
    private fun compare() {
        val go = { ready { CaptureLifecycle.startCaptureService(this, CaptureService.ACTION_COMPARE) } }
        if (prefs.comparisonExplained) return go()
        confirm(
            "Captura comparativa",
            "Guarda en Descargas/Traductor tres imágenes de lo que hay ahora en el juego (original, traducida y diagnóstico) y un " +
                "informe con los textos. Se queda en la consola: no se envía a ningún sitio. Otras aplicaciones con acceso a Descargas podrían verla.",
            "Guardar",
        ) { prefs.comparisonExplained = true; go() }
    }

    private fun startNow() = CaptureLifecycle.startCaptureService(this, CaptureService.ACTION_START_LIVE)

    private fun stop() = CaptureLifecycle.deactivate(this, "home")

    private fun exit() {
        stop()
        stopService(Intent(this, CaptureService::class.java))
        finishAndRemoveTask()
    }

    /** Comprueba permiso, modelos y aviso antes de capturar. */
    private fun ready(action: () -> Unit) {
        if (!CapturePermission.granted(this)) return CapturePermission.ask(this)
        CaptureBackendResolver.reresolve(this)
        lifecycleScope.launch {
            missing = ResourceManager.missingFor(this@MainActivity, prefs.sourceLangId, prefs.targetLang)
            engine = ResourceManager.localEngineFor(prefs.sourceLangId, prefs.targetLang)
            refresh()
            when {
                engine == null && prefs.translationEngine != LingvaBackend.ID ->
                    PrepareDialog(this@MainActivity).show(missing, languageChanged = { changed {} }) { ready(action) }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedNotifications &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED -> {
                    afterNotifications = action
                    askedNotifications = true
                    askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                else -> action()
            }
        }
    }

    // ── Contenido ────────────────────────────────────────────────────────

    private fun refresh() {
        val active = session != SessionState.STOPPED
        status.text = when (session) {
            SessionState.STOPPED -> if (CapturePermission.granted(this)) "Detenido" else "Falta un permiso"
            SessionState.STARTING -> "Iniciando…"
            SessionState.READY -> "Sesión abierta, sin traducir"
            SessionState.CAPTURING -> "Capturando…"
            SessionState.LIVE -> when {
                service?.regionEdit?.value != null -> "En pausa mientras ajustas una región"
                else -> service?.liveProblem?.value?.let { "Activa, pero sin traducir: $it" } ?: "Traduciendo"
            }
        } + if (prefs.translationEngine == LingvaBackend.ID) " · en línea" else " · sin conexión"
        statusDot.setColor(themeColor(if (active) R.attr.ptAccent else R.attr.ptTextDim))
        start.text = if (active) "Detener" else "Iniciar"

        source.text = prefs.sourceLangId.displayName()
        target.text = choices.targets().firstOrNull { it.first == choices.target }?.second ?: prefs.targetLang
        auto.text = if (prefs.autoDetectLang) "Idioma automático: sí" else "Idioma automático: no"

        tile(Tile.OCR, choices.ocrEngines().firstOrNull { it.first == choices.ocrEngine }?.second ?: "No disponible")
        tile(Tile.ENGINE, engineLabel())
        tile(Tile.DISPLAY, choices.displays().firstOrNull { it.first == choices.display }?.second ?: "Desconectada")
        tile(Tile.REGION, choices.regionSummary)
        tile(Tile.PRESENTATION, if (prefs.hideGameOverlays) "Solo aquí" else "Sobre el juego")
        tile(Tile.GAME, prefs.gameProfile.ifEmpty { "Ninguno" })
        tile(Tile.PERFORMANCE, prefs.performance.title)
        tile(Tile.MODE, ReadingMode.of(prefs).title)
        showAlert()
    }

    /** El motor que contestará de verdad, y por qué si no es el elegido. */
    private fun engineLabel(): String {
        fun name(id: String) = Choices.ENGINES.firstOrNull { it.first == id }?.second?.substringBefore(" (") ?: id
        val chosen = prefs.translationEngine
        val used = engine
        return when {
            chosen == LingvaBackend.ID || used == chosen -> name(chosen)
            used == null -> "${name(chosen)} (por descargar)"
            chosen == Prefs.ENGINE_AUTO -> "${name(chosen)}: ${name(used)}"
            chosen == "bergamot" && !BergamotModelManager(this).supportsPair(prefs.sourceLangId.translationCode, prefs.targetLang) ->
                "${name(used)}: Bergamot no conoce estos idiomas"
            else -> "${name(used)}: falta descargar ${name(chosen)}"
        }
    }

    private fun showAlert() {
        alert.removeAllViews()
        val states = ResourceManager.states.value
        val pending = missing.filter { states[it.id] != State.Installed }
        val busy = pending.firstOrNull { states[it.id] is State.Downloading }
        val (text, action) = when {
            busy != null -> {
                val d = states[busy.id] as State.Downloading
                "Descargando ${busy.name}" + (if (d.total > 0) " (${d.received * 100 / d.total} %)" else "…") to "Ver"
            }
            pending.isNotEmpty() -> "Falta por descargar: ${pending.joinToString(", ") { it.name }}" to "Descargar"
            prefs.intervalBeforeFix != null -> {
                alert.visibility = View.VISIBLE
                alert.addView(
                    label("Se corrigió la pausa entre lecturas: de %.1f s a %.1f s. Puedes recuperarla en Rendimiento."
                        .format(prefs.intervalBeforeFix, prefs.captureIntervalSec), 13f, R.attr.ptText),
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
                )
                alert.addView(pillButton("Entendido", primary = false) { prefs.closeIntervalFix(restore = false); showAlert() })
                return
            }
            else -> {
                alert.visibility = View.GONE
                return
            }
        }
        alert.visibility = View.VISIBLE
        alert.addView(label(text, 13f, R.attr.ptText), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        alert.addView(pillButton(action, primary = false) { open<ResourcesActivity>() })
    }

    /** Recogido no se compone ni un renglón; al abrirlo se pinta lo último que llegó. */
    private fun updateResult(state: PanelState, force: Boolean = false) {
        val open = prefs.resultsOpen
        val note = (state as? PanelState.Result)?.result?.note
        val toggle = when {
            open -> "Ocultar resultados  ▴"
            note != null -> "Mostrar resultados  ▾\n$note"
            else -> "Mostrar resultados  ▾"
        }
        // Poner el mismo texto vuelve a medir y pintar la pantalla con cada lectura del juego.
        if (toggle != resultToggle.text.toString()) resultToggle.text = toggle
        resultBody.visibility = if (open) View.VISIBLE else View.GONE
        if (!open || state === shown && !force) return
        // Quien está leyendo más abajo o seleccionando texto no pierde el sitio.
        val reading = !force && shown is PanelState.Result && ((resultScroll?.scrollY ?: 0) > 0 || translation.hasSelection())
        resultPending.visibility = if (reading) View.VISIBLE else View.GONE
        if (!reading) showResult(state)
    }

    private fun currentPanel() = service?.panelState?.value ?: PanelState.Idle

    private fun showResult(state: PanelState) {
        shown = state
        val (main, second, foot) = when (state) {
            PanelState.Idle -> Triple("Aquí aparece la traducción completa.", "", "")
            PanelState.Searching -> Triple("Leyendo la pantalla…", "", "")
            is PanelState.NoText -> Triple("No se ha encontrado texto para traducir.", "", "")
            is PanelState.Error -> Triple(state.message, "", "")
            is PanelState.Notice -> Triple(state.message, "", "")
            is PanelState.Result -> Triple(
                state.result.translatedText, state.result.originalText,
                listOfNotNull(state.result.backendDisplayName, state.result.note, state.result.timestamp).joinToString(" · ") +
                    "\nMantén pulsada una palabra del original para conservarla o cambiar su traducción.",
            )
        }
        translation.text = main
        translation.setTextColor(
            themeColor(
                when (state) {
                    is PanelState.Result -> R.attr.ptText
                    is PanelState.Error -> R.attr.ptDanger
                    else -> R.attr.ptTextMuted
                },
            ),
        )
        original.text = second
        original.visibility = if (second.isEmpty()) View.GONE else View.VISIBLE
        origin.text = foot
        origin.visibility = if (foot.isEmpty()) View.GONE else View.VISIBLE
    }

    // ── Elecciones ───────────────────────────────────────────────────────

    private fun choose(tile: Tile) {
        when (tile) {
            Tile.OCR -> pick(tile.title, choices.ocrEngines(), choices.ocrEngine, choices::ocrSummary) { changed { choices.setOcrEngine(it) } }
            Tile.ENGINE -> choices.pickEngine(this) {
                changed {}
                lifecycleScope.launch {
                    if (ResourceManager.modelMissingFor(prefs.translationEngine)) confirm(
                        "Falta el modelo", "Ese motor necesita una descarga aparte. Mientras tanto se usará otro.", "Ver descargas",
                    ) { open<ResourcesActivity>() }
                }
            }
            Tile.DISPLAY -> pick(tile.title, choices.displays(), choices.display, choices::displaySummary) { changed { choices.setDisplay(it) } }
            Tile.REGION -> open<RegionsActivity>()
            Tile.PRESENTATION ->
                pick(tile.title, Choices.PRESENTATIONS, prefs.hideGameOverlays, Choices::presentationSummary) {
                    changed { choices.setPanelOnly(it) }
                    updateResult(currentPanel(), force = true)
                }
            Tile.GAME -> choices.pickGame(this) { changed {} }
            Tile.MODE ->
                pick(tile.title, ReadingMode.entries.map { it to it.title }, ReadingMode.of(prefs), { it.summary }) { mode ->
                    changed { choices.setMode(mode) }
                    if (mode == ReadingMode.CUSTOM) startActivity(SettingsActivity.intent(this, SettingsActivity.Category.OVERLAY))
                }
            Tile.PERFORMANCE ->
                pick(tile.title, Performance.entries.map { it to it.title }, prefs.performance, { it.summary }) { changed { prefs.performance = it } }
        }
    }

    /** Qué hacer con una palabra leída del juego: protegerla o fijar su traducción. */
    private fun editTerm(word: String) {
        val term = field("Palabra o nombre", word)
        val custom = field("Traducción", "").apply { visibility = View.GONE }
        val what = radios(listOf("Conservar siempre", "Asignar traducción personalizada"), 0) {
            custom.visibility = if (it == 1) View.VISIBLE else View.GONE
        }
        val game = prefs.gameProfile
        val where = radios(
            listOf(if (game.isEmpty()) "Añadir al glosario del juego (elige antes un juego)" else "Añadir al glosario del juego: $game",
                "Añadir al glosario general"),
            if (game.isEmpty()) 1 else 0,
        ).apply { getChildAt(0).isEnabled = game.isNotEmpty() }
        MaterialAlertDialogBuilder(this)
            .setTitle("Glosario")
            .setView(scroll(term, what, custom, where))
            .setPositiveButton("Guardar") { _, _ ->
                val translation = custom.text.toString().takeIf { custom.visibility == View.VISIBLE }
                prefs.addTerm(term.text.toString(), translation, toGame = where.checkedRadioButtonId == 0)
                choices.glossaryChanged()
                toast("Glosario actualizado")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun field(hint: String, value: String) = EditText(this).apply {
        this.hint = hint
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setText(value)
    }

    private fun radios(options: List<String>, checked: Int, onPick: (Int) -> Unit = {}) = RadioGroup(this).apply {
        options.forEachIndexed { i, text ->
            addView(RadioButton(context).apply { id = i; this.text = text; minHeight = dp(44) })
        }
        check(checked)
        setOnCheckedChangeListener { _, id -> onPick(id) }
    }

    private fun changed(change: () -> Unit) {
        change()
        refresh()
        lifecycleScope.launch {
            missing = ResourceManager.missingFor(this@MainActivity, prefs.sourceLangId, prefs.targetLang)
            engine = ResourceManager.localEngineFor(prefs.sourceLangId, prefs.targetLang)
            refresh()
        }
    }

    // ── Diseño ───────────────────────────────────────────────────────────

    private fun buildLayout() {
        statusDot = GradientDrawable().apply { shape = GradientDrawable.OVAL; setSize(dp(10), dp(10)) }
        status = label("", 12.5f, R.attr.ptTextMuted).apply {
            compoundDrawablePadding = dp(8)
            setCompoundDrawablesRelativeWithIntrinsicBounds(statusDot, null, null, null)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        start = pillButton("Iniciar", primary = true, ::toggle).apply { textSize = 17f; minHeight = dp(56) }
        val onceButton = pillButton("Una captura", primary = false, ::once).apply { minHeight = dp(56) }
        source = languageButton("Idioma del juego") {
            pick("Idioma del juego", choices.sources(), prefs.sourceLangId) { changed { choices.setSource(it) } }
        }
        target = languageButton("Traducir a") {
            pick("Traducir a", choices.targets(), choices.target) { changed { choices.setTarget(it) } }
        }
        auto = label("", 13f, R.attr.ptTextMuted).apply {
            gravity = Gravity.CENTER
            minHeight = dp(44)
            background = focusBackground(this@MainActivity)
            isFocusable = true
            setOnClickListener {
                prefs.autoDetectLang = !prefs.autoDetectLang
                refresh()
            }
        }
        alert = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(themeColor(R.attr.ptCard))
                setStroke(dp(1), themeColor(R.attr.ptWarning))
                cornerRadius = dp(14).toFloat()
            }
        }
        translation = label("", 17f, R.attr.ptText).apply {
            setTextIsSelectable(true)
            setLineSpacing(0f, 1.1f)
        }
        original = label("", 13f, R.attr.ptTextMuted).apply {
            var touched = 0
            isFocusable = true
            background = focusBackground(this@MainActivity)
            setOnTouchListener { _, event ->
                touched = getOffsetForPosition(event.x, event.y)
                false
            }
            setOnLongClickListener { editTerm(wordAt(text, touched)); true }
        }
        resultToggle = label("", 13.5f, R.attr.ptAccent, bold = true).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(44)
            background = focusBackground(this@MainActivity)
            isFocusable = true
            setOnClickListener {
                prefs.resultsOpen = !prefs.resultsOpen
                updateResult(currentPanel(), force = true)
            }
        }
        resultPending = pillButton("Hay una traducción nueva: ver", primary = false) {
            updateResult(currentPanel(), force = true)
            resultScroll?.scrollTo(0, 0)
        }.apply { visibility = View.GONE }
        origin = label("", 11.5f, R.attr.ptTextHint)

        val controls = column().apply {
            addView(line(start to 3f, onceButton to 2f), spaced(8))
            addView(alert, spaced(8))
            addView(
                line(
                    source to 1f,
                    iconButton(R.drawable.ic_sync, "Intercambiar idiomas") {
                        changed { if (!choices.swap()) toast("Ese idioma no se puede leer en pantalla") }
                    } to 0f,
                    target to 1f,
                ),
                spaced(8),
            )
            addView(auto, spaced(2))
        }
        val result = column().apply {
            setPadding(dp(16), dp(4), dp(16), dp(4))
            background = card()
            addView(resultToggle, spaced(0))
            resultBody = column().apply {
                setPadding(0, dp(4), 0, dp(10))
                addView(resultPending, spaced(0))
                addView(translation, spaced(6))
                addView(original, spaced(8))
                addView(origin, spaced(6))
            }
            addView(resultBody)
        }
        val built = HashMap<Tile, TextView>()
        val grid = column().apply {
            Tile.entries.chunked(2).forEach { pair ->
                addView(line(*pair.map { t -> tileView(t).also { built[t] = it } to 1f }.toTypedArray()), spaced(8))
            }
        }
        tiles = built
        val footer = line(
            pillButton("Preparar para viajar", primary = false) { open<ResourcesActivity>() } to 1f,
            iconButton(R.drawable.ic_history, "Historial") { open<HistoryActivity>() } to 0f,
            iconButton(R.drawable.ic_settings, "Ajustes") { open<SettingsActivity>() } to 0f,
            iconButton(R.drawable.ic_mode_off_on, "Detener y salir", ::exit) to 0f,
        )
        val compare = pillButton("Captura comparativa", primary = false, ::compare)
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(4))
            addView(label("Traductor", 20f, R.attr.ptText, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(status)
        }

        val wide = resources.configuration.screenWidthDp >= 600
        resultScroll = null
        val body: View = if (wide) {
            LinearLayout(this).apply {
                addView(scroll(controls, grid, compare, footer), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
                addView(scroll(result).also { resultScroll = it }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            }
        } else {
            scroll(controls, result, grid, compare, footer)
        }
        setContentView(
            column().apply {
                setBackgroundColor(themeColor(R.attr.ptBg))
                addView(header)
                addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                padForSystemBars(this)
            },
        )
        updateResult(currentPanel(), force = true)
        start.requestFocus()
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun card() = GradientDrawable().apply {
        setColor(themeColor(R.attr.ptCard))
        setStroke(dp(1), themeColor(R.attr.ptDivider))
        cornerRadius = dp(14).toFloat()
    }

    private fun scroll(vararg parts: View) = ScrollView(this).apply {
        addView(
            column().apply {
                setPadding(dp(12), 0, dp(12), dp(16))
                parts.forEach { addView(it, spaced(8)) }
            },
        )
    }

    private fun spaced(top: Int) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) }

    /** Vistas en fila; peso 0 ocupa solo lo suyo. */
    private fun line(vararg views: Pair<View, Float>) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        views.forEachIndexed { i, (view, weight) ->
            addView(
                view,
                LinearLayout.LayoutParams(if (weight > 0) 0 else WRAP_CONTENT, if (weight > 0) MATCH_PARENT else WRAP_CONTENT, weight)
                    .apply { if (i > 0) marginStart = dp(8) },
            )
        }
    }

    private fun languageButton(description: String, onClick: () -> Unit) = pillButton("", primary = false, onClick).apply {
        androidx.core.view.ViewCompat.setStateDescription(this, description)
    }

    private fun tileView(tile: Tile) = label("", 14.5f, R.attr.ptText).apply {
        setPadding(dp(14), dp(10), dp(14), dp(10))
        minHeight = dp(56)
        gravity = Gravity.CENTER_VERTICAL
        background = focusBackground(this@MainActivity, themeColor(R.attr.ptCard), 14)
        isFocusable = true
        setOnClickListener { choose(tile) }
    }

    private fun tile(tile: Tile, value: String) {
        tiles.getValue(tile).text = android.text.SpannableStringBuilder()
            .append(
                tile.title + "\n", android.text.style.TextAppearanceSpan(null, Typeface.NORMAL, sp(11.5f), hint, null), 0,
            )
            .append(value)
    }

    private val hint by lazy { android.content.res.ColorStateList.valueOf(themeColor(R.attr.ptTextMuted)) }
    private fun sp(v: Float) =
        android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics).toInt()

    companion object {

        /** La palabra que hay en [offset], o la primera del texto. */
        internal fun wordAt(text: CharSequence, offset: Int): String {
            val words = Regex("[\\p{L}\\p{N}'’-]+").findAll(text)
            return (words.firstOrNull { offset in it.range.first..it.range.last + 1 } ?: words.firstOrNull())?.value.orEmpty()
        }

        private var askedNotifications = false

        /** El panel está a la vista: el servicio decide con esto si vale la
         *  pena mandarle resultados y si puede seguir en modo «solo aquí». */
        @Volatile var isInForeground = false
            private set
        @Volatile var foregroundDisplayId: Int? = null
            private set
        @Volatile var isInMultiWindowMode = false
            private set
    }
}
