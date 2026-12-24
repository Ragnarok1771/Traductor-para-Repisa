package com.yumikata.app.translation.llm

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.StringRes
import com.yumikata.app.R
import com.yumikata.app.translation.TranslationBackend
import com.yumikata.app.translation.mnn.MnnTranslator

/**
 * Shared base for on-device LLM translation backends. Concrete subclasses
 * provide configuration: [id], [displayName], [priority], [quality],
 * [modelHelper], [promptStyle], [availMemFloorBytes].
 * The shared logic — usability gating, status formatting, dispatch through
 * the [MnnTranslator] singleton — lives here.
 *
 * Every on-device LLM also answers a free-form prompt ([PromptCompleter]),
 * through the same [MnnTranslator] and in its own chat envelope
 * ([promptStyle]): the general chat models (Qwen, Gemma), and Hunyuan-MT,
 * which was made to translate and answers a prompt all the same.
 *
 * Subclasses can override [supportsPair] to whitelist specific language pairs;
 * the default accepts any pair where source != target. They can also override
 * [translate] if they need engine-specific dispatch, but the default
 * [MnnTranslator] route covers every on-device backend after the :llama strip.
 *
 * `requiresInternet` and `isDegradedFallback` are sealed at this level —
 * every on-device LLM is offline and not a degraded fallback, by definition.
 */
