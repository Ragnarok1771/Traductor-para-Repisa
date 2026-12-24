package com.yumikata.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Rect
import android.hardware.display.DisplayManager
import androidx.core.content.edit
import com.google.mlkit.nl.translate.TranslateLanguage
import com.yumikata.app.language.ChineseScriptVariant
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.model.TranslationLangContext
import com.yumikata.app.security.SecretCipher
import com.yumikata.app.security.SecretCodec
import com.yumikata.app.ui.AccentColor
import com.yumikata.app.ui.ThemeMode
import java.util.concurrent.ConcurrentHashMap
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import org.json.JSONArray
import org.json.JSONObject

/** Una zona de la pantalla, en fracciones de su tamaño. */
data class RegionEntry(
    val label: String,
    val top: Float,
    val bottom: Float,
    val left: Float = 0f,
    val right: Float = 1f,
    val id: String = java.util.UUID.randomUUID().toString(),
    val enabled: Boolean = true,
) {
    val isFullScreen: Boolean get() = top <= 0f && bottom >= 1f && left <= 0f && right >= 1f

    fun displayName(context: Context): String = label.ifEmpty {
        context.getString(if (isFullScreen) R.string.region_default_full_screen else R.string.region_default_capture)
    }

    fun toRect(width: Int, height: Int) = Rect(
        (width * left).toInt(), (height * top).toInt(), (width * right).toInt(), (height * bottom).toInt(),
    )
}

