package com.yumikata.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.yumikata.app.BuildConfig
import com.yumikata.app.CaptureService
import com.yumikata.app.OcrManager
import com.yumikata.app.Performance
import com.yumikata.app.PlayTranslateAccessibilityService
import com.yumikata.app.Grouping
import com.yumikata.app.Prefs
import com.yumikata.app.ReadingMode
import com.yumikata.app.R
import com.yumikata.app.capture.CaptureBackendResolver
import com.yumikata.app.diagnostics.CrashHandler
import com.yumikata.app.ocr.mangaocr.MangaOcrProvisioning
import com.yumikata.app.recursos.ResourceManager
import com.yumikata.app.translation.GroupTranslator
import com.yumikata.app.translation.llm.LlmPromptTemplates
import com.yumikata.app.translation.llm.PromptKind
import com.yumikata.app.translation.llm.humanSize
import com.yumikata.app.translationlog.HistoryImageStore
import com.yumikata.app.translationlog.TranslationHistoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Ajustes: la lista de categorías o, con [EXTRA_CATEGORY], una de ellas. */
class SettingsActivity : PageActivity() {

    enum class Category(val title: String, val summary: String) {
        CAPTURE("Captura", "Pantalla, zona, zonas excluidas y frecuencia"),
        OCR("OCR", "Motor de lectura, idioma automático y filtro de texto"),
        TRANSLATION("Traducción", "Motor, juego actual y glosario"),
        OVERLAY("Superposición", "Tamaño, colores, contorno, posición y duración"),
        CONTROLS("Controles y atajos", "Botones del mando y ajuste rápido"),
        DOWNLOADS("Descargas y almacenamiento", "Preparar para viajar, modelos y espacio"),
        PERFORMANCE("Rendimiento", "Batería, memoria y velocidad"),
        APPEARANCE("Apariencia", "Tema y color de Traductor"),
        PRIVACY("Privacidad y permisos", "Qué se guarda, qué se envía y qué permisos hay"),
        ABOUT("Acerca de", "Versión, licencia, créditos y diagnóstico"),
    }

    private lateinit var prefs: Prefs
    private lateinit var choices: Choices
    private var category: Category? = null
    private var storage: String? = null
    private var historyRows: Long = 0