abstract class OnDeviceLlmBackend(
    protected val context: Context,
    protected val enabledProvider: () -> Boolean,
    /** Whether the model may be run here at all, apart from the user's
     *  switch: a licence's territory (Hunyuan-MT 1.5). Read by
     *  [isSetUpFor], which the switch has no say in, so a run the user asks
     *  one model for cannot pass a restriction the switch's provider also
     *  carries. */
    private val permitted: () -> Boolean = { true },
) : TranslationBackend {

    protected abstract val modelHelper: ModelHelper
    protected abstract val promptStyle: PromptStyle

    /** Transient per-call floor checked at translate time inside
     *  [MnnTranslator]. If `availMem` drops below this value a translate
     *  call throws a transient exception and the registry's waterfall
     *  falls through to the next backend. Public so Settings can read it
     *  for the pre-toggle availMem gate (mirrors [totalMemFloorBytes]). */
    abstract val availMemFloorBytes: Long

    /** Permanent device-level floor: the minimum `MemoryInfo.totalMem` we
     *  require to even consider this backend installable on this device.
     *  Read by [meetsHardwareRequirements] (UI gate) and by
     *  [OnDeviceLlmDownloader] (download-time gate, via Settings). Public so
     *  Settings can wire its downloader without duplicating the constant. */
    abstract val totalMemFloorBytes: Long

    /** Public read-through for the settings UI: is the model committed to
     *  disk and ready to load? Wraps [ModelHelper.isInstalled] so the
     *  Settings renderer doesn't have to reach into the protected helper. */
    fun isInstalled(): Boolean = modelHelper.isInstalled(context)

    /** Public read-through for the settings UI: pretty-formatted on-disk size,
     *  localized (e.g. "1.5 GB" / "1,5 Go"). Wraps [ModelHelper.humanSize]. */
    fun humanSize(): String = modelHelper.humanSize(context)

    final override val requiresInternet: Boolean = false
    // false matches the abstraction (users opt into the on-device tier; they
    // aren't "degraded"). When an on-device LLM produces a translation because
    // an online backend transiently failed, the result gets cached and
    // outlasts the recovery — narrow staleness window we accept. The
    // inverse case (LLM displaced by transient memory, fallback returns a
    // result) is handled separately via WaterfallResult.displacedLlmId →
    // CaptureService.translateGroupsSeparately cache-skip.
    final override val isDegradedFallback: Boolean = false

    final override fun isUsable(source: String, target: String): Boolean =
        enabledProvider() && isSetUpFor(source, target)

    final override fun isSetUpFor(source: String, target: String): Boolean {
        if (!onDevice()) return false
        if (source.equals(target, ignoreCase = true)) return false
        return supportsPair(source, target)
    }

    /** The device can host the model, it may be run here, and it is on
     *  disk: everything [canComplete] asks but the user's switch. */
    private fun onDevice(): Boolean {
        // Hardware gate is the cheapest check and a hard prerequisite — a
        // device that can't even host the native library never proceeds. This
        // mirrors the UI's row-disabling logic so the waterfall can never
        // accidentally select an un-runnable backend even if a pref persists
        // across an OS / device change.
        if (!meetsHardwareRequirements()) return false
        if (!permitted()) return false
        return modelHelper.isInstalled(context)
    }

    /**
     * After a run the user asked this one model for, a translation
     * ([com.yumikata.app.translation.TranslationBackendRegistry.translateWith])
     * or an answer
     * ([com.yumikata.app.translation.TranslationBackendRegistry.completeWith]):
     * a model that is switched off is released as switching it off releases
     * it, unloaded and its mmap weight cache deleted, so one run
     * does not leave gigabytes resident and a model-sized cache on disk
     * that only the switch ever removes. A model that is switched on stays
     * loaded as after any translation, and is not made to wait for the
     * engine's lock to learn that: another translation can be holding it.
     * For one that is off the switch is read again under that lock
     * ([MnnTranslator.releaseIfOff]), so a model switched on during the run
     * is left alone.
     */
    suspend fun releaseAfterChosenRun() {
        if (enabledProvider()) return
        MnnTranslator.getInstance(context).releaseIfOff(
            modelPath = modelHelper.file(context).absolutePath,
            stillOff = { !enabledProvider() },
            deleteCache = { modelHelper.deleteMmapCache(context) },
        )
    }

    /**
     * True iff this device has the static hardware capabilities required to
     * run this backend at all (arm64 ABI + sufficient total RAM). Consulted
     * by:
     *   - the Settings UI to decide whether the row is interactive,
     *   - [isUsable] as the first gate in the registry waterfall,
     *   - [OnDeviceLlmDownloader.preflightRam] as a defense-in-depth check.
     *
     * Distinct from [isUsable]: this is a static device-level fact (doesn't
     * change while the app runs); [isUsable] is per-translation and depends
     * on prefs, file presence, and the language pair.
     */
    fun meetsHardwareRequirements(): Boolean = supportsRequiredAbi() && hasEnoughTotalMemory()

    /** Por qué este aparato no puede con el modelo, o nulo. */
    fun hardwareIncompatibilityReason(): String? = when {
        !supportsRequiredAbi() -> context.getString(R.string.llm_hardware_unsupported_arm64)
        !hasEnoughTotalMemory() ->
            context.getString(R.string.llm_hardware_unsupported_ram, (totalMemFloorBytes + 999_999_999L) / 1_000_000_000L)
        else -> null
    }

    /**
     * True iff this process is running 64-bit (and therefore can load MNN).
     *
     * `:mnn` builds for arm64-v8a only, so on a 32-bit-only device the
     * abiFilters policy in `:mnn/build.gradle.kts` keeps every MNN `.so` out
     * of the APK's 32-bit slice. The OS picks `armeabi-v7a` for that device,
     * the process runs as 32-bit, and `System.loadLibrary("mnn-chat")` would
     * fail. [android.os.Process.is64Bit] directly answers "can this process
     * load 64-bit `.so` files" — true on arm64-v8a / x86_64 hosts, false on
     * armeabi-v7a / x86. We deliberately do not use `Build.SUPPORTED_ABIS`
     * here: that's a device-static list, so on a hypothetical 64-bit device
     * running our 32-bit slice (a wrong App-Bundle split delivery) it would
     * incorrectly report compatibility.
     *
     * `nativeLibraryDir` is not used either: with `extractNativeLibs=false`
     * (modern AGP default) the `.so` files live inside the APK and are
     * mmap'd by the dynamic linker, so the directory on disk is empty.
     */
    private fun supportsRequiredAbi(): Boolean =
        android.os.Process.is64Bit()

    private fun hasEnoughTotalMemory(): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.totalMem >= totalMemFloorBytes
    }

    /**
     * Default: any pair where source != target. Subclasses can override to
     * whitelist specific language pairs (e.g. a JA→EN-only specialist model
     * during conservative-defaults rollouts).
     */
    protected open fun supportsPair(source: String, target: String): Boolean = true

    /**
     * Dispatch through the [MnnTranslator] singleton. Open so an
     * engine-specific subclass could re-route, but every on-device backend
     * after the :llama strip uses MNN — the override is unnecessary in
     * practice.
     */
    override suspend fun translate(text: String, source: String, target: String): String =
        MnnTranslator.getInstance(context).translate(
            text = text,
            source = source,
            target = target,
            modelPath = modelHelper.file(context).absolutePath,
            promptStyle = promptStyle,
            availMemFloorBytes = availMemFloorBytes,
        ).also { if (isRunaway(text, it)) throw OnDeviceLlmTransientException("$id: respuesta repetida sin fin") }

    internal companion object {
        private val LOOP = Regex("(.{1,12}?)\\1{11,}", RegexOption.DOT_MATCHES_ALL)

        /** El modelo se quedó en bucle («¡¡¡¡¡…»): pasa a veces con Qwen 3.5. No lo
         *  es si el propio original repite (un grito, una línea de puntos). */
        fun isRunaway(source: String, translated: String): Boolean =
            LOOP.containsMatchIn(translated) && !LOOP.containsMatchIn(source)
    }

    override fun close() {
        // The MnnTranslator singleton outlives any individual backend; closing
        // it from one backend's close() would tear down the engine for the
        // still-active sibling. Engine teardown happens at process death;
        // explicit teardown is via MnnTranslator.close() if ever needed.
    }
}