/** Todos los ajustes de la aplicación, guardados en `yumikata_prefs`. */
class Prefs internal constructor(
    context: Context,
    private val codec: SecretCodec,
) {
    constructor(context: Context) : this(context, SecretCipher)

    private val sp: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    init { migrateSecretsToEncrypted() }

    // ── Acceso ───────────────────────────────────────────────────────────

    private inner class Pref<T>(
        val key: String,
        val read: SharedPreferences.(String) -> T,
        val write: SharedPreferences.Editor.(String, T) -> Unit,
    ) : ReadWriteProperty<Prefs, T> {
        override fun getValue(thisRef: Prefs, property: KProperty<*>): T = sp.read(key)
        override fun setValue(thisRef: Prefs, property: KProperty<*>, value: T) = sp.edit { write(key, value) }
    }

    private fun bool(key: String, default: Boolean) =
        Pref(key, { getBoolean(it, default) }, { k, v -> putBoolean(k, v) })

    private fun int(key: String, default: Int, range: IntRange) =
        Pref(key, { getInt(it, default).coerceIn(range) }, { k, v -> putInt(k, v.coerceIn(range)) })

    private fun text(key: String, default: String = "") =
        Pref(key, { getString(it, default) ?: default }, { k, v -> putString(k, v) })

    private fun optionalText(key: String) =
        Pref(key, { getString(it, null) }, { k, v -> if (v == null) remove(k) else putString(k, v) })

    private fun secret(key: String, default: String = "") =
        Pref(key, { readSecret(it, default) }, { k, v -> writeSecret(k, v) })

    /** Emite al empezar y cada vez que cambia alguna de [keys]. */
    fun observe(vararg keys: String): Flow<Unit> = callbackFlow {
        val watched = keys.toHashSet()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == null || changed in watched) trySend(Unit)
        }
        sp.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { sp.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    // ── Idiomas ──────────────────────────────────────────────────────────

    var sourceLang by text(KEY_SOURCE_LANG, TranslateLanguage.JAPANESE)
    val sourceLangId: SourceLangId get() = SourceLangId.fromCode(sourceLang) ?: SourceLangId.JA

    val targetLang: String get() = sp.getString(KEY_TARGET_LANG, null) ?: TranslateLanguage.SPANISH
    val targetChineseVariant: ChineseScriptVariant
        get() = ChineseScriptVariant.fromCode(sp.getString(KEY_TARGET_CHINESE_VARIANT, null))

    fun setTarget(code: String, chineseVariant: ChineseScriptVariant = ChineseScriptVariant.SIMPLIFIED) = sp.edit {
        putString(KEY_TARGET_LANG, code)
        putString(KEY_TARGET_CHINESE_VARIANT, chineseVariant.code)
    }

    fun langContext(sourceOverride: SourceLangId? = null) =
        TranslationLangContext(sourceOverride ?: sourceLangId, targetLang, targetChineseVariant)

    var autoDetectLang by bool("auto_detect_lang", false)

    // ── OCR ──────────────────────────────────────────────────────────────

    fun ocrBackendToken(id: SourceLangId): String? = sp.getString("ocr_backend_${id.code}", null)
    fun setOcrBackendToken(id: SourceLangId, token: String) {
        sp.edit { putString("ocr_backend_${id.code}", token) }
        clearOfflineVerified() // la prueba se hizo con el motor anterior
    }
    fun clearOcrBackendToken(id: SourceLangId) = sp.edit { remove("ocr_backend_${id.code}") }

    fun slowOcrPromptAnswered(id: SourceLangId): Boolean = sp.getBoolean("slow_ocr_prompt_answered_${id.code}", false)
    fun setSlowOcrPromptAnswered(id: SourceLangId) = sp.edit { putBoolean("slow_ocr_prompt_answered_${id.code}", true) }

    var filterFurigana by bool("filter_furigana", true)
    var useMangaOcr by bool("use_manga_ocr", false)

    // ── Captura ──────────────────────────────────────────────────────────

    var captureDisplayIds: Set<Int>
        get() = sp.getString(KEY_DISPLAY_IDS, null)?.split(",")?.mapNotNull { it.toIntOrNull() }
            ?.toCollection(LinkedHashSet())?.ifEmpty { null } ?: linkedSetOf(0)
        set(v) = sp.edit { putString(KEY_DISPLAY_IDS, v.joinToString(",")) }

    private var captureIntervalStored by Pref(
        "capture_interval_sec",
        { getFloat(it, DEFAULT_CAPTURE_INTERVAL_SEC).coerceAtLeast(MIN_CAPTURE_INTERVAL_SEC) },
        { k, v -> putFloat(k, v.coerceAtLeast(MIN_CAPTURE_INTERVAL_SEC)) },
    )
    var captureIntervalSec: Float
        get() = captureIntervalStored
        set(v) { captureIntervalStored = v }
    val captureIntervalMs: Long get() = (captureIntervalSec * 1000).toLong()

    var touchesRefreshTranslation by bool("touches_refresh_translation", true)

    /** Segundos que dura en pantalla una traducción puntual; 0 = hasta tocarla o detener. */
    var oneShotSeconds by int("one_shot_seconds", 0, 0..60)

    /** Regiones de traducción de una pantalla, activas o no; sin ninguna activa se lee entera. */
    fun translationZones(displayId: Int): List<RegionEntry> =
        if (sp.contains("translation_zones_$displayId")) readRegions("translation_zones_$displayId")
        else listOfNotNull(regionBefore043(displayId))
    fun setTranslationZones(displayId: Int, zones: List<RegionEntry>) = writeRegions("translation_zones_$displayId", zones)
    fun activeZones(displayId: Int) = translationZones(displayId).filter { it.enabled }

    /** Zonas que nunca se leen (minimapa, barras de vida, estadísticas del emulador); mandan sobre las anteriores. */
    fun exclusionZones(displayId: Int): List<RegionEntry> = readRegions("exclusion_zones_$displayId")
    fun setExclusionZones(displayId: Int, zones: List<RegionEntry>) = writeRegions("exclusion_zones_$displayId", zones)
    fun activeExclusions(displayId: Int) = exclusionZones(displayId).filter { it.enabled }

    /** La zona única que guardaban las versiones anteriores. */
    private fun regionBefore043(displayId: Int): RegionEntry? {
        val id = regionMap().optString(displayId.toString())
        return (DEFAULT_REGION_LIST + readRegions(KEY_REGION_LIST)).firstOrNull { it.id == id && !it.isFullScreen }
    }

    private fun regionMap(): JSONObject =
        runCatching { JSONObject(sp.getString(KEY_SELECTED_REGION_BY_DISPLAY, null) ?: "{}") }.getOrDefault(JSONObject())

    private fun readRegions(key: String): List<RegionEntry> = runCatching {
        val array = JSONArray(sp.getString(key, null) ?: "[]")
        List(array.length()) { i ->
            val o = array.getJSONObject(i)
            RegionEntry(
                label = o.optString("label"),
                top = o.getDouble("top").toFloat(),
                bottom = o.getDouble("bottom").toFloat(),
                left = o.optDouble("left", 0.0).toFloat(),
                right = o.optDouble("right", 1.0).toFloat(),
                id = o.getString("id"),
                enabled = o.optBoolean("enabled", true),
            )
        }
    }.getOrDefault(emptyList())

    private fun writeRegions(key: String, list: List<RegionEntry>) {
        val array = JSONArray()
        for (e in list) {
            array.put(
                JSONObject().put("label", e.label).put("top", e.top.toDouble()).put("bottom", e.bottom.toDouble())
                    .put("left", e.left.toDouble()).put("right", e.right.toDouble()).put("id", e.id)
                    .put("enabled", e.enabled),
            )
        }
        sp.edit { putString(key, array.toString()) }
    }

    // ── Filtro y glosario ────────────────────────────────────────────────

    var textFilterEnabled by bool("text_filter_enabled", true)
    var filterNumbers by bool("filter_numbers", true)
    var filterTimes by bool("filter_times", true)
    var filterSpanish by bool("filter_spanish", true)

    /** Glosario común a todos los juegos; ver `TextFilter.parseGlossary`. */
    var textGlossary by text("text_glossary", DEFAULT_GLOSSARY)

    /** Nombre del juego activo, o vacío. Ver [switchGame]. */
    var gameProfile by text(KEY_GAME_PROFILE)
        private set

    /**
     * Cambia de juego: guarda los ajustes de [isPerGame] en el que se deja y repone los
     * del que entra. Uno nuevo empieza con los que haya en ese momento. «Ninguno» también
     * tiene los suyos, así que volver a él los recupera.
     */
    fun switchGame(game: String) {
        if (game == gameProfile) return
        val saved = JSONObject()
        sp.all.filterKeys(::isPerGame).forEach { (key, value) ->
            // La inicial del tipo: un entero y un decimal de JSON no se distinguen al volver.
            saved.put(key, (value ?: return@forEach).javaClass.simpleName.take(1) + value)
        }
        val next = sp.getString("game_settings_$game", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        sp.edit {
            putString("game_settings_$gameProfile", saved.toString())
            putString(KEY_GAME_PROFILE, game)
            if (next == null) return@edit
            sp.all.keys.filter(::isPerGame).forEach { remove(it) }
            for (key in next.keys()) {
                val value = next.getString(key)
                when (value.first()) {
                    'B' -> putBoolean(key, value.drop(1).toBoolean())
                    'I' -> putInt(key, value.drop(1).toInt())
                    'F' -> putFloat(key, value.drop(1).toFloat())
                    'S' -> putString(key, value.drop(1))
                }
            }
        }
    }

    private fun isPerGame(key: String) = key in PER_GAME_KEYS || PER_GAME_PREFIXES.any(key::startsWith)
    val gameProfiles: List<String>
        get() = (sp.getStringSet("game_profiles", null) ?: emptySet()).sorted()

    fun gameGlossary(game: String): String = sp.getString("glossary_game_$game", "") ?: ""
    fun setGameGlossary(game: String, glossary: String) = sp.edit {
        putStringSet("game_profiles", (gameProfiles + game).toSet())
        putString("glossary_game_$game", glossary)
    }
    fun deleteGame(game: String) {
        if (gameProfile == game) switchGame("")
        sp.edit {
            putStringSet("game_profiles", (gameProfiles - game).toSet())
            remove("glossary_game_$game")
            remove("game_settings_$game")
        }
    }

    /** Añade o cambia un término; sin [translation], el nombre se conserva siempre. */
    fun addTerm(term: String, translation: String?, toGame: Boolean) {
        fun clean(s: String) = s.replace(Regex("[=|#\\n]"), " ").trim()
        val source = clean(term).ifEmpty { return }
        val target = translation?.let(::clean).orEmpty()
        val old = if (toGame) gameGlossary(gameProfile) else textGlossary
        val rest = old.lines().filterNot { it.substringBefore('=').trim().equals(source, ignoreCase = true) }
        val new = (listOf(if (target.isEmpty()) source else "$source=$target") + rest).joinToString("\n").trim()
        if (toGame) setGameGlossary(gameProfile, new) else textGlossary = new
    }

    /** Los términos del juego van delante: mandan sobre los generales. */
    val activeGlossary: String
        get() = if (gameProfile.isEmpty()) textGlossary else gameGlossary(gameProfile) + "\n" + textGlossary

    // ── Superposición ────────────────────────────────────────────────────

    /** El panel de resultados, desplegado o no. Se recuerda por separado para cada
     *  presentación: sobre el juego empieza recogido y «solo aquí», abierto. */
    var resultsOpen: Boolean
        get() = sp.getBoolean("results_open_$hideGameOverlays", hideGameOverlays)
        set(v) = sp.edit { putBoolean("results_open_$hideGameOverlays", v) }

    /** Verdadero: la traducción solo se muestra en la pantalla inferior. */
    var hideGameOverlays by bool("hide_game_overlays", false)
    var verticalTextGrow by bool("vertical_text_grow", false)
    var overlayMinTextSp by int("overlay_min_text_sp", OVERLAY_MIN_TEXT_SP_DEFAULT, OVERLAY_MIN_TEXT_SP_DEFAULT..OVERLAY_MIN_TEXT_SP_MAX)
    var overlayBgOpacityPercent by int("overlay_bg_opacity", 100, 20..100)
    var overlayTextColorPreset by text("overlay_text_color", "auto")
    var overlayBgColorPreset by text("overlay_bg_color", "auto")

    /** 0 = ajustar al hueco del texto original. */
    var overlayTextSizeSp by int("overlay_text_size_sp", 0, 0..40)
    var overlayFont by text("overlay_font", "sans-serif")
    var overlayBold by bool("overlay_bold", true)
    var overlayOutlineDp by int("overlay_outline_dp", 1, 0..4)
    var overlayShadow by bool("overlay_shadow", false)
    var overlayMarginDp by int("overlay_margin_dp", OVERLAY_MARGIN_DEFAULT, 0..12)
    var overlayCornerDp by int("overlay_corner_dp", 0, 0..16)
    var overlayAlign by text("overlay_align", "auto")
    var overlayOffsetXDp by int("overlay_offset_x_dp", 0, -60..60)
    var overlayOffsetYDp by int("overlay_offset_y_dp", 0, -60..60)

    fun resetOverlayStyle() = sp.edit {
        sp.all.keys.filter { it.startsWith("overlay_") }.forEach { remove(it) }
        remove("vertical_text_grow")
    }

    // ── Motores de traducción ────────────────────────────────────────────

    /** Motor elegido, o [ENGINE_AUTO]: el primero disponible, y si falla el siguiente. */
    var translationEngine by text(KEY_TRANSLATION_ENGINE, ENGINE_AUTO)

    /** Fecha en que un par tradujo de verdad en este teléfono sin conexión; 0 = sin comprobar. */
    fun offlineVerifiedAt(source: String, target: String): Long = sp.getLong("offline_ok_${source}_$target", 0L)
    fun setOfflineVerified(source: String, target: String, at: Long) = sp.edit { putLong("offline_ok_${source}_$target", at) }
    fun clearOfflineVerified() = sp.edit { sp.all.keys.filter { it.startsWith("offline_ok_") }.forEach { remove(it) } }

    var llmSystemPrompt by optionalText("llm_system_prompt")
    var llmTranslationPrompt by optionalText("llm_translation_prompt")
    var llmBatchPrompt by optionalText("llm_batch_prompt")
    var llmContextEnabled by bool("llm_context_enabled", false)

    var deeplApiKey by secret(KEY_DEEPL_KEY)
    var deeplEnabled by bool("deepl_enabled", false)
    var geminiApiKey by secret(KEY_GEMINI_KEY)
    var geminiEnabled by bool("gemini_enabled", false)
    var geminiModel by text("gemini_model", DEFAULT_GEMINI_MODEL)
    var openaiApiKey by secret(KEY_OPENAI_KEY)
    var openaiEnabled by bool("openai_enabled", false)
    var openaiModel by text("openai_model", DEFAULT_OPENAI_MODEL)
    var openaiBaseUrl by text("openai_base_url", DEFAULT_OPENAI_BASE_URL)
    val isCustomOpenaiBaseUrl: Boolean
        get() = openaiBaseUrl.trim().trimEnd('/') != DEFAULT_OPENAI_BASE_URL.trimEnd('/')
    var deepseekApiKey by secret(KEY_DEEPSEEK_KEY)
    var deepseekEnabled by bool("deepseek_enabled", false)
    var deepseekModel by text("deepseek_model", DEFAULT_DEEPSEEK_MODEL)

    // ── Historial, controles y apariencia ────────────────────────────────

    var translationHistoryEnabled by bool("translation_history_enabled", false)
    var captureImageHistoryEnabled by bool("capture_image_history_enabled", false)

    var hotkeyTranslation by text("hotkey_translation")
    var hotkeyTranslationTap by text("hotkey_translation_tap")
    var hotkeyCaptureTap by text("hotkey_capture_tap")
    var quickTileAdded by bool("quick_tile_added", false)

    var themeMode: ThemeMode
        get() = ThemeMode.fromKey(sp.getString("theme_mode", null))
        set(v) = sp.edit { putString("theme_mode", v.storageKey) }
    var accent: AccentColor
        get() = AccentColor.byName(sp.getString("accent_name", null))
        set(v) = sp.edit { putString("accent_name", v.name) }

    // Solo compilaciones de depuración, sin interfaz.

    // ── Claves de servicios en línea (cifradas) ──────────────────────────

    @androidx.annotation.VisibleForTesting
    internal fun readSecret(key: String, default: String): String {
        val stored = sp.getString(key, null) ?: return default
        if (stored.isEmpty()) return ""
        DECRYPTED_SECRETS[key]?.let { if (it.codec === codec && it.stored == stored) return it.plaintext }
        val plaintext = codec.decrypt(key, stored) ?: return ""
        synchronized(DECRYPTED_SECRETS) {
            // Si alguien borró o cambió la clave mientras se descifraba, no se guarda la vieja.
            if (sp.getString(key, null) == stored) DECRYPTED_SECRETS[key] = DecryptedSecret(codec, stored, plaintext)
        }
        return plaintext
    }

    private fun writeSecret(key: String, value: String): Boolean {
        val stored = if (value.isEmpty()) "" else codec.encrypt(key, value) ?: return false
        synchronized(DECRYPTED_SECRETS) {
            sp.edit { putString(key, stored) }
            DECRYPTED_SECRETS.remove(key)
        }
        return true
    }

    private fun migrateSecretsToEncrypted() {
        if (sp.contains(KEY_SECRETS_ENCRYPTED_MIGRATED)) return
        synchronized(SECRET_MIGRATION_LOCK) {
            if (sp.contains(KEY_SECRETS_ENCRYPTED_MIGRATED)) return
            val updates = HashMap<String, String>()
            for (key in listOf(KEY_DEEPL_KEY, KEY_GEMINI_KEY, KEY_OPENAI_KEY, KEY_DEEPSEEK_KEY)) {
                val raw = sp.getString(key, null)?.takeIf { it.isNotEmpty() } ?: continue
                val enc = codec.encrypt(key, raw) ?: return
                updates[key] = enc
            }
            sp.edit {
                updates.forEach { (key, enc) -> putString(key, enc) }
                putBoolean(KEY_SECRETS_ENCRYPTED_MIGRATED, true)
            }
        }
    }

    internal fun readInstanceSecret(slot: String, default: String = ""): String = readSecret(slot, default)
    /** Falso si el cifrado de Android falló: no se guardó nada. */
    internal fun writeInstanceSecret(slot: String, value: String): Boolean = writeSecret(slot, value)

    internal fun clearInstanceSecret(slot: String) {
        synchronized(DECRYPTED_SECRETS) {
            sp.edit { remove(slot) }
            DECRYPTED_SECRETS.remove(slot)
        }
    }

    companion object {
        const val FILE = "yumikata_prefs"
        const val MIN_CAPTURE_INTERVAL_SEC = 0.5f
        const val DEFAULT_CAPTURE_INTERVAL_SEC = 1.0f
        const val OVERLAY_MIN_TEXT_SP_DEFAULT = 6
        const val OVERLAY_MIN_TEXT_SP_MAX = 20

        const val DEFAULT_OPENAI_MODEL = "chat-latest"
        const val DEFAULT_OPENAI_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_GEMINI_MODEL = "gemini-flash-lite-latest"
        const val DEFAULT_DEEPSEEK_MODEL = "deepseek-v4-flash"
        const val DEFAULT_MISTRAL_MODEL = "mistral-small-2603"
        const val DEFAULT_GROQ_MODEL = "openai/gpt-oss-20b"
        const val DEFAULT_OPENROUTER_MODEL = "google/gemini-2.5-flash-lite"
        const val DEFAULT_CLAUDE_MODEL = "claude-haiku-4-5-20251001"
        const val DEFAULT_INDEX_TRANSLATE_MODEL = "Index-Translate-35B-A3B"

        const val KEY_SOURCE_LANG = "source_lang"
        const val KEY_TARGET_LANG = "target_lang"
        private const val KEY_TARGET_CHINESE_VARIANT = "target_chinese_variant"
        const val KEY_GAME_PROFILE = "game_profile"
        private val PER_GAME_KEYS = setOf(
            KEY_SOURCE_LANG, KEY_TARGET_LANG, KEY_TARGET_CHINESE_VARIANT, KEY_TRANSLATION_ENGINE, "auto_detect_lang",
            KEY_REGION_LIST, KEY_SELECTED_REGION_BY_DISPLAY, KEY_PERFORMANCE_MODE, "capture_interval_sec", "vertical_text_grow",
        )
        private val PER_GAME_PREFIXES = listOf("ocr_backend_", "translation_zones_", "exclusion_zones_", "overlay_")
        const val KEY_PERFORMANCE_MODE = "performance_mode"
        private const val KEY_DISPLAY_IDS = "capture_display_ids"
        private const val KEY_REGION_LIST = "region_list"
        private const val KEY_SELECTED_REGION_BY_DISPLAY = "selected_region_by_display"
        const val KEY_DEEPL_KEY = "deepl_api_key"
        const val KEY_GEMINI_KEY = "gemini_api_key"
        const val KEY_OPENAI_KEY = "openai_api_key"
        const val KEY_DEEPSEEK_KEY = "deepseek_api_key"
        private const val KEY_SECRETS_ENCRYPTED_MIGRATED = "secrets_encrypted_migrated"
        const val KEY_TRANSLATION_ENGINE = "translation_engine"
        const val ENGINE_AUTO = "auto"

        const val OVERLAY_MARGIN_DEFAULT = 3

        val DEFAULT_GLOSSARY = """
            # Una línea por término. Ejemplos:
            #   Término=Traducción fija
            #   Término=Traducción|error|error   (corrige esos errores del motor)
            #   Nombre                           (no se traduce nunca)
            HP=PS|CV|PV
            MP=PM
            Attacker=Atacante
            Defender=Defensor
            Supporter=Apoyo
            Equipment=Equipamiento
            Inventory=Inventario
            Skills=Habilidades
            New Game=Nueva partida
            Continue=Continuar
            Save=Guardar
            Load=Cargar
            Settings=Ajustes
            Options=Opciones
            Items=Objetos
            はじめから=Nueva partida
            つづきから=Continuar
            セーブ=Guardar|ahorrar|salvar
            ロード=Cargar
            設定=Ajustes
            アイテム=Objetos
            装備=Equipo
            スキル=Habilidades
            ステータス=Estado
            攻撃力=Ataque
            防御力=Defensa
            魔法=Magia
            戻る=Volver
            決定=Aceptar
            はい=Sí
            いいえ=No
        """.trimIndent()

        val DEFAULT_REGION_LIST: List<RegionEntry> = listOf(
            RegionEntry("Pantalla completa", 0.00f, 1.00f, id = "default_full"),
            RegionEntry("Mitad inferior", 0.50f, 1.00f, id = "default_bottom_50"),
            RegionEntry("Tercio inferior", 0.67f, 1.00f, id = "default_bottom_33"),
            RegionEntry("Cuarto inferior", 0.75f, 1.00f, id = "default_bottom_25"),
            RegionEntry("Mitad superior", 0.00f, 0.50f, id = "default_top_50"),
            RegionEntry("Tercio superior", 0.00f, 0.33f, id = "default_top_33"),
        )

        private class DecryptedSecret(val codec: SecretCodec, val stored: String, val plaintext: String)
        private val DECRYPTED_SECRETS = ConcurrentHashMap<String, DecryptedSecret>()
        private val SECRET_MIGRATION_LOCK = Any()

        fun hasMultipleDisplays(context: Context): Boolean {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            return dm.capturableDisplays().size > 1
        }

        /** Mostrar solo abajo: elegido por la persona, con otra pantalla donde leer
         *  y una sola pantalla capturada. */
        fun shouldUseInAppOnlyMode(context: Context): Boolean {
            val prefs = Prefs(context)
            return prefs.hideGameOverlays && !isSingleScreen(context) && prefs.captureDisplayIds.size <= 1
        }

        /** Falso si la aplicación y el juego pueden verse a la vez. */
        fun isSingleScreen(context: Context): Boolean =
            !hasMultipleDisplays(context) && !(MainActivity.isInForeground && MainActivity.isInMultiWindowMode)
    }
}