    override val pageTitle get() = category?.title ?: "Ajustes"

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        choices = Choices(this)
        category = intent.getStringExtra(EXTRA_CATEGORY)?.let(Category::valueOf)
        super.onCreate(savedInstanceState)
    }

    override fun content(page: Page) = with(page) {
        when (category) {
            null -> Category.entries.forEach { c ->
                row(c.title, c.summary) { startActivity(intent(this@SettingsActivity, c)) }
            }
            Category.CAPTURE -> capture()
            Category.OCR -> ocr()
            Category.TRANSLATION -> translation()
            Category.OVERLAY -> overlay()
            Category.CONTROLS -> controls()
            Category.DOWNLOADS -> downloads()
            Category.PERFORMANCE -> performance()
            Category.APPEARANCE -> appearance()
            Category.PRIVACY -> privacy()
            Category.ABOUT -> about()
        }
    }

    // ── Captura ──────────────────────────────────────────────────────────

    private fun Page.capture() {
        section("Qué se captura")
        choice(
            "Pantalla del juego", "La pantalla que Traductor lee. En la AYN Thor, la superior es la principal.",
            choices.displays(), choices.display,
        ) { choices.setDisplay(it); redraw() }
        row("Regiones", "Qué partes de la pantalla se leen y cuáles no se leen nunca.", choices.regionSummary) {
            open<RegionsActivity>()
        }

        section("Cuándo se captura")
        slider(
            "Pausa entre lecturas",
            "Lo que espera entre dos lecturas de una escena que no para. Un menú o un diálogo nuevos no la esperan. " +
                "Cambiarla pasa a «Personalizado».",
            1..20, (prefs.captureIntervalSec * 2).toInt(), { "%.1f s".format(it / 2f) },
        ) { prefs.captureIntervalSec = it / 2f }
        switch(
            "Actualizar al tocar la pantalla", "Un toque en la pantalla del juego borra la traducción y vuelve a leer.",
            prefs.touchesRefreshTranslation,
        ) { prefs.touchesRefreshTranslation = it }
    }

    // ── OCR ──────────────────────────────────────────────────────────────

    private fun Page.ocr() {
        section("Motor de lectura")
        choice(
            "Motor para ${prefs.sourceLangId.displayName()}",
            "ML Kit es el más ligero. PaddleOCR es el más preciso en general. Meiki solo lee japonés y es más rápido: pruébalo si Paddle falla en tu juego.",
            choices.ocrEngines(), choices.ocrEngine,
        ) { token ->
            token ?: return@choice
            choices.setOcrEngine(token)
            redraw()
            offerMissing()
        }
        switch(
            "MangaOCR para japonés", "Segunda lectura para letras decorativas o verticales. Lento: conviene solo con «Una captura».",
            prefs.useMangaOcr,
        ) { on ->
            MangaOcrProvisioning.setEnabled(this@SettingsActivity, on, lifecycleScope)
            if (on && !MangaOcrProvisioning.helper().isInstalled(this@SettingsActivity)) {
                confirm("Falta el modelo MangaOCR", "Se descarga una sola vez desde Descargas.", "Ir a Descargas") {
                    open<ResourcesActivity>()
                }
            }
        }
        switch(
            "Ignorar furigana", "Descarta las letras pequeñas de lectura que van encima de los kanji.",
            prefs.filterFurigana,
        ) {
            prefs.filterFurigana = it
            OcrManager.instance.filterFuriganaEnabled = it
            CaptureService.instance?.refreshLiveOverlay()
        }

        section("Idioma del juego")
        switch(
            "Detectar el idioma automáticamente",
            "Cambia el idioma de origen cuando varias lecturas seguidas coinciden. Una palabra suelta, un nombre o un número no lo cambian.",
            prefs.autoDetectLang,
        ) { prefs.autoDetectLang = it }

        section("Qué texto se ignora")
        val refresh = { CaptureService.instance?.refreshLiveOverlay(); Unit }
        switch(
            "Filtro de contexto", "Deja como está el texto que no hay que traducir. Apagado, se traduce todo lo que se lea.",
            prefs.textFilterEnabled,
        ) { prefs.textFilterEnabled = it; refresh(); redraw() }
        if (prefs.textFilterEnabled) {
            switch("Números, niveles y estadísticas", "Level 13, HP 250/300, 60 FPS, 45 %.", prefs.filterNumbers) {
                prefs.filterNumbers = it; refresh()
            }
            switch("Fechas, horas y tiempo de juego", "AM 6, 2024/05/01, 12:30:15.", prefs.filterTimes) {
                prefs.filterTimes = it; refresh()
            }
            switch("Nombres propios", "Los deduce de la pantalla: quién habla y a quién pertenece cada barra de salud. Tu glosario manda.", prefs.filterNames) {
                prefs.filterNames = it; refresh()
            }
            switch("Texto que ya está en español", "Solo cuando el idioma de destino es el español.", prefs.filterSpanish) {
                prefs.filterSpanish = it; refresh()
            }
        }
    }

    // ── Traducción ───────────────────────────────────────────────────────

    private fun Page.translation() {
        section("Motor")
        row(
            "Motor de traducción",
            "Recomendado usa Bergamot y, si no conoce tus idiomas, ML Kit: los dos en la consola, también con Internet. Los " +
                "avanzados suenan más naturales, pero tardan mucho más y necesitan mucha memoria: son para «Una captura».",
            Choices.ENGINES.first { it.first == prefs.translationEngine }.second,
        ) { choices.pickEngine(this@SettingsActivity) { redraw(); offerMissing() } }
        if (prefs.translationEngine in listOf("qwen35_mnn_2b", "gemma_e2b_mnn")) {
            prompt(PromptKind.SYSTEM, "Instrucción general del modelo")
            prompt(PromptKind.TRANSLATION, "Instrucción de cada texto")
        }

        section("Juego y glosario")
        row(
            "Juego actual",
            "Cada juego recuerda sus idiomas, motores, regiones, aspecto, rendimiento y términos. Se elige a mano.",
            prefs.gameProfile.ifEmpty { "Ninguno" },
        ) { choices.pickGame(this@SettingsActivity) { redraw() } }
        if (prefs.gameProfile.isNotEmpty()) {
            row("Términos de ${prefs.gameProfile}", "Uno por línea: término=traducción, o solo el nombre para no traducirlo.") {
                askText("Términos de ${prefs.gameProfile}", prefs.gameGlossary(prefs.gameProfile), multiline = true) {
                    prefs.setGameGlossary(prefs.gameProfile, it)
                    glossaryChanged()
                }
            }
            row("Borrar el perfil de ${prefs.gameProfile}") {
                confirm("¿Borrar ${prefs.gameProfile}?", "Se pierden sus términos y sus ajustes. El glosario general no cambia.", "Borrar") {
                    val game = prefs.gameProfile
                    choices.setGame("")
                    prefs.deleteGame(game)
                    redraw()
                }
            }
        }
        row("Glosario general", "Términos que valen para todos los juegos: HP=PS, Attacker=Atacante…") {
            askText("Glosario general", prefs.textGlossary, multiline = true) {
                prefs.textGlossary = it
                glossaryChanged()
            }
        }
        row("Restaurar el glosario general") {
            confirm("¿Restaurar el glosario?", "Vuelve a la lista original y se pierden tus cambios.", "Restaurar") {
                prefs.textGlossary = Prefs.DEFAULT_GLOSSARY
                glossaryChanged()
            }
        }
    }

    private fun Page.prompt(kind: PromptKind, title: String) = row(
        title, "Se sustituyen {source}, {target} y {text}. Vacía, vuelve a la original.",
        if (kind.read(prefs) == null) "Original" else "Cambiada",
    ) {
        askText(title, LlmPromptTemplates.effectiveTemplate(kind), multiline = true) {
            if (kind.write(prefs, it)) glossaryChanged() else toast("Falta {text}: el modelo no recibiría qué traducir")
        }
    }

    private fun glossaryChanged() {
        choices.glossaryChanged()
        redraw()
    }

    // ── Superposición ────────────────────────────────────────────────────

    private fun Page.overlay() {
        val apply = {
            CaptureBackendResolver.activeOverlayUi?.refreshTranslationStyle()
            Unit
        }
        note("Los cambios se ven al momento sobre la traducción que esté en pantalla.")
        choice(
            "Modo de lectura", ReadingMode.of(prefs).summary, ReadingMode.entries.map { it to it.title }, ReadingMode.of(prefs),
        ) { choices.setMode(it); redraw() }
        section("Dónde se muestra")
        choice(
            "Presentación", "«Solo en este panel» deja la pantalla del juego intacta.",
            listOf(false to "Sobre el juego", true to "Solo en este panel"), prefs.hideGameOverlays,
        ) { choices.setPanelOnly(it); redraw() }
        slider(
            "Duración de «Una captura»", "Cuánto queda en pantalla la traducción de una sola captura.",
            0..60, prefs.oneShotSeconds, { if (it == 0) "Hasta el próximo toque" else "$it s" },
        ) { prefs.oneShotSeconds = it }

        section("Letra")
        slider("Tamaño", "Automático ajusta la letra al espacio del texto original.", 0..40, prefs.overlayTextSizeSp,
            { if (it == 0) "Automático" else "$it" }) { prefs.overlayTextSizeSp = it; apply() }
        slider("Tamaño mínimo", "Por debajo de este tamaño el cuadro crece en vez de encoger la letra.",
            Prefs.OVERLAY_MIN_TEXT_SP_DEFAULT..Prefs.OVERLAY_MIN_TEXT_SP_MAX, prefs.overlayMinTextSp, { "$it" },
        ) { prefs.overlayMinTextSp = it; apply() }
        choice("Fuente", null, FONTS, prefs.overlayFont) { prefs.overlayFont = it; apply(); redraw() }
        choice("Grosor", null, listOf(null to "Como el original", true to "Negrita", false to "Normal"), prefs.overlayBold) {
            prefs.overlayBold = it; apply(); redraw()
        }
        choice("Alineación", null, ALIGNS, prefs.overlayAlign) { prefs.overlayAlign = it; apply(); redraw() }

        section("Colores")
        choice("Color del texto", "Automático lo elige según el fondo del juego.", COLORS, prefs.overlayTextColorPreset) {
            prefs.overlayTextColorPreset = it; apply(); redraw()
        }
        choice("Color del fondo", "Automático imita el fondo original del texto.", COLORS, prefs.overlayBgColorPreset) {
            prefs.overlayBgColorPreset = it; apply(); redraw()
        }
        slider(
            "Opacidad del fondo",
            "Si la captura incluye los cuadros de Traductor, en modo continuo se dibujan opacos para no leerse a sí mismos.",
            20..100, prefs.overlayBgOpacityPercent, { "$it %" },
        ) { prefs.overlayBgOpacityPercent = it; apply() }
        slider("Contorno de la letra", null, 0..4, prefs.overlayOutlineDp, { if (it == 0) "Sin contorno" else "$it" }) {
            prefs.overlayOutlineDp = it; apply()
        }
        switch("Sombra", null, prefs.overlayShadow) { prefs.overlayShadow = it; apply() }

        section("Agrupación")
        choice(
            "Renglones", "Cómo se reparten en frases los renglones que están juntos.",
            listOf(Grouping.AUTO to "Automática", Grouping.ROWS to "Cada renglón por separado", Grouping.PARAGRAPHS to "Unir en párrafos"),
            prefs.grouping,
        ) { prefs.grouping = it; CaptureService.instance?.refreshLiveOverlay(); redraw() }

        section("Cuadro")
        slider("Margen interior", null, 0..12, prefs.overlayMarginDp, { "$it" }) { prefs.overlayMarginDp = it; apply() }
        slider("Esquinas redondeadas", null, 0..16, prefs.overlayCornerDp, { "$it" }) { prefs.overlayCornerDp = it; apply() }
        slider("Mover en horizontal", null, -60..60, prefs.overlayOffsetXDp, { "%+d".format(it) }) {
            prefs.overlayOffsetXDp = it; apply()
        }
        slider("Mover en vertical", null, -60..60, prefs.overlayOffsetYDp, { "%+d".format(it) }) {
            prefs.overlayOffsetYDp = it; apply()
        }
        switch("Dejar crecer el texto vertical", "Para japonés en columnas: la traducción se escribe en horizontal, aunque ocupe más ancho que el original.",
            prefs.verticalTextGrow) { prefs.verticalTextGrow = it; apply() }
        button("Restaurar el aspecto original", primary = false) {
            confirm("¿Restaurar el aspecto?", "Vuelven los valores de fábrica de letra, colores y cuadro.", "Restaurar") {
                prefs.resetOverlayStyle()
                apply()
                redraw()
            }
        }
    }

    // ── Controles ────────────────────────────────────────────────────────

    private fun Page.controls() {
        section("Atajos del mando")
        if (!PlayTranslateAccessibilityService.isEnabled(this@SettingsActivity)) {
            row("Activar el servicio de accesibilidad", "Android solo entrega los botones del mando a ese servicio.") {
                CapturePermission.openAccessibility(this@SettingsActivity)
            }
        }
        hotkey("Iniciar o detener", "Una pulsación enciende o apaga la traducción continua.", prefs.hotkeyTranslationTap) {
            prefs.hotkeyTranslationTap = it
        }
        hotkey("Ver mientras mantengo", "Traduce al mantener pulsado y lo quita al soltar.", prefs.hotkeyTranslation) {
            prefs.hotkeyTranslation = it
        }
        hotkey("Una captura", "Traduce la pantalla una vez.", prefs.hotkeyCaptureTap) { prefs.hotkeyCaptureTap = it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            section("Ajustes rápidos")
            row(
                "Añadir «Traductor» a los ajustes rápidos", "Un botón para iniciar y detener desde la barra del sistema.",
                if (prefs.quickTileAdded) "Añadido" else null,
            ) {
                QuickTile.requestAdd(this@SettingsActivity) { prefs.quickTileAdded = true; redraw() }
            }
        }
    }

    private fun Page.hotkey(title: String, subtitle: String, combo: String, save: (String) -> Unit) {
        val name = combo.split("+").mapNotNull { it.toIntOrNull() }.joinToString(" + ") {
            android.view.KeyEvent.keyCodeToString(it).removePrefix("KEYCODE_").removePrefix("BUTTON_")
        }
        row(title, subtitle, name.ifEmpty { "Sin atajo" }) {
            if (!PlayTranslateAccessibilityService.isConnected) {
                CapturePermission.openAccessibility(this@SettingsActivity)
            } else if (combo.isEmpty()) {
                recordHotkey(title, save)
            } else {
                pick(title, listOf(true to "Grabar otra combinación", false to "Quitar el atajo"), null) { again ->
                    if (again) recordHotkey(title, save) else { save(""); redraw() }
                }
            }
        }
    }

    private fun recordHotkey(title: String, save: (String) -> Unit) {
        HotkeySetupDialog.newInstance(title).apply {
            onHotkeySet = { keys -> save(keys.joinToString("+")); redraw() }
        }.show(supportFragmentManager, "atajo")
    }

    // ── Descargas ────────────────────────────────────────────────────────

    private fun Page.downloads() {
        row("Preparar para viajar", "Descarga lo que falte para tu par de idiomas y comprueba que funciona sin conexión.") {
            open<ResourcesActivity>()
        }
        row("Espacio usado por los modelos", null, storage ?: "Calculando…")
        if (storage == null) lifecycleScope.launch {
            storage = humanSize(this@SettingsActivity, withContext(Dispatchers.IO) { ResourceManager.storageUsed(this@SettingsActivity) })
            redraw()
        }
        note("Los modelos se guardan dentro de Traductor. Si borras los datos de la app o la desinstalas, se pierden.")
    }

    // ── Rendimiento ──────────────────────────────────────────────────────

    private fun Page.performance() {
        section("Cuánto trabaja Traductor")
        for (mode in Performance.entries) {
            row(mode.title, mode.summary, if (mode == prefs.performance && !prefs.customPace) "Activo" else null) {
                prefs.performance = mode
                redraw()
            }
        }
        if (prefs.customPace) {
            row(
                "Personalizado", "%s, con una pausa de %.1f s en lugar de %.1f s."
                    .format(prefs.performance.title, prefs.captureIntervalSec, prefs.performance.intervalSec), "Activo",
            )
            button("Restaurar los valores recomendados", primary = false) { prefs.performance = prefs.performance; redraw() }
        }
        prefs.intervalBeforeFix?.let { old ->
            note("Tu pausa entre lecturas estaba en %.1f s, que no es la de ningún modo, y se corrigió al actualizar.".format(old))
            button("Recuperar la pausa de %.1f s".format(old), primary = false) { prefs.closeIntervalFix(restore = true); redraw() }
        }
        note("Se puede cambiar con la traducción en marcha y cada juego recuerda el suyo. La pausa se afina en Captura.")
        section("Cómo se mira la pantalla")
        val shots = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && PlayTranslateAccessibilityService.isEnabled(this@SettingsActivity)
        if (shots) switch(
            "Con fotos sueltas (experimental)",
            "Android hace una foto cada vez que toca mirar, en lugar de copiar cada fotograma del juego. Puede calentar menos, y tarda " +
                "hasta medio segundo más en notar un cambio. Compáralo en tu consola: al cambiarlo se detiene la traducción.",
            prefs.singleShots,
        ) {
            CaptureService.instance?.stopCaptureSession("backend_changed")
            prefs.singleShots = it
        } else note("Recibe cada fotograma del juego. Mirarla con fotos sueltas necesita el servicio de accesibilidad y Android 11.")
        section("Medir")
        row("Diagnóstico", "Tiempos de cada paso, capturas ahorradas, memoria y comparación de motores.") { open<DiagnosticsActivity>() }
        section("Memoria")
        row("Liberar los modelos cargados", "Vacía de la memoria los motores que no se estén usando. Se vuelven a cargar solos.") {
            CaptureService.instance?.stopCaptureSession("free_memory")
            OcrManager.instance.releaseAll()
            lifecycleScope.launch {
                com.yumikata.app.translation.mnn.MnnTranslator.getInstance(applicationContext).unloadModel()
                toast("Memoria liberada")
            }
        }
        switch(
            "Recordar traducciones entre sesiones",
            "Lo ya traducido se guarda en la consola, sin imágenes ni fechas, y no se vuelve a traducir. No es el historial.",
            prefs.keepTranslations,
        ) {
            prefs.keepTranslations = it
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { GroupTranslator.openStored(applicationContext) }
                redraw()
            }
        }
        row(
            "Vaciar la caché de traducciones", "Las frases ya traducidas volverán a traducirse.",
            humanSize(this@SettingsActivity, GroupTranslator.storedBytes(this@SettingsActivity)),
        ) {
            GroupTranslator.clearShared()
            toast("Caché vacía")
            redraw()
        }
    }

    // ── Apariencia ───────────────────────────────────────────────────────

    private fun Page.appearance() {
        choice(
            "Tema", null,
            listOf(ThemeMode.DARK to "Oscuro", ThemeMode.LIGHT to "Claro", ThemeMode.SYSTEM to "Como el sistema"),
            prefs.themeMode,
        ) { prefs.themeMode = it; recreate() }
        choice("Color de acento", null, ACCENTS, prefs.accent) { prefs.accent = it; recreate() }
    }

    // ── Privacidad ───────────────────────────────────────────────────────

    private fun Page.privacy() {
        section("Qué se guarda")
        switch("Historial de traducciones", "Guarda en la consola el texto original y su traducción. Apagado de fábrica.",
            prefs.translationHistoryEnabled) {
            prefs.translationHistoryEnabled = it
            if (it) CaptureService.instance?.translationLogRecorderIfInitialized?.onHistoryEnabled()
            redraw()
        }
        if (prefs.translationHistoryEnabled) {
            switch("Guardar también la imagen", "La captura de cada traducción puntual.", prefs.captureImageHistoryEnabled) {
                prefs.captureImageHistoryEnabled = it
            }
        }
        row("Ver el historial", null, "$historyRows") { open<HistoryActivity>() }
        lifecycleScope.launch {
            val count = TranslationHistoryStore.count(this@SettingsActivity)
            if (count != historyRows) { historyRows = count; redraw() }
        }
        row("Borrar el historial", "Textos e imágenes guardados.", enabled = historyRows > 0) {
            confirm("¿Borrar todo el historial?", "No se puede deshacer.", "Borrar") {
                lifecycleScope.launch {
                    TranslationHistoryStore.clear(this@SettingsActivity)
                    HistoryImageStore.clearAll(this@SettingsActivity)
                    CaptureService.instance?.translationLogRecorderIfInitialized?.onHistoryCleared()
                    redraw()
                }
            }
        }

        section("Permisos")
        permission(
            "Servicio de accesibilidad", "Lee la pantalla del juego en consolas de doble pantalla y recibe los atajos del mando.",
            PlayTranslateAccessibilityService.isEnabled(this@SettingsActivity),
        ) { CapturePermission.openAccessibility(this@SettingsActivity) }
        permission(
            "Mostrar sobre otras apps", "Alternativa sin accesibilidad: dibuja la traducción y captura con el permiso del sistema.",
            Settings.canDrawOverlays(this@SettingsActivity),
        ) { CapturePermission.openOverlay(this@SettingsActivity) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permission(
                "Notificaciones", "Muestra que hay una sesión activa y permite detenerla.",
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            ) {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                )
            }
        }

        section("Cómo se tratan tus datos")
        note(
            "La captura, la lectura y la traducción se hacen en la consola. Traductor no tiene cuentas, anuncios, " +
                "estadísticas ni servidores propios.\n\n" +
                "Se conecta a internet solo para descargar los modelos que pidas y, si activas un servicio en línea, " +
                "para enviarle el texto leído.\n\n" +
                "Al pulsar Detener se cierra la captura, se cancela lo pendiente y se quita la notificación. " +
                "Las pantallas protegidas por otras apps no se pueden leer.",
        )
    }

    private fun Page.permission(title: String, subtitle: String, granted: Boolean, open: () -> Unit) =
        row(title, subtitle, if (granted) "Concedido" else "Sin conceder", onClick = open)

    // ── Acerca de ────────────────────────────────────────────────────────

    private fun Page.about() {
        section("Traductor")
        row("Versión", null, "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        row("Licencia", "Software libre: puedes usarlo, estudiarlo, modificarlo y compartirlo.", "GPL-3.0") {
            show("Licencia GPL-3.0", "LICENSE")
        }
        row(
            "Obra original", "Traductor es una adaptación independiente de PlayTranslate 4.1.1, de dominostars, bajo GPL-3.0. " +
                "No está afiliada a ese proyecto ni respaldada por él.",
        ) { startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/dominostars/playtranslate".toUri())) }
        row("Componentes de terceros", "Motores, modelos y sus licencias.") { show("Componentes de terceros", "TERCEROS.md") }
        section("Diagnóstico")
        val report = CrashHandler.lastReport(this@SettingsActivity)
        row(
            "Último error", "Se guarda solo en la consola. Puedes compartirlo para pedir ayuda.",
            if (report == null) "Ninguno" else "Compartir", enabled = report != null,
        ) {
            startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), "Compartir informe",
                ),
            )
        }
    }

    private fun show(title: String, asset: String) = startActivity(
        Intent(this, DocumentActivity::class.java).putExtra("title", title).putExtra("asset", asset),
    )

    // ── Común ────────────────────────────────────────────────────────────

    /** Tras elegir un motor cuyo modelo no está, ofrece ir a bajarlo. */
    private fun offerMissing() {
        lifecycleScope.launch {
            val engine = prefs.translationEngine
            val missing = ResourceManager.missingFor(this@SettingsActivity, prefs.sourceLangId, prefs.targetLang)
            val advanced = ResourceManager.modelMissingFor(engine)
            if (missing.isEmpty() && !advanced) return@launch
            confirm(
                "Falta un modelo", "El motor elegido necesita un modelo que aún no está en la consola. " +
                    "Hasta que lo descargues se usará otro motor disponible.",
                "Ir a Descargas",
            ) { open<ResourcesActivity>() }
        }
    }

    companion object {
        private const val EXTRA_CATEGORY = "category"

        fun intent(ctx: Context, category: Category): Intent =
            Intent(ctx, SettingsActivity::class.java).putExtra(EXTRA_CATEGORY, category.name)

        private val COLORS = listOf(
            "auto" to "Automático", "white" to "Blanco", "yellow" to "Amarillo", "cyan" to "Cian", "green" to "Verde",
            "black" to "Negro", "gray" to "Gris", "navy" to "Azul oscuro", "purple" to "Morado",
        )
        private val FONTS = listOf(
            "sans-serif" to "Normal", "sans-serif-condensed" to "Estrecha", "serif" to "Con serifa",
            "monospace" to "Monoespaciada", "casual" to "Informal",
            OverlayRenderConfig.PIXEL_FONT to "De píxeles",
        )
        private val ALIGNS = listOf("auto" to "Como el original", "left" to "Izquierda", "center" to "Centro", "right" to "Derecha")
        private val ACCENTS = listOf(
            AccentColor.Violet to "Violeta", AccentColor.Orchid to "Orquídea", AccentColor.Rose to "Rosa",
            AccentColor.Coral to "Coral", AccentColor.Amber to "Ámbar", AccentColor.Lime to "Lima", AccentColor.Mint to "Menta",
            AccentColor.Teal to "Verde azulado", AccentColor.Aqua to "Agua", AccentColor.Sky to "Cielo", AccentColor.Steel to "Acero",
        )
    }
}
