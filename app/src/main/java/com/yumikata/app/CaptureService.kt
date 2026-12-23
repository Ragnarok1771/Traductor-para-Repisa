package com.yumikata.app

import android.app.Notification
import android.app.NotificationChannel
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.app.NotificationManager
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.view.Display
import android.view.WindowManager
import android.os.Binder
import android.os.Build
import android.os.PowerManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.yumikata.app.model.OcrProvenance
import com.yumikata.app.model.PendingTranslation
import com.yumikata.app.model.TextSegment
import com.yumikata.app.model.TranslationResult
import com.yumikata.app.ocr.DeviceFrameReader
import com.yumikata.app.ocr.FrameReader
import com.yumikata.app.ocr.FrameReaders
import com.yumikata.app.ocr.NoTextMemo
import com.yumikata.app.ocr.ReadRequest
import com.yumikata.app.ocr.ReaderAttribution
import com.yumikata.app.ocr.ReaderTranslations
import com.yumikata.app.translation.GroupTranslation
import com.yumikata.app.translation.GroupTranslator
import com.yumikata.app.ocr.registry.OcrModelManager
import com.yumikata.app.ocr.registry.selectionToken
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.hardware.display.DisplayManager
import com.yumikata.app.capture.CaptureBackend
import com.yumikata.app.capture.CaptureBackendResolver
import com.yumikata.app.capture.MediaProjectionCaptureBackend
import com.yumikata.app.capture.MediaProjectionCaptureSource
import com.yumikata.app.capture.MediaProjectionController
import com.yumikata.app.capture.StreamKind
import com.yumikata.app.overlay.OverlayHost
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.language.SourceLanguageProfiles
import com.yumikata.app.translation.TranslationBackendRegistry
import com.yumikata.app.ui.DegradedWarningKind
import com.yumikata.app.ui.GrowthLimits
import com.yumikata.app.ui.OverlayRenderConfig
import com.yumikata.app.ui.TextBox
import com.yumikata.app.ui.noTextStatusMessage
import com.yumikata.app.overlay.OwnWindows

private const val TAG = "CaptureService"
private const val NOTIF_ID = 1001
private const val CHANNEL_ID = "traductor_sesion"

/** A one-shot session's Failed message when [CaptureService.isConfigured] is
 *  false. [CaptureService.runCaptureCycle] checks before it captures anything;
 *  [CaptureService.runFrameCycle] checks on entry, so a frame handed to it is
 *  still released. */
private const val NOT_CONFIGURED_MESSAGE = "Sin configurar"

/**
 * Foreground service that owns the OCR + translation pipeline.
 *
 * Translation backends are owned by [TranslationBackendRegistry]
 * (registered at app start in [PlayTranslateApplication.onCreate]).
 * The default waterfall order is:
 *
 *  1. DeepL      — if an API key is configured in Settings
 *  2. Google      — free `translate.googleapis.com/translate_a/t` endpoint ("Lingva")
 *  3. ML Kit     — offline fallback when both online options are unavailable
 *
 * Notes are shown inline with the result only when the chosen backend
 * is the degraded fallback (ML Kit today).
 */
class CaptureService : Service() {

    // ── Binder ────────────────────────────────────────────────────────────

    inner class LocalBinder : Binder() {
        fun getService(): CaptureService = this@CaptureService
    }

    private val binder = LocalBinder()
    override fun onBind(intent: Intent): IBinder = binder

    // ── Coroutines ────────────────────────────────────────────────────────

    internal val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // ── Region session ───────────────────────────────────────────────────
    //
    // All state tied to a specific capture region lives here. On region
    // change the old session is cancelled and replaced atomically — no
    // field-by-field reset needed.

    // ── Pipeline ──────────────────────────────────────────────────────────

    internal val ocrManager get() = OcrManager.instance

    /**
     * The set of displays the user has selected to translate. P1 introduces
     * this as the source of truth; downstream phases (P4) wire per-display
     * loops and modes off of it. Per-display state in CaptureService
     * (region, status bar, OCR pipeline) all key off the displayId the
     * caller passes — there is no implicit "primary" inside the capture
     * pipeline. The in-app UI's notion of "current display" is tracked
     * separately via [primaryGameDisplayId] / [lastInteractedDisplayId].
     */
    internal var gameDisplayIds: Set<Int> = emptySet()

    /**
     * The last display whose floating icon (or touch sentinel) received
     * user input. Used by [primaryGameDisplayId] to pick the "intent"
     * display for hotkey one-shots and the in-app panel UI when more
     * than one display is selected. Null until the user touches anything.
     *
     * Setter refreshes [activeRegionLiveData] so the in-app region label
     * tracks whatever display the user is currently focused on.
     */
    internal var lastInteractedDisplayId: Int? = null
        set(value) {
            if (field == value) return
            field = value
            recalcActiveRegionLiveData()
        }

    /**
     * Best-effort "primary" display for actions that need a single target
     * (volume-button hotkey one-shot, in-app result panel, and the
     * region label / Translate button text in the in-app UI). Prefers
     * the last-interacted display so the user's recent intent wins;
     * falls back to the first id in [gameDisplayIds] (insertion order
     * is stable thanks to LinkedHashSet); finally [Display.DEFAULT_DISPLAY]
     * if the set is empty.
     *
     * A display the backend cannot capture ([CaptureBackend.canCapture]: one
     * that no longer exists, or this app's own private projection display)
     * is passed over, as [shouldSkipDisplay] passes a missing one over: with
     * auto-translate off, a removed display (a monitor unplugged) stays in
     * both fields, since the display listener that repairs them runs only
     * while live, and the capture and game-language hotkeys, the in-app
     * one-shot and the translation-error pill would otherwise target it.
     * Until 2026-10-14 the test was bare existence, which a private display
     * passes.
     *
     * On the MediaProjection backend this is always [Display.DEFAULT_DISPLAY] —
     * MediaProjection can only mirror that display, so it is the only one the
     * app can capture, OCR, or overlay there.
     */
    fun primaryGameDisplayId(): Int {
        if (!CaptureBackendResolver.active().requiresAccessibilityService) {
            return android.view.Display.DEFAULT_DISPLAY
        }
        val backend = CaptureBackendResolver.active()
        val capturable = { id: Int -> backend.canCapture(this, id) }
        return lastInteractedDisplayId?.takeIf(capturable)
            ?: gameDisplayIds.firstOrNull(capturable)
            ?: android.view.Display.DEFAULT_DISPLAY
    }
    /** Tracks whether [configureSaved] has populated capture-time state
     *  (displayIds). Keeping this distinct from manager presence means
     *  a translation-only path that constructs translators via
     *  [ensureLanguageManagersFor] doesn't cause [isConfigured]
     *  to report ready-for-capture when displays haven't actually
     *  been set. */
    private var hasCaptureStateConfigured: Boolean = false

    /**
     * Per-display capture-region overrides. A floating-icon menu region
     * pick or a one-shot drag-defined region writes to this map keyed by
     * the display the gesture targeted. [activeRegionForDisplay] consults
     * this map first, then falls back to the persisted per-display
     * selection (and ultimately to a full-screen region).
     */
    private val overrideRegions: MutableMap<Int, RegionEntry> = mutableMapOf()

    /** True when [displayId] currently has an override region applied. */
    fun isOverrideForDisplay(displayId: Int): Boolean = displayId in overrideRegions

    /**
     * Resolve the active region for [displayId]: override map first, then
     * persisted per-display selection from Prefs ([Prefs.selectedRegionIdForDisplay]),
     * finally a full-screen fallback. Modes call this every cycle so a mid-
     * session region change picks up without a configureSaved round-trip.
     */
    fun activeRegionForDisplay(displayId: Int): RegionEntry {
        overrideRegions[displayId]?.let { return it }
        val prefs = Prefs(this)
        val regionId = prefs.selectedRegionIdForDisplay(displayId)
        if (regionId.isNotEmpty()) {
            prefs.getRegionList().firstOrNull { it.id == regionId }?.let { return it }
        }
        return DEFAULT_REGION
    }

    /**
     * Observable region for the in-app panel UI (button label, etc.).
     * Tracks the *primary* display's active region — the user expects the
     * UI to describe whatever display they last interacted with.
     * Updated by [recalcActiveRegionLiveData] from setters that change the
     * primary id or the primary's region.
     */
    val activeRegionLiveData = MutableLiveData(DEFAULT_REGION)

    /**
     * Backwards-compat accessor for legacy single-display callers in the
     * in-app UI. Returns the primary display's active region — the same
     * value the LiveData tracks. Per-display logic in modes / one-shot
     * should call [activeRegionForDisplay] directly with their own id.
     */
    val activeRegion: RegionEntry get() = activeRegionForDisplay(primaryGameDisplayId())

    /** Re-evaluate the primary's active region and emit it on the LiveData
     *  if it changed. Cheap to call; safe to invoke from any setter that
     *  could affect what the primary's region resolves to. */
    private fun recalcActiveRegionLiveData() {
        val current = activeRegionForDisplay(primaryGameDisplayId())
        if (activeRegionLiveData.value != current) {
            activeRegionLiveData.value = current
        }
    }

    // ── Outbound event streams ────────────────────────────────────────────
    //
    // One-shot captures use [CaptureSession] returned from
    // [captureOnce] / [processScreenshot]. Everything else (live mode,
    // hold-to-preview, service-level "Idle" on config change) flows
    // through [panelState]. The activity observes both — the one-shot
    // session takes precedence while one is active because its
    // emissions land in the same VM after [panelState]'s sticky replay
    // has been deduped by the VM.

    /** Background panel state — the latest state any non-one-shot
     *  producer (live mode, hold-to-preview) has emitted. Sticky
     *  (StateFlow) so a STOP→START reattach delivers the current
     *  value to a re-subscribed observer; the VM identity-dedupes
     *  service-emitted results separately from locally-emitted ones,
     *  so the replay can't displace a drag-sentence local result
     *  the VM is now showing.
     *
     *  [PanelState.Idle] is the initial / cleared state; consumers
     *  treat it as "no signal" rather than "show Idle UI" so a
     *  sticky Idle replay doesn't reset the VM on every reattach.
     *  Transient "Idle" UI signals (config change, region swap)
     *  go through [statusUpdates] instead. */
    private val _panelState = MutableStateFlow<PanelState>(PanelState.Idle)
    val panelState: StateFlow<PanelState> = _panelState.asStateFlow()

    /** Transient service-level status signals — used by [configureSaved]
     *  and [resetConfiguration] to ask the activity to flip its panel
     *  to "Idle" when a region/config change invalidates the current
     *  display. SharedFlow with replay = 0 so the signal fires once;
     *  late subscribers don't see it (which is intentional — a stale
     *  "Idle" shouldn't override a later valid result on STOP→START
     *  reattach). */
    private val _statusUpdates = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val statusUpdates: SharedFlow<String> = _statusUpdates.asSharedFlow()

    // ── Internal emit helpers (callable from sibling capture modes) ──────

    internal fun emitResult(result: TranslationResult) {
        _panelState.value = PanelState.Result(result)
        // Deliberately NO commit to either record ([livePanelRecord],
        // [panelEmissions]) here: only screen-derived deliveries
        // ([translateAndSendToPanel], [emitPanelResult]) record. A deliberate
        // flow (re-translate, deferred history) emitting through this writer
        // shows text that is NOT the live screen — recording it would make
        // the screen's unchanged text look new and let the live loop stomp
        // the user's requested result one settled cycle later
        // ([LivePanelRecord]).
    }
    internal fun emitError(message: String) {
        _panelState.value = PanelState.Error(message)
        livePanelRecord.clear()
        panelEmissions.clear()
    }
    /**
     * The panel's "a live cycle looked at [displayId] and found nothing"
     * state — the live-tier twin of the one-shot's [CaptureState.NoText],
     * built from the same message + provenance so the in-app page renders
     * one no-text status for both (tappable source language, OCR gear).
     *
     * Deliberately pins NO screenshot, unlike every one-shot no-text. The
     * gear exists so the user can switch OCR engine when "no results" is
     * really "the engine didn't see it", and while live mode is running the
     * LOOP is what acts on that switch: the engine resolves per OCR call
     * ([com.yumikata.app.ocr.registry.OcrEngineRegistry.engineFor]), so the
     * next look already uses the new one, reading the screen as it is NOW.
     * A pinned frame would only buy a re-read of stale pixels — and on the
     * pinhole tier those pixels carry our own overlay boxes (its OCR runs on
     * a filled COPY, never on the honest frame), so re-OCRing them would
     * read our translations back as source text.
     *
     * [attribution] names who looked, when the caller's read knows it (the
     * hold and every live tier); null attributes the look to the device
     * engine selected for the current source language
     * ([DeviceFrameReader.noTextAttribution]).
     */
    internal fun emitLiveNoText(displayId: Int, attribution: ReaderAttribution? = null) {
        val region = activeRegionForDisplay(displayId)
        val srcId = Prefs(this).sourceLangId
        _panelState.value = PanelState.NoText(
            noTextMessage(displayId, region),
            ocrProvenanceFor(
                attribution ?: DeviceFrameReader.noTextAttribution(this, srcId),
                displayId, region, srcId,
            ),
        )
        // The recorded text is no longer what the panel shows — identical
        // text REAPPEARING after a no-text gap must deliver again.
        livePanelRecord.clear()
        panelEmissions.clear()
    }
    /** Reset the sticky panel stream to [PanelState.Idle] so its replay can't re-show a
     *  stale result after the activity returns (e.g. from the language picker). Idle is a
     *  no-op for the panel collector, so this does NOT itself blank the on-screen result —
     *  the caller clears the VM separately (and can keep the result visible until then). */
    internal fun clearPanel() {
        _panelState.value = PanelState.Idle
        livePanelRecord.clear()
        panelEmissions.clear()
    }

    /** Observable translation-degradation state — one [DegradedWarningKind]
     *  drives every consumer:
     *   - floating icon *color* (yellow when [kind] != [DegradedWarningKind.None]
     *     and in live mode),
     *   - floating icon *menu pill label* (None hides, Offline / LowMemory
     *     pick their respective strings),
     *   - inline result note (CaptureService.translate selects the matching
     *     `R.string.note_*` based on the same enum).
     *  Set atomically by [setDegraded] from the translate site (so the
     *  whole translation outcome maps to one state value, not two
     *  independently-mutable bits). */
    val degradationState: MutableLiveData<DegradedWarningKind> =
        MutableLiveData(DegradedWarningKind.None)

    /** Convenience: any kind other than [DegradedWarningKind.None] counts
     *  as "translation degraded" for icon-color and legacy boolean APIs. */
    val translationDegraded: Boolean
        get() = degradationState.value != DegradedWarningKind.None

    private val mainHandler = Handler(Looper.getMainLooper())

    /** Set the degradation kind. [DegradedWarningKind.None] is the reset
     *  state used by live-mode teardown, the source==target OCR-only
     *  bypass, and overlay close — anything that means "no warning
     *  applies right now." */
    internal fun setDegraded(kind: DegradedWarningKind) {
        if (degradationState.value == kind) return
        degradationState.postValue(kind)
        // Post to main thread: setDegraded is called from background coroutines,
        // and syncIconState sets View properties. Posting also ensures the
    }

    /** Sugar for "no warning" — used by reset paths that don't care to spell
     *  out [DegradedWarningKind.None] inline. */
    internal fun setDegraded(degraded: Boolean) {
        setDegraded(
            if (degraded) DegradedWarningKind.Offline
            else DegradedWarningKind.None
        )
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "onCreate")
        instance = this
        createNotificationChannel()
        ContextCompat.registerReceiver(
            this, sessionReceiver,
            IntentFilter().apply {
                addAction(ACTION_STOP_SESSION)
                addAction(ACTION_TRANSLATE_NOW)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        PlayTranslateAccessibilityService.instance?.registerHotkeyCallbacks()
        observeSourceLanguage()
    }

    /** Sin START_STICKY: una sesión que el sistema mató no debe volver a
     *  capturar por su cuenta; la reinicia el usuario. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_SESSION) stopCaptureSession("intent")
        return START_NOT_STICKY
    }

    /** Quitar la app de recientes es salir: la sesión termina con ella. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        stopCaptureSession("task_removed")
        stopSelf()
    }

    override fun onDestroy() {
        Log.i(TAG, "onDestroy")
        stopCaptureSession("service_destroyed")
        runCatching { unregisterReceiver(sessionReceiver) }
        if (mediaProjectionOverlayUiLazy.isInitialized()) mediaProjectionOverlayUi.destroy()
        if (mediaProjectionCaptureSourceLazy.isInitialized()) mediaProjectionCaptureSource.destroy()
        mediaProjectionControllerIfInitialized?.destroy()
        instance = null
        serviceScope.cancel()
        PlayTranslateAccessibilityService.instance?.onHotkeyActivated = null
        PlayTranslateAccessibilityService.instance?.onHotkeyReleased = null
        super.onDestroy()
    }

    // ── Public API ────────────────────────────────────────────────────────

    /** Apply a temporary override region to [displayId]. Does not change
     *  language/engines. Persisted region selection on Prefs is unchanged —
     *  this is a transient runtime override (e.g. a one-shot drag-defined
     *  region) that masks the persisted choice until [clearOverride]
     *  (or a fresh [configureSaved]) clears it. */
    fun configureOverride(displayId: Int, region: RegionEntry) {
        overrideRegions[displayId] = region
        afterRegionChange(setOf(displayId))
    }

    /** Clear the override for [displayId] and signal a region change so
     *  live mode caches and the in-app region label re-resolve from Prefs.
     *  Always fires [afterRegionChange] — the floating-menu clear-region
     *  path rewrites Prefs *before* calling this, so side effects must run
     *  even when there was no runtime override to drop, otherwise the
     *  cleared display's overlay/cleanRef/region label stay pinned to the
     *  prior region. */
    fun clearOverride(displayId: Int) {
        overrideRegions.remove(displayId)
        afterRegionChange(setOf(displayId))
    }

    /** Clear every per-display region override. Used by [configureSaved]
     *  to reset the runtime to a clean "use the persisted selection"
     *  state across all displays. */
    private fun clearAllOverrides() {
        if (overrideRegions.isEmpty()) return
        val cleared = overrideRegions.keys.toSet()
        overrideRegions.clear()
        afterRegionChange(cleared)
    }

    /** Side effects shared by every region-changing entry point: hide
     *  any region indicator + active translation overlay so they don't
     *  show stale state, cancel in-flight one-shots, refresh live mode
     *  if it was running (so the new region takes effect on the next
     *  cycle). [changedDisplayIds] identifies the displays whose regions
     *  changed — only those displays get their overlay hidden, their
     *  live mode refreshed, and their region indicator flashed. Other
     *  displays' caches are still valid and shouldn't be invalidated
     *  (avoids a wasteful re-OCR cycle and a brief stale-box flash, and
     *  prevents PinholeOverlayMode from grabbing its own still-visible
     *  overlay pixels in the next raw capture because hide and refresh
     *  scopes are now aligned). */
    private fun afterRegionChange(changedDisplayIds: Set<Int>) {
        recalcActiveRegionLiveData()
        val ui = CaptureBackendResolver.activeOverlayUi
        ui?.hideRegionIndicator()
        for (id in changedDisplayIds) ui?.hideTranslationOverlayForDisplay(id)
        oneShotManager.cancel()
        if (isLive) {
            // Region change — only the changed displays' modes need to
            // pick up the new region on their next OCR cycle via
            // [activeRegionForDisplay]. refresh() clears their cached
            // state (cachedBoxes, cleanRef, dedup) so the next cycle
            // reads the new region instead of replaying stale dedup/cache
            // values.
            for (id in changedDisplayIds) liveModes[id]?.refresh()
            for (id in changedDisplayIds) flashRegionIndicator(id)
        }
    }

    /** Configure capture-time state (the set of displays). Region for each
     *  display is resolved per-call from [Prefs.selectedRegionIdForDisplay]
     *  — there is no longer a "the saved region" on the service. Any
     *  outstanding per-display overrides are cleared (a fresh configure
     *  treats the persisted Prefs as the source of truth). Callers pass
     *  [Prefs.captureDisplayIds] verbatim; [gameDisplayIds] keeps that raw
     *  selection, and only the region-change fan-out is resolved through
     *  the backend shim — see the comment below. */
    fun configureSaved(
        displayIds: Set<Int>,
        primaryDisplayId: Int = displayIds.firstOrNull() ?: 0,
    ) {
        // Resolve the region-change fan-out through the backend shim. The
        // raw prefs selection can name displays the active backend cannot
        // capture (a second-screen id while MediaProjection mirrors only the
        // default display). Live start already resolves via setLiveDisplays,
        // and the region picker writes its selection under the resolved id —
        // so fanning out over the raw ids sent afterRegionChange's
        // refresh/flash to a display whose region map has no entry
        // (full-screen fallback, which the indicator silently skips) instead
        // of the display the picker wrote and live mode actually captures.
        // On the accessibility backend: the selection's connected displays,
        // else the default display.
        //
        // gameDisplayIds deliberately keeps the RAW selection: its
        // cardinality is load-bearing. shouldSkipDisplay's foreground gate
        // and oneShotFanoutDisplayIds' single-display exception both read
        // `gameDisplayIds.size` to tell a genuine single-display setup from
        // a stale multi-display selection that capturableTargets collapsed
        // to the MediaProjection fallback — storing the collapsed set would
        // disarm that guard and let a fan-out one-shot OCR the app's own
        // foregrounded UI (Codex review find).
        val resolvedIds = CaptureBackendResolver.active().capturableTargets(this, displayIds)

        // Hide overlays for displays leaving the selection — the wasLive
        // path tears them down via setLiveDisplays(emptySet)→mode.stop, but
        // the not-live path has no other cleanup, so a residual override
        // overlay on a now-deselected display would otherwise stay
        // painted on a screen the app no longer captures.
        val removedIds = gameDisplayIds - displayIds
        val ui = CaptureBackendResolver.activeOverlayUi
        for (id in removedIds) ui?.hideTranslationOverlayForDisplay(id)

        gameDisplayIds   = displayIds
        // Track the user's intent for the primary so the in-app UI focuses
        // on it. Keeps lastInteractedDisplayId fresh for the new selection.
        val rememberedPrimary = lastInteractedDisplayId
        if (primaryDisplayId in displayIds) {
            lastInteractedDisplayId = primaryDisplayId
        } else if (rememberedPrimary != null && rememberedPrimary !in displayIds) {
            // The remembered primary fell out of the selection (display
            // deselected in settings). Re-home it onto a selected display —
            // the same repair onDisplayRemoved performs — because
            // primaryGameDisplayId() prefers this field WITHOUT a membership
            // check, so a stale value would keep routing hotkey one-shots
            // and the in-app panel to a display the service no longer
            // captures. firstOrNull: no caller passes an empty set today
            // (the Prefs getter never returns one), and null simply defers
            // to primaryGameDisplayId's own fallback chain.
            lastInteractedDisplayId = displayIds.firstOrNull()
        }
        overrideRegions.clear()
        hasCaptureStateConfigured = true
        translator.reconcileBackendPreference()
        _statusUpdates.tryEmit(getString(R.string.status_idle))
        // The activity flips the panel to Idle on that signal: it leaves its
        // Result state, so both delivery records clear (identical text read
        // after this must deliver again). livePanelRecord was not cleared
        // here before: a furigana-tier gap of the same shape.
        livePanelRecord.clear()
        panelEmissions.clear()
        // Treat saved-region reconfig as a region change for the running
        // pipeline: refreshes live modes' cached boxes/cleanRef/dedup so
        // the next cycle reads the new region instead of replaying stale
        // state, cancels in-flight one-shots tied to the prior region,
        // and clears each display's overlay. Symmetric with
        // configureOverride / clearOverride, both of which already do
        // this. Pass the full resolved set because configureSaved is the
        // fan-out path — every selected display's region selection in
        // Prefs may have been rewritten by the caller before this call.
        // Region indicator should only flash on still-selected displays,
        // so removed ids stay out of the changed set.
        afterRegionChange(resolvedIds)
    }

    /** Single-display convenience for un-migrated callers. Resolves to
     *  the multi-display path with the supplied id treated as primary. */
    fun configureSaved(displayId: Int) {
        configureSaved(
            displayIds = Prefs(this).captureDisplayIds.ifEmpty { setOf(displayId) },
            primaryDisplayId = displayId,
        )
    }

    /** The saved configuration for a hold that arrives before any configurer
     *  has run. [configureSaved] is otherwise MainActivity's, the live
     *  toggle's and the one-shot tap's; a service the Quick Settings tile
     *  cold-started has had none of them, and the hold cycle refuses an
     *  unconfigured service ([OneShotManager] runCycleStages), which the
     *  Moto painted as "Screenshot failed" four times on 2026-10-09 with
     *  no screenshot attempted. Each hold trigger calls this on entry,
     *  ahead of the fan-out's target selection (which reads
     *  [gameDisplayIds]), so the first hold captures the saved displays
     *  and regions exactly as every later one does. A no-op once
     *  configured: a reconfigure would clear the per-display overrides
     *  and cancel the one-shots in flight.
     *
     *  An override already applied to the cold service (the floating
     *  menu's region pick, the region editor's drawn region) is the user's
     *  latest word on the region and is carried across: [configureSaved]
     *  resets overrides to the persisted selection, right for a fresh
     *  configure from Settings, wrong here, where the hold would OCR the
     *  saved region instead of the one just chosen (Codex review). */
    internal fun configureSavedIfNeeded(primaryDisplayId: Int? = null) {
        if (isConfigured) return
        val pending = overrideRegions.toMap()
        if (primaryDisplayId != null) configureSaved(primaryDisplayId)
        else configureSaved(displayIds = Prefs(this).captureDisplayIds)
        for ((id, region) in pending) configureOverride(id, region)
    }

    /** This service's translate handshake over the process's one cache
     *  ([TranslationCache.shared]), with the floating icon's badge as its
     *  degraded sink ([setDegraded]). Every translate entry point below
     *  delegates to it; the camera tool, the import tool and
     *  select-to-translate hold their own over the same cache. */
    internal val translator by lazy { GroupTranslator(this, TranslationCache.shared, ::setDegraded) }

    // ── Cancellation correctness for one-shot sessions ────────────────────
    //
    // Cancellation must always end up at [CaptureState.Cancelled] — never
    // at [CaptureState.Failed] (would surface a cryptic error flash) and
    // never stuck at [CaptureState.InProgress] (would replay stale
    // "Capturing" status on STOP→START). Four complementary safeguards
    // achieve this; they each handle a different scenario, and removing
    // any one of them silently re-introduces a class of regression.
    //
    //   A. Pipeline-level CancellationException re-throw
    //      ([runFrameCycle], the capture-once core behind both sessions).
    //      Its broad `catch (Exception)` block would otherwise swallow
    //      cancellation and convert it to [PipelineOutcome.Failed] /
    //      [CaptureState.Failed] with a runtime message like
    //      "StandaloneCoroutine was cancelled". A leading
    //      `catch (CancellationException) { throw e }` lets cancellation
    //      reach the launched coroutine's completion.
    //
    //   B. Waterfall CancellationException re-throw
    //      ([TranslationBackendRegistry.translate]).
    //      Without it, a cancelled capture would waterfall through every
    //      backend doing wasted fallback work the cancelled caller can
    //      never deliver. The registry's catch arm explicitly re-throws.
    //
    //   C. Structured fan-out via coroutineScope
    //      ([translateGroupsSeparately]).
    //      Per-group async translations are children of a coroutineScope
    //      inside the calling capture job, NOT of the long-lived
    //      serviceScope. Cancelling the capture job cancels the children
    //      structurally so they don't keep mutating translationCache /
    //      degradedState after the session has been marked terminal.
    //
    //   D. invokeOnCompletion safety net
    //      ([attachCancellationTerminal] below).
    //      For the cancel-before-dispatch case (job cancelled while the
    //      launched coroutine is still queued), no exception is ever
    //      thrown and the pipeline body never runs — so layers A–C have
    //      nothing to do. The Job.invokeOnCompletion hook still fires
    //      and writes [CaptureState.Cancelled] explicitly.
    //
    // Activity collectors complete the picture by treating Cancelled as
    // silent — MainActivity clears its session reference, TranslationResultActivity
    // calls finish(). The combined effect: every one-shot session
    // transitions to exactly one of Done / NoText / Failed / Cancelled
    // before its observer detaches, with no flashes or stuck states.
    //
    // If you add a new `catch (Exception)` block anywhere on the capture
    // hot path, prefix it with `catch (CancellationException) { throw e }`
    // — the test `TranslationResultViewModelDedupTest` doesn't exercise
    // this path (the full pipeline is too Android-heavy for unit tests),
    // so a regression here won't fail any current automated check.

    // ── Live mode ─────────────────────────────────────────────────────────
    //
    // Interaction-driven: capture once, show overlay, then wait for user
    // input. On input → hide overlay + start debounce timer. When the
    // timer expires (no further input) → capture again.

    /** Backing field for [liveModeState]. Written ONLY by [setLiveDisplays]
     *  on the empty↔non-empty boolean transition. */
    private val _liveModeState = MutableLiveData(false)

    /** Observable live mode state. Observers receive boolean transitions.
     *  Read-only externally; the only writer is [setLiveDisplays]. */
    val liveModeState: LiveData<Boolean> get() = _liveModeState

    /** True iff any per-display [LiveMode] is currently running.
     *  Ground truth derived from [liveModes]; [liveModeState] mirrors
     *  it for observers. Reading this between [setLiveDisplays]'s map
     *  mutation and its LiveData write is consistent because both
     *  happen on the main thread inside the mutator with no
     *  intervening yield points. */
    val isLive: Boolean get() = liveModes.isNotEmpty()

    /** True iff auto-translate is running on [displayId]. */
    internal fun isLiveOn(displayId: Int): Boolean = liveModes.containsKey(displayId)

    /**
     * Per-display live-mode instances. All entries share the same
     * [Prefs.overlayMode] — multi-display doesn't expose per-display mode
     * selection in the UI (per-display instances are an implementation
     * detail for state isolation, since each display owns its own
     * cachedBoxes / cleanRef state).
     *
     * **Mutated EXCLUSIVELY by [setLiveDisplays].** Direct writes from
     * anywhere else risk breaking the `liveModes ↔ screenshotManager.loops
     * ↔ onGameInputs ↔ touchSentinels` invariant that previously had to be
     * maintained by convention across multiple call sites; the visibility
     * narrowing here is what enforces "one mutator" at compile time.
     */
    private val liveModes: MutableMap<Int, LiveMode> = mutableMapOf()

    private val oneShotManager = OneShotManager(this)
    /** Guard for [stopCaptureSession] so a double stop (button + notification
     *  + tile at once) runs the teardown once. */
    private var sessionStopping = false

    val hasActiveCaptureSession: Boolean
        get() = isLive || isLiveStartPending || mediaProjectionActivated || isCapturing

    private val _sessionState = MutableStateFlow(SessionState.STOPPED)

    /** Única fuente de verdad para la interfaz, la notificación y el mosaico. */
    val sessionState: StateFlow<SessionState> = _sessionState.asStateFlow()

    enum class SessionState { STOPPED, STARTING, READY, CAPTURING, LIVE }

    private fun publishSessionState() {
        val next = when {
            isLive -> SessionState.LIVE
            isLiveStartPending -> SessionState.STARTING
            isCapturing -> SessionState.CAPTURING
            mediaProjectionActivated -> SessionState.READY
            else -> SessionState.STOPPED
        }
        if (_sessionState.value == next) return
        _sessionState.value = next
        PlayTranslateTileService.TileSync.refresh(this)
    }

    val isCapturing: Boolean get() = isLive || oneShotManager.hasActive()

    // ── MediaProjection backend state ─────────────────────────────────────
    //
    // Lazily created; untouched until the MediaProjection backend is the
    // active one. MediaProjectionCaptureBackend forwards to these, just as
    // the accessibility backend forwards to the accessibility service.

    private val mediaProjectionControllerLazy = lazy {
        MediaProjectionController(this).also { controller ->
            controller.addTeardownListener { mainHandler.post { updateForegroundState() } }
        }
    }
    internal val mediaProjectionController: MediaProjectionController
        by mediaProjectionControllerLazy

    internal val mediaProjectionControllerIfInitialized: MediaProjectionController?
        get() = if (mediaProjectionControllerLazy.isInitialized()) mediaProjectionController else null

    /** Hay permiso de captura vigente: el sistema puede entregarnos la pantalla. */
    internal val mediaProjectionActivated: Boolean
        get() = mediaProjectionControllerIfInitialized?.hasConsent == true
    internal var mediaProjectionActivated = false

    /** One-shot clean-capture source backed by [mediaProjectionController].
     *  Stored as an explicit [Lazy] so [onDestroy] can gate teardown on
     *  whether the source was ever touched (via [Lazy.isInitialized]) without
     *  force-initializing it through the property access itself. */
    private val mediaProjectionCaptureSourceLazy = lazy {
        MediaProjectionCaptureSource(mediaProjectionController)
    }
    internal val mediaProjectionCaptureSource: MediaProjectionCaptureSource
        by mediaProjectionCaptureSourceLazy

    /** Shared recording backend for Text History + LLM context (both prefs
     *  default off; the recorder no-ops per call while they stay off). Same
     *  explicit-[Lazy] idiom; taps init it on first commit, the session
     *  hooks and the context provider never force-init just to observe. */
    private val translationLogRecorderLazy = lazy {
        com.yumikata.app.translationlog.TranslationLogRecorder(applicationContext)
    }
    internal val translationLogRecorder: com.yumikata.app.translationlog.TranslationLogRecorder
        by translationLogRecorderLazy

    internal val translationLogRecorderIfInitialized: com.yumikata.app.translationlog.TranslationLogRecorder?
        get() = if (translationLogRecorderLazy.isInitialized()) translationLogRecorder else null

    /** Overlay-window host for MediaProjection mode (TYPE_APPLICATION_OVERLAY). */
    internal val mediaProjectionOverlayHost by lazy {
        OverlayHost(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
    }

    /** Game-screen overlay UI for MediaProjection mode. Its floating controls
     *  stay hidden until the user activates the backend (Turn On / QS tile) —
     *  see [OverlayUiController]'s canShowControls gate, which reads
     *  [mediaProjectionActivated] rather than consent so the controls survive
     *  a projection revoke. Stored as an explicit
     *  [Lazy] so [onDestroy] can gate teardown on whether the overlay UI was
     *  ever touched (via [Lazy.isInitialized]) — accessibility-only sessions
     *  never realize it and never need its teardown. */
    private val mediaProjectionOverlayUiLazy = lazy {
        OverlayUiController(this, mediaProjectionOverlayHost).also { it.attach() }
    }
    internal val mediaProjectionOverlayUi: OverlayUiController
        by mediaProjectionOverlayUiLazy

    /** Last-seen rotation per capture display — the display listener's
     *  rotation discriminator ([DisplayManager.DisplayListener.onDisplayChanged]
     *  fires for state, refresh-rate, and hot-plug reasons too; only a
     *  change in the reported rotation means the geometry flipped). Seeded
     *  at mode install in [setLiveDisplays] — a lazy seed inside the
     *  callback would record the already-rotated value on the first report
     *  and miss the session's first rotation. Entries leave with their
     *  modes; main-thread confined like [liveModes]. */
    private val lastDisplayRotation = mutableMapOf<Int, Int>()

    /**
     * Listens for capture displays going away (external monitor unplugged,
     * virtual display destroyed) or transitioning to STATE_OFF (foldable
     * folded with the inactive panel selected). Per-display modes pause +
     * resume rather than tearing down all of live mode unless the entire
     * selection has gone offline. Also detects rotation (via
     * [lastDisplayRotation]) and gives the display's live mode its
     * settle-and-rebuild pass ([LiveMode.onDisplayRotated]).
     */
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            // Restore a previously-pruned display from the user's persisted
            // selection. onDisplayRemoved subtracts the unplugged id from
            // [gameDisplayIds]; without this, a re-plugged display stayed
            // permanently excluded from reconciliation until something else
            // forced configureSaved to run again. Gated on isLive so a
            // force-stop (all displays disconnected → stopLive) doesn't
            // auto-restart on reconnect — that path still requires an
            // explicit user start.
            if (!isLive) return
            val persisted = Prefs(this@CaptureService).captureDisplayIds
            if (displayId !in persisted) return
            if (displayId !in gameDisplayIds) {
                gameDisplayIds = gameDisplayIds + displayId
            }
            reconcileLiveModes("displayAdded($displayId)")
        }
        override fun onDisplayChanged(displayId: Int) {
            // A selected display, or one a live mode runs on: the two differ
            // when the selection names nothing connected and the shim put
            // live mode on the fallback display ([CaptureBackend.fallbackDisplay]),
            // which [gameDisplayIds], the raw selection, never names. Gated on
            // the selection alone until 2026-10-14, so a rotation of the
            // fallback display reached neither the mode's rotation pass nor
            // the reconcile, and its overlays came down only when the next
            // capture tripped the dims guard (Codex adversarial review).
            if (displayId !in gameDisplayIds && displayId !in liveModes) return
            val display = getSystemService(DisplayManager::class.java)
                ?.getDisplay(displayId)
            val st = display?.state
            Log.d(TAG, "displayListener.onDisplayChanged($displayId) state=$st")
            // Rotation: hide the mode's overlays NOW and re-look after the
            // settle window, instead of waiting for a post-rotation capture
            // to trip the reactive dims guard (stale boxes float through
            // the whole animation) or OCR-ing a mid-rotation frame. A
            // second flip before the settle expired lands here again and
            // simply restarts the wait.
            val rotation = display?.rotation
            if (rotation != null) {
                val prev = lastDisplayRotation.put(displayId, rotation)
                if (prev != null && prev != rotation) {
                    Log.i(TAG, "Display $displayId rotated ($prev → $rotation)")
                    liveModes[displayId]?.onDisplayRotated()
                }
            }
            reconcileLiveModes("displayChanged($displayId state=$st)")
        }
        override fun onDisplayRemoved(displayId: Int) {
            if (!isLive) return
            if (displayId !in gameDisplayIds) return
            // Drop the disconnected display from the active set first so the
            // setLiveDisplays() / stopLive() that follow see the pruned state.
            val pruned = gameDisplayIds - displayId
            gameDisplayIds = pruned
            val backend = CaptureBackendResolver.active()
            val remainder = liveSelectionAfterUnplug(this@CaptureService, backend, pruned)
            if (remainder == null) {
                Log.w(TAG, "No capturable display left in the selection ($pruned), stopping live mode")
                // stopLive() runs the full teardown (tearDownAllLiveModes,
                // setDegraded, belt-and-suspenders cleanup). Toast fires
                // AFTER the teardown so the user-visible message lines up
                // with the actual stopped state.
                stopCaptureSession("display_disconnected")
                Toast.makeText(this@CaptureService, R.string.stopped_display_disconnected, Toast.LENGTH_LONG).show()
                return
            }
            if (displayId == lastInteractedDisplayId) {
                // The display the user was focused on went away — pick
                // a still-connected one as the new primary so the in-app
                // panel UI and hotkey routing keep working.
                val next = remainder.first { backend.canCapture(this@CaptureService, it) }
                Log.w(TAG, "Primary capture display $displayId disconnected; switching primary to $next")
                lastInteractedDisplayId = next
            }
            // Unfiltered, like the other reconcile callers: setLiveDisplays
            // applies the shim and the skip in the right order.
            setLiveDisplays(remainder)
        }
    }

    fun startLive() {
        val backend = CaptureBackendResolver.active()
        if (!backend.supportsLiveMode) {
            val msg = getString(R.string.error_live_mode_unsupported_backend)
            emitError(msg)
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            return
        }

        liveFeedback?.dispose()
        dismissSlowOcrPrompt()
        liveFeedback = LiveSessionFeedback(
            serviceScope, mediaProjectionController, sourceLang = { Prefs(this@CaptureService).sourceLangId },
            onSlowPass = { slowDisplayId -> maybeShowSlowOcrPrompt(slowDisplayId) },
        )

        val wantMpStreamConsent = backend.requiresAccessibilityService &&
            desiredFlavor() == OverlayFlavor.TRANSLATION &&
            !mediaProjectionController.hasConsent
        val needsStreamKind = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            mediaProjectionController.hasConsent &&
            mediaProjectionController.streamKind == StreamKind.UNKNOWN
        pendingLiveStart?.cancel()
        pendingLiveStart = null
        if (backend.canCaptureWithoutPrompting && !wantMpStreamConsent && !needsStreamKind) {
            liveFeedback?.armChipGrace()
            beginLiveCapture()
        } else {
            pendingLiveStart = serviceScope.launch {
                if (wantMpStreamConsent) {
                    MediaProjectionCaptureBackend.ensureCaptureReady()
                } else if (!backend.ensureCaptureReady()) {
                    emitError(getString(R.string.error_screen_capture_denied))
                    liveFeedback?.dispose()
                    liveFeedback = null
                    return@launch
                }
                ensureActive()
                if (mediaProjectionController.hasConsent) {
                    val willProbe =
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                            mediaProjectionController.streamKind == StreamKind.UNKNOWN
                    if (willProbe) liveFeedback?.showProbeChip()
                    val kind = mediaProjectionController.resolveStreamKind(
                        liveFeedback?.probeSurface
                    )
                    liveFeedback?.onVerdictSettled()
                    ensureActive()
                    if (kind == StreamKind.UNKNOWN && mediaProjectionController.hasConsent) {
                        val asksUser = !backend.requiresAccessibilityService
                        if (asksUser) liveFeedback?.setChipVisible(false)
                        if (!settleUnknownStreamKind(backend)) {
                            liveFeedback?.dispose()
                            liveFeedback = null
                            return@launch
                        }
                        if (asksUser) liveFeedback?.setChipVisible(true)
                    }
                    ensureActive()
                }
                liveFeedback?.armChipGrace()
                beginLiveCapture()
            }
        }
    }

    /** The startLive currently suspended in its capture-consent await, if
     *  any. Cancelled by [stopLive] and by a superseding [startLive] — a
     *  stop must never be undone by a stale start resuming. Main-thread
     *  confined like the rest of the live-mode mutators. */
    private var pendingLiveStart: Job? = null

    /** A [startLive] is still suspended (the consent dialog, the stream
     *  probe): [isLive] is false, yet the session will begin unless
     *  [stopLive] cancels it. */
    val isLiveStartPending: Boolean get() = pendingLiveStart?.isActive == true

    /** This start's feedback session — warm-up, chip, gate, busy tracking
     *  ([LiveSessionFeedback]). Created by [startLive], disposed by
     *  [stopLive], explicit start-aborts, and the next start. Main-confined
     *  like the rest of the live-mode mutators. */
    private var liveFeedback: LiveSessionFeedback? = null

    /** The pre-first-cycle gate, delegated to the session — joins the
     *  engine warm-up so cycle 1 never pays the lazy model load mid-pass
     *  ([LiveSessionFeedback.awaitFirstCycleClear]). Called by the modes'
     *  [LiveCycleEngine.firstCycleGate] and FuriganaMode's gated startLoop;
     *  runs in the CALLER's scope, so a mode stop cancels it like any
     *  parked cycle. No session → nothing to wait for. */
    internal suspend fun awaitFirstCycleClear() {
        liveFeedback?.awaitFirstCycleClear()
    }

    /** Bracket a live frame grab with the one-time startup-card blink —
     *  see [LiveSessionFeedback.blinkCardForFirstGrab]. Structured so a
     *  null session runs [grab] exactly once (an elvis on the result would
     *  double-grab whenever T is nullable and the grab returns null). */
    internal suspend fun <T> withFirstGrabCardBlink(
        displayId: Int,
        source: com.yumikata.app.capture.LiveCaptureSource?,
        grab: suspend () -> T,
    ): T {
        val feedback = liveFeedback ?: return grab()
        return feedback.blinkCardForFirstGrab(displayId, source, grab)
    }

    // ── Fast-path alert ──────────────────────────────────────────────────

    // ── Slow-OCR rescue prompt ───────────────────────────────────────────

    /** The rescue alert currently on screen, if any. Dismissed on session
     *  boundaries (stopLive, a superseding start): the offer belongs to the
     *  session whose slow pass earned it, and a programmatic dismiss does
     *  NOT record an answer — the next slow session may offer again. */
    private var slowOcrAlert: com.yumikata.app.ui.OverlayAlert? = null

    private fun dismissSlowOcrPrompt() {
        slowOcrAlert?.dismiss()
        slowOcrAlert = null
    }

    /**
     * A live OCR pass has been in flight past the slow threshold
     * ([LiveSessionFeedback.OCR_SLOW_PROMPT_MS]) — offer the one-tap switch
     * to the rescue engine ([OcrModelManager.slowOcrRescue]: the ML Kit
     * floor where one exists, the Paddle FAST tier for no-floor languages
     * like RU/AR/TH), at most once per language ever (either answer is
     * remembered; the OCR picker in Settings is the standing
     * change-your-mind path). Fires MID-pass, while the user is staring at
     * the wait — the moment the offer explains itself — and renders on
     * [slowDisplayId], the display whose capture is grinding (an alert on
     * a screen the user isn't watching would pause everything behind their
     * back; review finding). Gated out when: nothing faster exists (the
     * rescue engine is already what's selected — the slowness IS the fast
     * option), or an alert is already up. The startup card yields while
     * the alert shows and returns if the user keeps their engine.
     * [livePaused] engages only once the alert PROVABLY attached
     * ([OverlayAlert.isShowing]) — a failed window add must never freeze
     * cycles under an alert nobody can see.
     */
    private fun maybeShowSlowOcrPrompt(slowDisplayId: Int) {
        if (!isLive || slowOcrAlert != null) return
        val prefs = Prefs(this)
        val id = prefs.sourceLangId
        if (prefs.slowOcrPromptAnswered(id)) return
        val selected = OcrModelManager.selectedBackend(this, id) ?: return
        val rescue = OcrModelManager.slowOcrRescue(
            available = OcrModelManager.availableBackends(this, id),
            selected = selected,
            mlKitFloor = SourceLanguageProfiles[id].mlKitFloor,
        ) ?: return

        val host = CaptureBackendResolver.active().overlayHost ?: return
        val dm = getSystemService(DisplayManager::class.java) ?: return
        // The slow pass's display, falling back to the default if it
        // disconnected between the timer firing and now.
        val display = dm.getDisplay(slowDisplayId)
            ?: dm.getDisplay(Display.DEFAULT_DISPLAY) ?: return
        val displayCtx = createDisplayContext(display)
        val wm = OwnWindows.manager(displayCtx) ?: return
        val themed = overlayThemedContext(displayCtx)

        liveFeedback?.setChipVisible(false)
        val alert = com.yumikata.app.ui.OverlayAlert
            .Builder(themed, host, wm, display.displayId)
            .setTitle(getString(R.string.slow_ocr_prompt_title))
            // The settings path is fed from the LIVE section labels, so the
            // breadcrumb follows any rename or re-translation of those
            // screens automatically.
            .setMessage(
                getString(
                    R.string.slow_ocr_prompt_message,
                    getString(R.string.settings_title),
                    getString(R.string.settings_cell_capture_overlay),
                    getString(R.string.settings_header_ocr),
                )
            )
            .addButton(
                getString(R.string.slow_ocr_prompt_switch),
                themed.themeColor(R.attr.ptAccent),
            ) {
                slowOcrAlert = null
                prefs.setSlowOcrPromptAnswered(id)
                prefs.setOcrBackendToken(id, rescue.selectionToken)
                DetectionLog.log("slow-OCR prompt: ${id.code} switched to ${rescue.selectionToken}")
                liveFeedback?.setChipVisible(true)
                // Cancel the still-running slow pass and re-run promptly on
                // the floor engine (the registry resolves per pass).
                refreshLiveOverlay()
            }
            .addCancelButton(getString(R.string.slow_ocr_prompt_keep)) { reason ->
                slowOcrAlert = null
                // Only an explicit user dismissal (button, scrim, back) is
                // a decision; anything else may offer again next session.
                if (reason == com.yumikata.app.ui.DismissReason.USER) {
                    prefs.setSlowOcrPromptAnswered(id)
                }
                liveFeedback?.setChipVisible(true)
                // The alert paused cycles ([livePaused]); kick everything
                // back to life the same way hold-release does.
                refreshLiveOverlay()
            }
            .showAsOverlay()
        if (!alert.isShowing) {
            // Window add failed — no alert on any screen, so nothing may
            // pause. The once-per-session latch already fired; this session
            // just goes unrescued rather than frozen.
            DetectionLog.log("slow-OCR prompt failed to attach (display ${display.displayId})")
            liveFeedback?.setChipVisible(true)
            return
        }
        DetectionLog.log(
            "slow-OCR prompt shown for ${id.code} on display ${display.displayId} " +
                "(selected=${selected.selectionToken})"
        )
        slowOcrAlert = alert
    }

    /**
     * The stream kind could not be MEASURED for a session holding MP
     * consent — settle it terminally, so live mode never runs on a guess
     * (2026-07-10 decision, replacing the run-on-UNKNOWN handling whose
     * pinhole-on-task-stream cell flapped deterministically):
     *
     *  - **Accessibility backend**: the MP stream was only borrowed for
     *    delivery-gated capture; with its semantics unmeasured the borrow is
     *    unsafe, and a structurally correct alternative exists. Drop the
     *    grant (full teardown — the next start re-prompts, matching the
     *    no-remembered-decline consent design) and proceed on accessibility
     *    capture: [CaptureBackendResolver.liveCaptureSourceFor] falls back
     *    via !hasConsent, and the pinhole tier gets the whole-display
     *    screenshots it was built for. Silent by design — the user gets a
     *    fully working session; a dialog would be noise.
     *  - **MediaProjection-only backend**: the stream is the session's ONLY
     *    pixel source, so ask the user which scope they picked
     *    ([askStreamKindChoice] — they know; there is no API). Cancel — or
     *    an answer arriving after the consent died
     *    ([MediaProjectionController.assertStreamKind] discards it) — means
     *    no live session this start: tear the grant down so nothing
     *    half-exists, and the next start re-prompts from the system dialog,
     *    where the user can choose again knowing we may ask.
     *
     * Returns true when live mode should proceed, false to abandon this
     * start (the grant is already torn down; callers just return). Runs
     * inside [pendingLiveStart], so stopLive / a superseding start cancels
     * the dialog await like any other suspension in the start path.
     */
    private suspend fun settleUnknownStreamKind(
        backend: com.yumikata.app.capture.CaptureBackend,
    ): Boolean {
        if (backend.requiresAccessibilityService) {
            DetectionLog.log(
                "MP stream kind unresolved — dropping grant; live capture falls back to accessibility"
            )
            mediaProjectionController.destroy()
            return true
        }
        val answer = askStreamKindChoice()
        val settled = answer?.let { mediaProjectionController.assertStreamKind(it) }
            ?: StreamKind.UNKNOWN
        if (settled == StreamKind.UNKNOWN) {
            DetectionLog.log("MP stream kind prompt cancelled — live start abandoned")
            mediaProjectionController.destroy()
            return false
        }
        return true
    }

    /**
     * The stream-kind question, asked ON SCREEN — the terminal fallback for
     * an MP-only session the probe could not classify (see
     * [settleUnknownStreamKind]). Suspends until the user answers; null =
     * cancelled (button, scrim tap, or back). Cancelling the calling job
     * dismisses the alert, so a stop/supersede mid-dialog leaves no orphan
     * window behind.
     */
    private suspend fun askStreamKindChoice(): StreamKind? {
        val host = CaptureBackendResolver.active().overlayHost ?: return null
        val display = getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        val displayCtx = createDisplayContext(display)
        val wm = OwnWindows.manager(displayCtx) ?: return null
        val themed = overlayThemedContext(displayCtx)
        return suspendCancellableCoroutine { cont ->
            fun answer(kind: StreamKind?) {
                if (cont.isActive) cont.resume(kind)
            }
            val alert = com.yumikata.app.ui.OverlayAlert
                .Builder(themed, host, wm, Display.DEFAULT_DISPLAY)
                .setTitle(getString(R.string.stream_kind_prompt_title))
                .setMessage(getString(R.string.stream_kind_prompt_message))
                .addButton(
                    getString(R.string.stream_kind_share_one_app),
                    themed.themeColor(R.attr.ptAccent),
                ) { answer(StreamKind.CLEAN) }
                .addButton(
                    getString(R.string.stream_kind_share_entire_screen),
                    themed.themeColor(R.attr.ptAccent),
                ) { answer(StreamKind.CONTAMINATED) }
                .addCancelButton(getString(R.string.btn_cancel)) { answer(null) }
                .showAsOverlay()
            cont.invokeOnCancellation {
                Handler(Looper.getMainLooper()).post { alert.dismiss() }
            }
        }
    }

    /**
     * The post-consent tail of [startLive]: compute the target display set
     * and hand off to [setLiveDisplays]. Split out so [startLive] can await
     * [CaptureBackend.ensureCaptureReady] first — on the MediaProjection
     * backend the consent dialog must fully resolve before any live-mode
     * window (and its touch sentinel) is built. Main thread only.
     */
    private fun beginLiveCapture() {
        // Reset the panel to Searching so the activity sees an
        // immediate transition into live mode (rather than a stale
        // result lingering until the first cycle lands).
        _panelState.value = PanelState.Searching
        livePanelRecord.clear()
        panelEmissions.clear()

        val prefs = Prefs(this)
        val activeIds = gameDisplayIds.ifEmpty { setOf(primaryGameDisplayId()) }
        Log.d(TAG, "startLive: activeIds=$activeIds prefs.overlayMode=${prefs.overlayMode}")
        translationLogRecorderIfInitialized?.onLiveStarted()
        // setLiveDisplays handles capturableTargets + shouldSkipDisplay
        // resolution centrally — every caller (start, reconcile, multi-
        // window, the display listener) gets the same shim.
        setLiveDisplays(activeIds)
    }

    /** Mostrar solo en la pantalla inferior es una elección del usuario;
     *  lo normal es dibujar sobre el juego. */
    private fun desiredFlavor(): OverlayFlavor =
        if (Prefs.shouldUseInAppOnlyMode(this)) OverlayFlavor.IN_APP_ONLY else OverlayFlavor.TRANSLATION

    /** Con un flujo limpio (sin nuestras ventanas) se puede comparar la
     *  pantalla directamente; si el flujo las incluye hace falta el modo de
     *  agujeros, que detecta cambios a través de los propios recuadros. */
    private fun desiredModeClass(flavor: OverlayFlavor, displayId: Int): Class<out LiveMode> {
        val clean = displayId == Display.DEFAULT_DISPLAY &&
            mediaProjectionController.streamKind == StreamKind.CLEAN
        return if (flavor == OverlayFlavor.IN_APP_ONLY || clean) ReconcilerLiveMode::class.java
        else PinholeOverlayMode::class.java
    }

    /** The stream-kind verdict CHANGED under running live modes — reset by
     *  consent teardown (a mode's cycle-start guard calls this and must
     *  return immediately after: its scope is cancelled here), or measured
     *  mid-session by a one-shot's resolve. (Live sessions no longer RUN on
     *  UNKNOWN — [settleUnknownStreamKind] — so the mid-session upgrade is
     *  a defensive net, not a steady-state path.) Re-enter the standard
     *  mutator with the current display set — its class-mismatch diff
     *  rebuilds whichever tier [desiredModeClass] now selects. No-op with
     *  no live modes (the startLive resolve path). */
    internal fun onStreamKindChanged() {
        if (liveModes.isEmpty()) return
        setLiveDisplays(liveModes.keys.toSet())
    }

    /**
     * The single mutator for [liveModes] and its derived state. Every
     * structural change to "what's running" — start, stop, reconcile,
     * multi-window swap, region change, hot-plug — flows through here.
     *
     * Diff semantics:
     *  - id in current but not in target → stop and remove.
     *  - id in both, but the running instance's flavor doesn't match
     *    [desiredFlavor] → stop, recreate (rebuild).
     *  - id in target but not in current → construct, add.
     *
     * IN_APP_ONLY is single-display by design — when it's the desired
     * flavor and [target] is non-empty, [target] is collapsed to its
     * first id. Callers don't need to know.
     *
     * Step ordering at the LiveData transition is deliberate (matches the
     * pre-refactor contract at the original startLive lines 787-793):
     *  1. stop removed/rebuilt modes (each owns its own loop+input+
     *     sentinel teardown via its [LiveMode.stop]),
     *  2. populate [liveModes] with new instances (DO NOT start yet),
     *  3. fire [liveModeState] / [updateForegroundState] / [syncIconState]
     *     IF the boolean transitioned, so observers reading
     *     `holdBehavior` / `isInAppOnly` see the consistent populated map
     *     and the right flavor mix synchronously,
     *  4. start the new modes,
     *  5. flash the region indicator on each newly-installed display,
     *     unless live mode is paused ([livePaused]).
     *
     * The display listener is registered on empty→non-empty and
     * unregistered on non-empty→empty (it's only useful while live).
     *
     * Returns true if any structural change happened (add/stop/rebuild).
     * [onMultiWindowChanged] uses the return to decide whether to fall
     * through to a refresh-only pass for clean-ref invalidation.
     */
    @MainThread
    private fun setLiveDisplays(target: Set<Int>): Boolean {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "setLiveDisplays must run on the main thread " +
                "(got ${Thread.currentThread().name})"
        }
        val prefs = Prefs(this)
        val flavor = desiredFlavor()

        // Resolve through the backend shim — capturable subset of [target]
        // with the backend's fallback display substituted when nothing in
        // [target] is capturable (stale-selection collapse). THEN drop
        // displays currently off / app-occluded. This is THE canonical
        // resolution: every non-stop caller (start, reconcile, multi-window,
        // the display listener after a state change) passes the selection
        // UNFILTERED and gets the same result. The order matters: the shim
        // first, so a selection whose displays are all gone collapses to the
        // fallback; the skip after, so a selected display that is merely off
        // pauses capture instead of handing it to a display that was never
        // selected. Until 2026-10-14 the reconcile callers skipped first and
        // passed the remainder, and an empty remainder resolved to the
        // fallback: harmless on MediaProjection, whose fallback is its only
        // display, but on the accessibility backend, once it gained a
        // fallback, a Thor whose chosen second screen went off would have
        // moved live capture onto the app's own screen. Stop bypasses this
        // path entirely via [tearDownAllLiveModes]; ∅ resolves to ∅ here.
        val backend = CaptureBackendResolver.active()
        val capturable = backend.capturableTargets(this, target)
            .filterNot { shouldSkipDisplay(it) }
            .toSet()
        // IN_APP_ONLY is single-display by design — collapse to the primary
        // (capturable is a Set, so first() is order-dependent; prefer the primary).
        val actualTarget = if (flavor == OverlayFlavor.IN_APP_ONLY && capturable.isNotEmpty()) {
            val primary = primaryGameDisplayId()
            setOf(if (primary in capturable) primary else capturable.first())
        } else {
            capturable
        }

        // Snapshot — diff sets are computed against an immutable copy so
        // subsequent mutation of [liveModes] can't perturb them.
        val snapshot: Map<Int, LiveMode> = liveModes.toMap()
        val toStop = snapshot.keys - actualTarget
        // Class-mismatch subsumes flavor-mismatch (each flavor maps to a
        // distinct class) and additionally catches the TRANSLATION
        // clean-vs-pinhole fork when the stream kind changes mid-session.
        // Class-mismatch no longer subsumes flavor-mismatch: ReconcilerLiveMode
        // serves multiple flavors via its presenter, so both clauses apply.
        val toRebuild = (snapshot.keys intersect actualTarget)
            .filter {
                snapshot.getValue(it).javaClass != desiredModeClass(flavor, it) ||
                    snapshot.getValue(it).flavor != flavor
            }
            .toSet()
        val toAdd = actualTarget - snapshot.keys

        val structuralChange = toStop.isNotEmpty() || toRebuild.isNotEmpty() || toAdd.isNotEmpty()
        if (!structuralChange) return false

        // Construct new instances first so a missing-prerequisite failure
        // aborts before we tear down the existing modes. The overlay flavors
        // need the accessibility service ONLY on the accessibility backend,
        // where they capture through it; under MediaProjection capture routes
        // through CaptureBackendResolver. InAppOnly never needs it.
        val a11y = PlayTranslateAccessibilityService.instance
        val needsA11y = flavor != OverlayFlavor.IN_APP_ONLY &&
            CaptureBackendResolver.active().requiresAccessibilityService &&
            (toRebuild.isNotEmpty() || toAdd.isNotEmpty())
        if (needsA11y && a11y == null) {
            Log.w(TAG, "setLiveDisplays: accessibility service not connected; cannot start $flavor. Aborting.")
            return false
        }

        val newInstances: Map<Int, LiveMode> = (toAdd + toRebuild).associateWith { id ->
            val desiredClass = desiredModeClass(flavor, id)
            when (flavor) {
                OverlayFlavor.IN_APP_ONLY ->
                    ReconcilerLiveMode(this, id, PanelPresenter(this, id))
                OverlayFlavor.TRANSLATION ->
                    if (desiredClass == ReconcilerLiveMode::class.java)
                        ReconcilerLiveMode(this, id, TranslationPresenter(this, id))
                    else PinholeOverlayMode(this, id)
            }
        }

        // 1. Stop removed AND rebuilt modes.
        for (id in toStop + toRebuild) {
            stopLiveMode(id)
            lastDisplayRotation.remove(id)
        }

        // 2. Populate map with new instances BEFORE the LiveData write.
        //    Each install also seeds the display listener's rotation
        //    baseline ([lastDisplayRotation]) so the FIRST rotation after
        //    install has something to differ from.
        val dm = getSystemService(DisplayManager::class.java)
        for ((id, mode) in newInstances) {
            liveModes[id] = mode
            dm?.getDisplay(id)?.rotation?.let { lastDisplayRotation[id] = it }
        }

        // 3. LiveData / foreground / icon state — only when the boolean flips.
        val wasLive = _liveModeState.value == true
        val willBeLive = liveModes.isNotEmpty()
        if (wasLive != willBeLive) {
            _liveModeState.value = willBeLive
            updateForegroundState()
            // isLive feeds CaptureLifecycle.isActive, and the ACTIVE_TILE QS
            // tile only re-renders on an explicit push.
            PlayTranslateTileService.TileSync.refresh(this)
            // Display listener tracks the empty↔non-empty transition only.
            if (willBeLive) {
                // Defensive double-unregister: harmless if not registered.
                dm?.unregisterDisplayListener(displayListener)
                dm?.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
            } else {
                dm?.unregisterDisplayListener(displayListener)
            }
        }

        // 4. Start newly-installed modes AFTER state observers see the populated map.
        //    Re-entry guard: updateForegroundState (called above) can call
        //    stopLive() if there's no visible surface, which routes through
        //    setLiveDisplays(emptySet()) and clears liveModes. In that case our
        //    newInstances are no longer in the map; don't start them — that
        //    would leak an untracked, running LiveMode. Identity check is fine
        //    because LiveMode subclasses don't override equals.
        // 5. The region flash marks a display starting to capture. While live
        //    mode is paused (the floating menu, a hold, the rescue alert) the
        //    modes start without capturing, and a flash would draw over
        //    whatever paused them: the menu's Overlays row rebuilds under the
        //    menu, and a swap on one display can rebuild under the other's.
        val flash = !livePaused
        for ((id, mode) in newInstances) {
            if (liveModes[id] === mode) {
                mode.start()
                if (flash) flashRegionIndicator(id)
            }
        }

        return true
    }

    /**
     * Stop every running live mode without going through [setLiveDisplays].
     * Mirrors the teardown branch of [setLiveDisplays] (stop modes, fire the
     * non-empty→empty state observers, unregister the display listener) but
     * skips the capturableTargets shim — which would substitute the
     * backend's fallback display for an empty input and keep MediaProjection
     * running on the default. That fallback is the right answer for
     * "selection filtered to nothing" at reconcile / multi-window / listener
     * call sites, and the wrong answer for "the user pressed stop."
     */
    @MainThread
    private fun tearDownAllLiveModes() {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "tearDownAllLiveModes must run on the main thread " +
                "(got ${Thread.currentThread().name})"
        }
        if (liveModes.isEmpty()) return
        val ids = liveModes.keys.toList()
        val wasLive = _liveModeState.value == true
        for (id in ids) stopLiveMode(id)
        lastDisplayRotation.clear()
        if (wasLive) {
            _liveModeState.value = false
            updateForegroundState()
            // Mirrors setLiveDisplays' flip block: isLive feeds
            // CaptureLifecycle.isActive, and the ACTIVE_TILE QS tile only
            // re-renders on an explicit push.
            PlayTranslateTileService.TileSync.refresh(this)
            getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(displayListener)
        }
    }

    /**
     * Skip OCR / capture on [displayId] when the display is powered down
     * or PlayTranslate's own MainActivity is foregrounded on it AND we
     * have other displays selected. Single-display setups always keep
     * capturing — the existing single-screen routing handles the
     * "app on game display" case via [Prefs.shouldUseInAppOnlyMode].
     *
     * State check uses [Display.STATE_ON] equality. Other states pause
     * to be safe; the foldable use case (STATE_OFF) and the doze states
     * are all "not actively rendered to user".
     */
    private fun shouldSkipDisplay(displayId: Int): Boolean {
        val display = getSystemService(DisplayManager::class.java)
            ?.getDisplay(displayId)
        if (display == null) {
            Log.d(TAG, "shouldSkipDisplay($displayId): null display → skip")
            return true
        }
        if (display.state != android.view.Display.STATE_ON) {
            Log.d(TAG, "shouldSkipDisplay($displayId): state=${display.state} (STATE_ON=${android.view.Display.STATE_ON}) → skip")
            return true
        }
        if (gameDisplayIds.size > 1
            && MainActivity.foregroundDisplayId == displayId) {
            // foregroundDisplayId is null whenever none of our activities
            // is resumed, so the AND with a non-null displayId already
            // gates this branch on "some PlayTranslate activity is on top
            // of this display". Includes TranslationResultActivity /
            // LanguageSetupActivity / etc., not just MainActivity — any
            // of our UI on a capture display means OCR there is wasted.
            Log.d(TAG, "shouldSkipDisplay($displayId): app foregrounded on it (size=${gameDisplayIds.size}) → skip")
            return true
        }
        return false
    }

    /**
     * Bring [liveModes] in line with [shouldSkipDisplay] across the
     * selection. Called from the display listener (display state change),
     * [MainActivity.isInForeground] / [MainActivity.foregroundDisplayId]
     * setters (foreground change), and any other point that changes the
     * skip predicate. InAppOnlyMode (single-display by design) is left
     * alone — its resume path is a full [startLive] / [stopLive] cycle.
     *
     * [reason] threads the call site for diagnostic logs.
     */
    fun reconcileLiveModes(reason: String = "?") {
        if (!isLive) {
            Log.v(TAG, "reconcileLiveModes($reason): !isLive, no-op")
            return
        }
        if (liveModes.values.any { it.flavor == OverlayFlavor.IN_APP_ONLY }) {
            Log.v(TAG, "reconcileLiveModes($reason): InAppOnly active, no-op")
            return
        }
        // The selection unfiltered: setLiveDisplays resolves it through the
        // backend shim and then skips the displays that are off or
        // app-occluded, in that order (its doc says why the order matters).
        val activeIds = gameDisplayIds.ifEmpty { setOf(primaryGameDisplayId()) }
        Log.d(TAG, "reconcileLiveModes($reason): gameDisplayIds=$gameDisplayIds liveModes=${liveModes.keys}")
        setLiveDisplays(activeIds)
    }

    /**
     * Called from MainActivity.onMultiWindowModeChanged after the multi-window
     * companion var has been updated. The viewport-level predicate
     * [Prefs.isSingleScreen] re-evaluates on every call, so UI routing fixes
     * itself automatically — but the live-mode class selection is sticky,
     * computed once at live-start time. A running Pinhole/Furigana session
     * entering split-screen with `hideGameOverlays` enabled wants
     * InAppOnlyMode instead; a running InAppOnlyMode exiting to fullscreen
     * wants an overlay mode.
     *
     * [setLiveDisplays] handles the mode-class swap automatically via its
     * flavor-mismatch detector (running flavor != [desiredFlavor] → rebuild).
     * If no structural change happens (no add/remove/rebuild), fall through
     * to a refresh() pass to clear each mode's clean-reference bitmap, which
     * would otherwise flicker through scene-change recovery on its own as
     * the viewport contents change underneath the running cycle.
     *
     * Note: the InAppOnly trigger uses [Prefs.shouldUseInAppOnlyMode], which
     * gates on `captureDisplayIds.size <= 1`. The pre-refactor implementation
     * gated on `gameDisplayIds.size == 1` instead, which differed from the
     * canonical pref check after a hot-plug (gameDisplayIds is mutated by
     * the display listener; captureDisplayIds is the persisted user
     * selection). The new behavior aligns with [MainActivity]'s UI predicate
     * so runtime and UI never disagree about whether InAppOnly should be
     * in play.
     */
    fun onMultiWindowChanged() {
        if (!isLive) return
        // Unfiltered, like reconcileLiveModes: setLiveDisplays applies the
        // shim and the skip in the right order.
        val activeIds = gameDisplayIds.ifEmpty { setOf(primaryGameDisplayId()) }
        val structuralChanged = setLiveDisplays(activeIds)
        if (!structuralChanged) {
            Log.d(TAG, "onMultiWindowChanged: no structural change, refreshing ${liveModes.size} mode(s)")
            liveModes.values.forEach { it.refresh() }
        } else {
            Log.d(TAG, "onMultiWindowChanged: structural change applied (liveModes=${liveModes.keys})")
        }
    }

    /**
     * [Prefs.hideGameOverlays] changed under a RUNNING live session — the
     * in-app result header's "Show on screen" toggle flips it mid-session.
     * Re-derive the flavor and swap the live-mode instances in place through
     * [setLiveDisplays]'s flavor-mismatch diff, exactly like the split-screen
     * transition ([onMultiWindowChanged]) does: IN_APP_ONLY ⇄ overlay modes
     * rebuild, the session keeps running. No-op when not live — the next
     * [startLive] reads the pref itself. (The Settings row instead calls
     * [stopLive] on toggle; it lives on a screen that covers the game, so
     * there's no session worth preserving through it.)
     */
    fun onHideGameOverlaysChanged() {
        if (!isLive) return
        // Unfiltered, like reconcileLiveModes: setLiveDisplays applies the
        // shim and the skip in the right order.
        val activeIds = gameDisplayIds.ifEmpty { setOf(primaryGameDisplayId()) }
        Log.d(TAG, "onHideGameOverlaysChanged: hideGameOverlays=${Prefs(this).hideGameOverlays} activeIds=$activeIds")
        setLiveDisplays(activeIds)
    }

    /** The game language [observeSourceLanguage] last saw. Main-confined. */
    private var appliedSourceLang: SourceLangId? = null

    private fun observeSourceLanguage() {
        val prefs = Prefs(this)
        serviceScope.launch {
            prefs.observe(Prefs.KEY_SOURCE_LANG).collect {
                val id = prefs.sourceLangId
                val previous = appliedSourceLang
                appliedSourceLang = id
                if (previous != null && previous != id) onSourceLanguageChanged(id)
            }
        }
    }

    /** El idioma del juego decide el motor de OCR, así que una sesión en vivo
     *  se reinicia con el nuevo, sin perder el permiso de captura. */
    private fun onSourceLanguageChanged(id: SourceLangId) {
        Log.i(TAG, "game language changed to ${id.code} (isLive=$isLive)")
        if (isLive) {
            stopLive()
            startLive()
        }
    }

    /**
     * Detiene la sesión de verdad: la captura, los trabajos y peticiones en
     * curso, los recuadros, el permiso de proyección y la notificación. Nada
     * de lo que quede en vuelo puede volver a dibujar: [stopLive] cancela los
     * modos en vivo y `oneShotManager.cancel()` invalida su generación.
     */
    fun stopCaptureSession(reason: String) {
        if (sessionStopping) return
        sessionStopping = true
        try {
            Log.i(TAG, "stopCaptureSession($reason)")
            holdActive = false
            hotkeyActive = false
            oneShotJob?.cancel()
            oneShotJob = null
            oneShotManager.cancel()
            stopLive()
            _panelState.value = PanelState.Idle
            mediaProjectionControllerIfInitialized?.destroy()
            CaptureBackendResolver.activeOverlayUi?.hideAll()
        } finally {
            sessionStopping = false
        }
        updateForegroundState()
    }

    /**
     * Pausa la traducción automática sin cerrar la sesión: conserva el
     * permiso de captura para poder reanudar sin volver a pedirlo. Lo que el
     * usuario pide con «Detener» es [stopCaptureSession].
     */
    fun stopLive() {
        pendingLiveStart?.cancel()
        pendingLiveStart = null
        liveFeedback?.dispose()
        liveFeedback = null
        dismissSlowOcrPrompt()
        tearDownAllLiveModes()
        translationLogRecorderIfInitialized?.onLiveStopped()
        setDegraded(false)
        CaptureBackendResolver.active().liveCaptureSource?.stopAllLoops()
        CaptureBackendResolver.active().stopAllInputMonitoring()
        CaptureBackendResolver.activeOverlayUi?.hideTranslationOverlay()
        updateForegroundState()
    }

    // ── Unified loop handlers ─────────────────────────────────────────────

    /** Trigger a fresh capture cycle in every active live mode (e.g. after
     *  hold-release). With per-display modes, all of them refresh together
     *  since hold pause is global. */
    fun refreshLiveOverlay() {
        // What a read returns may have changed with no pixel changing (an
        // OCR engine pick, the furigana filter, the cloud's switch or key):
        // the reads remembered as empty are asked again.
        liveNoTextMemos.values.forEach { it.forget() }
        if (!isLive) return
        Log.d(TAG, "REFRESH: refreshLiveOverlay called for ${liveModes.size} mode(s)")
        liveModes.values.forEach { it.refresh() }
    }

    /**
     * Box-tap dismiss: clear [displayId]'s translation overlay and reset its
     * live-mode detection so the next capture re-baselines from a clean frame.
     * Falls back to hiding the overlay when no live mode owns the display
     * (e.g. a one-shot translation overlay).
     */
    fun dismissLiveOverlay(displayId: Int) {
        val mode = liveModes[displayId]
        if (mode != null) {
            mode.dismiss()
        } else {
            CaptureBackendResolver.activeOverlayUi?.hideTranslationOverlayForDisplay(displayId)
        }
    }

    /** One-shot: capture, OCR, translate, show overlay (not live mode). */

    /** True while a hold gesture or modal UI is active — suppresses overlay display in live mode. */
    var holdActive = false

    val livePaused: Boolean
        get() = holdActive || slowOcrAlert != null

    /** Vista previa mientras se mantiene pulsado el atajo. Las capturas en vivo
     *  se detienen antes: un agujero sobre los recuadros de la vista previa
     *  leería nuestro propio texto. */
    private fun beginHoldPreview(displayIds: Set<Int>, panelDisplayId: Int) {
        holdActive = true
        if (isLive) {
            CaptureBackendResolver.active().liveCaptureSource?.stopAllLoops()
            CaptureBackendResolver.activeOverlayUi?.hideTranslationOverlay()
        }
        oneShotManager.run(displayIds, panelDisplayId)
    }

    /**
     * «Traducir ahora»: una sola captura, sus recuadros sobre el juego y el
     * texto en la pantalla inferior. Los recuadros se retiran solos tras
     * [Prefs.oneShotSeconds] (0 = hasta la siguiente captura o Detener).
     */
    fun translateNow() {
        if (isLive) {
            refreshLiveOverlay()
            return
        }
        oneShotJob?.cancel()
        oneShotJob = serviceScope.launch {
            if (!CaptureBackendResolver.active().ensureCaptureReady()) {
                emitError(getString(R.string.error_screen_capture_denied))
                return@launch
            }
            configureSavedIfNeeded()
            val targets = oneShotFanoutDisplayIds()
            if (targets.isEmpty()) return@launch
            _panelState.value = PanelState.Searching
            publishSessionState()
            oneShotManager.run(targets, oneShotPanelDisplayId(targets))
            oneShotManager.join()
            publishSessionState()
            val seconds = Prefs(this@CaptureService).oneShotSeconds
            if (seconds > 0) {
                delay(seconds * 1000L)
                oneShotManager.cancel()
            }
        }
    }

    private var oneShotJob: Job? = null

    /** Selected capture displays minus the ones we shouldn't capture
     *  right now. Used by the global one-shot triggers (hotkey, in-app
     *  translate button) so a hold runs on every screen the user is
     *  actually looking at game content on. Reuses [shouldSkipDisplay]
     *  so STATE_OFF (folded panel etc.) and the app-foregrounded
     *  display are both filtered out — same predicate live mode uses
     *  for reconciliation, kept identical so a one-shot can never
     *  target a display live mode wouldn't.
     *
     *  Returns empty when multi-display + every selected display is
     *  skip-eligible (e.g. PlayTranslate foregrounded on display A
     *  while display B is folded). Callers no-op rather than
     *  fall-through to capturing the foreground display, which would
     *  OCR the app's own UI and publish a garbage panel result.
     *
     *  A genuine single-display setup ([gameDisplayIds] size <= 1) always
     *  returns the target — the skip predicate's foreground branch is gated
     *  on `gameDisplayIds.size > 1`, so the only way the filter can empty
     *  there is STATE_OFF, in which case captureScreen returns null and the
     *  cycle exits cleanly, preserving "the gesture always tries to do
     *  something on a single-display setup."
     *  Iteration order follows [gameDisplayIds] insertion order.
     *
     *  Routed through [CaptureBackend.capturableTargets] — the same shim
     *  live start and icon placement use — so a stale non-default
     *  selection carried over from an accessibility session collapses to
     *  the MediaProjection backend's only capturable display (without it a
     *  fan-out one-shot would request a display MediaProjection can't
     *  mirror and silently get default-display pixels back), and a
     *  selection naming a display that no longer exists collapses to the
     *  default display on the accessibility backend too (until 2026-10-14
     *  it requested the dead display and the capture returned nothing). */
    internal fun oneShotFanoutDisplayIds(): Set<Int> {
        val all = CaptureBackendResolver.active()
            .capturableTargets(this, gameDisplayIds.ifEmpty { setOf(primaryGameDisplayId()) })
        val filtered = all.filter { !shouldSkipDisplay(it) }
        if (filtered.isNotEmpty()) return filtered.toSet()
        // Single-display exception is keyed on gameDisplayIds — the field
        // shouldSkipDisplay's foreground gate reads — NOT the collapsed `all`.
        // A stale multi-display selection that capturableTargets collapsed to
        // one fallback display is still multi-display: returning `all` here
        // would capture the foregrounded app UI instead of no-op'ing.
        if (gameDisplayIds.size <= 1) return all
        return emptySet()
    }

    /** Picks the display that drives the in-app result panel during a
     *  fan-out one-shot. Prefers [primaryGameDisplayId] when it's in the
     *  fan-out target set (preserves the user's most recent intent), else
     *  the first target. */
    internal fun oneShotPanelDisplayId(targets: Set<Int>): Int {
        val primary = primaryGameDisplayId()
        return if (primary in targets) primary
        else targets.firstOrNull() ?: primary
    }

    /**
     * Common hold-to-preview end sequence. Cancels the one-shot (which hides
     * its overlay), clears [holdActive] and the icons' spinner, and refreshes
     * the live mode so it resumes from a clean state. Safe to call in the
     * pinhole-peek case where no one-shot was launched — cancel on a null job
     * is a no-op, and the spinner was never armed there.
     *
     * The spinner clear lives here rather than in each caller so that every
     * way a hold can end — lift, cancel, hotkey release — disarms it through
     * one line. The one-shot's own terminals ([OneShotManager]) clear it too,
     * so a gesture whose lift never arrives (window destroyed mid-hold) still
     * ends up disarmed.
     */
    private fun endHoldPreview() {
        oneShotManager.cancel()
        holdActive = false
        if (isLive) {
            // Refresh every per-display mode — hold paused them all globally.
            liveModes.values.forEach { it.refresh() }
        }
    }

    // ── Hotkey hold ─────────────────────────────────────────────────────

    private var hotkeyActive = false

    fun hotkeyHoldStart() {
        if (hotkeyActive) return
        hotkeyActive = true
        configureSavedIfNeeded()
        val targets = oneShotFanoutDisplayIds()
        if (targets.isEmpty()) return
        beginHoldPreview(targets, oneShotPanelDisplayId(targets))
    }

    /** End a hotkey hold-to-preview. */
    fun hotkeyHoldEnd() {
        if (!hotkeyActive) return
        hotkeyActive = false
        DetectionLog.log("Hotkey END (live=$isLive)")
        endHoldPreview()
    }

    /**
     * Briefly flash the capture region indicator on the game display.
     * Called after a screenshot is captured so the indicator doesn't
     * appear in the screenshot.
     */
    /** "No source-language text on $displayId in $region" message — the ONE
     *  builder for it, so every producer's status carries the tappable-language
     *  sentinels [noTextStatusMessage] adds. [region] defaults to [displayId]'s
     *  active one; callers that already resolved it (the live tiers, per empty
     *  cycle) pass it in rather than re-parsing the region list. */
    internal fun noTextMessage(
        displayId: Int,
        region: RegionEntry = activeRegionForDisplay(displayId),
    ): String = noTextStatusMessage(
        this, R.string.status_no_text, Prefs(this).sourceLangId,
        region.displayName(this),
    )

    /** The status-bar height to exclude from OCR crops of a [displayId]
     *  frame that came from [frameSource] — 0 when the source's frames
     *  contain no system UI (a task-scoped single-app stream, where cropping
     *  would eat game content), else the per-display height. Null source =
     *  the full-display assumption, the safe default. The SINGLE owner of
     *  this decision: [runOcrRead] and [runFrameCycle] both route here — a manual
     *  getStatusBarHeightForDisplay in an OCR crop is a defect
     *  (review round 6 found two). */
    internal fun statusBarHeightForFrame(
        displayId: Int,
        frameIncludesSystemUi: Boolean,
    ): Int =
        if (!frameIncludesSystemUi) 0
        else getStatusBarHeightForDisplay(displayId)

    /** Flash the region indicator on [displayId] using that display's
     *  active region. Called by per-display modes after their own captures. */
    internal fun flashRegionIndicator(displayId: Int) {
        val ui = CaptureBackendResolver.activeOverlayUi ?: return
        val dm = getSystemService(DisplayManager::class.java)
        val display = dm.getDisplay(displayId) ?: return
        ui.showRegionIndicator(display, activeRegionForDisplay(displayId))
    }

    /** Run the shared OCR pipeline on a frame captured from [displayId], and
     *  return its result with who read the frame
     *  ([OverlayToolkit.OcrPipelineRead]), which a no-text read still names.
     *  Every per-display parameter (active region, status bar height, icon
     *  rect to black out) is resolved for [displayId] — the pipeline has no
     *  notion of a "primary" display. Caller still owns [raw].
     *
     *  [frameIncludesSystemUi]: whether [raw] contains system UI, snapshotted
     *  AS A VALUE by the caller the moment the frame was produced (from
     *  [com.yumikata.app.capture.CaptureSource.framesIncludeSystemUi] — the
     *  source owns the fact, but only the immutable value travels; rounds
     *  7+8). A task-scoped ("single app") frame has no status bar to crop,
     *  and cropping would eat game content instead. Callers without a source
     *  in hand keep the default — the full-display assumption, the safe
     *  direction.
     *
     *  [frameIncludesOwnOverlays]: whether [raw] can contain this app's own
     *  overlay windows — [com.yumikata.app.capture.CapturedFrame]'s stamped
     *  fact, forwarded by the caller. True → the floating icon's rect is
     *  blacked out of the OCR input (the chevron OCRs as a ‹-class glyph);
     *  false → no fill, because on an icon-free frame the fill would eat
     *  game text under the dock spot. REQUIRED, no default: neither
     *  direction is safe to assume, so every caller — present and future —
     *  must state its frame's provenance (2026-07-16 adversarial-review
     *  finding: the furigana raw path silently kept feeding icon-bearing
     *  frames after the blackout moved into one mode).
     *
     *  The read goes through the router ([FrameReaders.readerFor]) stating
     *  no device-only: the live tiers ([runLiveOcrRead]) and the
     *  press-and-hold overlay read where it routes, and a re-OCR, the one
     *  read of a capture the user's engine pick keeps on the device, runs
     *  through [runFrameCycle], not here.
     *
     *  [translate]: false asks the reader for the frame's text alone, as the
     *  furigana tier does (its readings need no translation, and the panel
     *  translates its own offers): the request names the same-language pair
     *  ([ReadRequest.sameLanguage]), for which PlayTranslate Cloud skips
     *  translation and so never spends a model call or a permit on the
     *  frame, and whatever translations the reader hands over are cancelled
     *  here, since nothing awaits them, so the result carries none.
     *
     *  The slow-OCR prompt's pass timing ([LiveSessionFeedback.beginOcrPass])
     *  starts when the device engine is about to run
     *  ([ReadRequest.beforeDeviceOcr]), whether the device reader read the
     *  frame outright or as a cloud read's fallback: the prompt rescues a
     *  session from a slow device engine (it offers a faster one), and the
     *  time a cloud attempt spent on the network, which no engine switch
     *  speeds up, never counts. The startup card's first-pass narration ends
     *  on every reader's completed pass. */
    internal suspend fun runOcrRead(
        raw: Bitmap,
        displayId: Int,
        frameIncludesSystemUi: Boolean = true,
        frameIncludesOwnOverlays: Boolean,
        translate: Boolean = true,
        noTextMemo: NoTextMemo? = null,
    ): OverlayToolkit.OcrPipelineRead {
        val prefs = Prefs(this)
        val seedWriter: ((Bitmap, OcrManager.OcrResult?) -> Unit)? =
            if (BuildConfig.DEBUG && prefs.debugSaveOcrSeed) {
                { bitmap, result -> OcrSeedWriter.writeSeed(this, bitmap, result) }
            } else null
        val srcId = prefs.sourceLangId
        val reader = FrameReaders.readerFor(srcId, deviceOnly = false)
        val frameId = frameIdFor(displayId)
        val statusBarHeight = statusBarHeightForFrame(displayId, frameIncludesSystemUi)
        // Session captured at entry: a pass that outlives a stop (native
        // inference cancels lazily) finalizes into ITS session — disposed
        // and inert — never the next one's ([LiveSessionFeedback]).
        val feedback = if (isLive) liveFeedback else null
        var passToken: LiveSessionFeedback.OcrPassToken? = null
        val request = (
            if (translate) {
                ReadRequest(srcId, screenshotWidth = raw.width, targetLang = prefs.targetLang, frameId = frameId)
            } else {
                ReadRequest.sameLanguage(srcId, screenshotWidth = raw.width, frameId = frameId)
            }
        ).copy(beforeDeviceOcr = { passToken = feedback?.beginOcrPass(displayId) })
        try {
            val read = OverlayToolkit.runOcrPipeline(
                raw,
                activeRegionForDisplay(displayId),
                statusBarHeight,
                reader,
                request,
                seedWriter = seedWriter,
                // The startup card may be inside this frame (whole-display
                // mirrors, a11y screenshots) — never OCR our own chrome.
                excludeRect = feedback?.ocrExclusionRect(displayId),
                // Same principle for the floating icon and the pills (the
                // transient one, the translation-error ones), keyed on the
                // frame's stamped fact. The rects are where that chrome is
                // NOW — right for frames OCR'd in-cycle; for a cached frame
                // re-entering OCR later they are today's positions, which
                // only drift if the user moved the icon since or a pill came
                // or went (accepted).
                blackoutRects = if (frameIncludesOwnOverlays) {
                    CaptureBackendResolver.activeOverlayUi?.ownChromeRects(displayId).orEmpty()
                } else emptyList(),
                noTextMemo = noTextMemo,
            )
            // A completed pass — a null result means "nothing to translate",
            // which is also an answer — ends the startup card's narration.
            // cardDisplayLive tells the session whether the card's display
            // is even part of this session (secondary-only captures must
            // clear the card off any display's pass). Deliberately NOT in
            // the finally: a cancelled pass answered nothing.
            feedback?.onFirstOcrComplete(
                displayId,
                cardDisplayLive = liveModes.containsKey(Display.DEFAULT_DISPLAY),
            )
            if (translate) return read
            // Text alone was asked for: nothing awaits what the reader
            // handed over (the seam's rule: whoever drops them cancels them).
            val result = read.result ?: return read
            result.translations?.cancel()
            return read.copy(result = result.copy(translations = null))
        } finally {
            passToken?.let { feedback?.endOcrPass(it) }
        }
    }

    /** The one read each cycle of a live tier makes (the furigana tier,
     *  [FuriganaMode], the reconciler tier, [ReconcilerLiveMode], and the
     *  pinhole tier, [PinholeOverlayMode]): [runOcrRead], never device-only
     *  (a stopped pod or a refused key is a cooldown the router reads,
     *  [PtCloudService]), same frame parameters, [translate] included (false
     *  for the furigana tier). Each tier warms for its first read at its
     *  start ([FrameReaders.warm]).
     *
     *  A live read whose OCR input is the one the display's last read found
     *  nothing in, byte for byte, is that answer again without a read
     *  ([liveNoTextMemos]): a session left on a screen with no text and no
     *  motion reads it once, where every cycle read it. */
    internal suspend fun runLiveOcrRead(
        raw: Bitmap,
        displayId: Int,
        frameIncludesSystemUi: Boolean = true,
        frameIncludesOwnOverlays: Boolean,
        translate: Boolean = true,
    ): OverlayToolkit.OcrPipelineRead = runOcrRead(
        raw, displayId,
        frameIncludesSystemUi = frameIncludesSystemUi,
        frameIncludesOwnOverlays = frameIncludesOwnOverlays,
        translate = translate,
        noTextMemo = liveNoTextMemos.getOrPut(displayId) { NoTextMemo() },
    )

    /** Per display, the live tiers' memory of their last read that found
     *  nothing ([NoTextMemo]), made at a display's first live read. Forgotten
     *  by [refreshLiveOverlay], the call every change to what a read returns
     *  ends in (an OCR engine pick, the furigana filter, the cloud's switch
     *  or key); dropped with its display's live mode ([stopLiveMode]). Main
     *  thread, like the reads. */
    private val liveNoTextMemos = HashMap<Int, NoTextMemo>()

    /** Stops [displayId]'s live mode and drops what belongs to it: the one
     *  way a mode leaves [liveModes]. */
    private fun stopLiveMode(displayId: Int) {
        liveModes.remove(displayId)?.stop()
        liveNoTextMemos.remove(displayId)?.let {
            Log.i(TAG, "D$displayId ${it.summary()}")
            it.forget()
        }
    }

    /**
     * Translate OCR groups and send the result to the in-app panel.
     * Returns per-group translations (for callers that also need them for overlay building).
     * Returns null if skipped (panel not visible and forceShow=false).
     *
     * [perGroup], when given, is the translation of [ocrResult]'s groups the
     * caller already made (the press-and-hold overlay translated them for its
     * boxes), and is sent as is. Translating again would go through the cache,
     * and a cache identity flip between the two calls (a cooldown expiring, a
     * backend toggled) would translate the screen a second time, possibly by
     * another backend than the overlay's. [attribution] names who read
     * [ocrResult]; null derives it from the device result itself
     * ([DeviceFrameReader.attributionOf]).
     */
    internal suspend fun translateAndSendToPanel(
        ocrResult: OcrManager.OcrResult,
        screenshotPath: String?,
        displayId: Int,
        frameIncludesSystemUi: Boolean,
        frameIncludesOwnOverlays: Boolean,
        forceShow: Boolean = false,
        /** Live steady-state dedup against [livePanelRecord]: the furigana
         *  loop OFFERS every settled frame and this makes the offers
         *  idempotent. Deliberate captures (one-shot) never dedup — the
         *  user asked, the panel refreshes. */
        liveDedup: Boolean = false,
        perGroup: List<GroupTranslation>? = null,
        attribution: ReaderAttribution? = null,
    ): List<GroupTranslation>? {
        if (!forceShow) {
            val appPanelVisible = !Prefs.isSingleScreen(this) && MainActivity.isInForeground
            if (!appPanelVisible) return null
        }
        if (liveDedup && !livePanelRecord.isNew(displayId, ocrResult.fullText, livePanelStamp())) {
            return null
        }
        // No frame here — entry time (post-OCR, pre-MT) is the closest
        // capture-boundary stamp available, and it keeps MT latency out of
        // the result's game-audio anchor.
        val capturedAtWallMs = System.currentTimeMillis()
        val groups = perGroup ?: translateGroupsSeparately(ocrResult.groups.map { it.text })
        val translated = groups.joinToString("\n\n") { it.text }
        val note = groups.mapNotNull { it.note }.firstOrNull()
        val backendDisplayName = groups.mapNotNull { it.backendDisplayName }.firstOrNull()
        val timestamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        emitResult(
            com.yumikata.app.model.TranslationResult(
                originalText       = ocrResult.fullText,
                segments           = ocrResult.segments,
                translatedText     = translated,
                timestamp          = timestamp,
                screenshotPath     = screenshotPath,
                note               = note,
                backendDisplayName = backendDisplayName,
                ocrProvenance      = ocrProvenanceFor(
                    attribution ?: DeviceFrameReader.attributionOf(ocrResult, this),
                    displayId, activeRegionForDisplay(displayId),
                    Prefs(this).sourceLangId, frameIncludesSystemUi,
                    frameIncludesOwnOverlays,
                ),
                langContext        = Prefs(this).langContext(),
                createdAtMs        = capturedAtWallMs,
                groupTexts         = ocrResult.groups.map { it.text },
            )
        )
        // COMMIT ON DELIVERY: every caller of THIS function delivers what
        // the capture display currently shows (live furigana offers,
        // one-shot holds), so both records keep mirroring the screen — a
        // hold that delivered other text makes a live tier's next
        // identical emission new again.
        livePanelRecord.committed(displayId, ocrResult.fullText, livePanelStamp())
        panelEmissions.committed(displayId, ocrResult.fullText, translated, backendDisplayName)
        return groups
    }

    /** Whether the in-app panel is on screen to receive live results —
     *  the shared gate for every live tier's panel sync. */
    internal fun appPanelVisible(): Boolean =
        !Prefs.isSingleScreen(this) && MainActivity.isInForeground

    /** What the panel currently shows, owned HERE at the delivery layer —
     *  see [LivePanelRecord] for the rules and the bug history. */
    private val livePanelRecord = LivePanelRecord()

    /** The overlay tiers' twin of [livePanelRecord]: the exact key of what
     *  [emitPanelResult] last delivered per display — see
     *  [PanelEmissionDedup]. Cleared wherever livePanelRecord is. */
    private val panelEmissions = PanelEmissionDedup()

    /** Language key for [livePanelRecord]: same text under a new
     *  source/target pair is new content. */
    private fun livePanelStamp(): String {
        val prefs = Prefs(this)
        return "${prefs.sourceLangId}>${prefs.targetLang}"
    }

    /** Cheap pre-flight for the live furigana loop: would offering [text]
     *  from [displayId] reach the panel as new content? Lets the mode skip
     *  the screenshot JPEG on quiet cycles where the offer would be dropped
     *  anyway. The authoritative checks run again inside
     *  [translateAndSendToPanel]. */
    internal fun livePanelWouldAccept(displayId: Int, text: String): Boolean =
        appPanelVisible() && livePanelRecord.isNew(displayId, text, livePanelStamp())

    /** Emit a live tier's displayed state from [displayId] to the in-app
     *  panel — the ONE emission shape shared by the pinhole tier and the
     *  reconciler presenters (build [texts] via [OverlayToolkit.panelTexts];
     *  visibility gating and ordering policy stay with the caller, where
     *  they genuinely differ). Deduped HERE against what the panel shows
     *  ([panelEmissions]): an identical delivery is dropped. [screenshotPath]
     *  is a synchronous JPEG write, invoked only past the dedup. */
    internal fun emitPanelResult(
        displayId: Int,
        texts: OverlayToolkit.PanelTexts,
        screenshotPath: () -> String?,
        ocrProvenance: OcrProvenance? = null,
        backendDisplayName: String? = null,
    ) {
        if (!panelEmissions.isNew(displayId, texts, backendDisplayName)) return
        // The JPEG write runs only past the dedup.
        val shot = screenshotPath()
        val timestamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
            .format(java.util.Date())
        emitResult(TranslationResult(
            originalText = texts.originalText,
            segments = texts.segments,
            translatedText = texts.translatedText,
            timestamp = timestamp,
            screenshotPath = shot,
            backendDisplayName = backendDisplayName,
            ocrProvenance = ocrProvenance,
            langContext = Prefs(this).langContext(),
            groupTexts = texts.unitTexts,
        ))
    }

    /** Called by a per-display LiveMode when its OCR pass finds no source-
     *  language text on [displayId]: clears that display's overlay pair
     *  and notifies the in-app panel. The panel emit is intentionally
     *  global — there's a single panel and a single result/no-text state
     *  for it. The overlay teardown is per-display so a no-text outcome
     *  on display B doesn't take display A's still-valid overlay with it.
     *  [attribution] names who looked, forwarded to [emitLiveNoText]: the
     *  reconciler or pinhole tier's reading's; null (the furigana tier) is
     *  the device engine. */
    internal fun handleNoTextDetected(displayId: Int, attribution: ReaderAttribution? = null) {
        CaptureBackendResolver.activeOverlayUi?.hideTranslationOverlayForDisplay(displayId)
        emitLiveNoText(displayId, attribution)
    }

    /** Remove specific overlay boxes without rebuilding the entire view.
     *  [displayId] defaults to [primaryGameDisplayId] for legacy callers. */
    internal fun removeOverlayBoxes(
        toRemove: List<TextBox>,
        displayId: Int = primaryGameDisplayId(),
    ) {
        CaptureBackendResolver.activeOverlayUi?.removeOverlayBoxes(toRemove, displayId)
    }

    /**
     * Show a live translation overlay on [displayId] (defaults to
     * [primaryGameDisplayId] for legacy single-display callers; per-display
     * modes pass their own displayId).
     */
    internal fun showLiveOverlay(
        boxes: List<TextBox>,
        cropLeft: Int, cropTop: Int,
        screenshotW: Int, screenshotH: Int,
        force: Boolean = false,
        pinholeMode: Boolean = false,
        oneShot: Boolean = false,
        displayId: Int = primaryGameDisplayId(),
        authoritativeBounds: Boolean = false,
        /** Where the minimum text size may grow the boxes (see [GrowthLimits]). */
        growthLimits: GrowthLimits = GrowthLimits.NONE,
    ) {
        // livePaused, not just holdActive: no live overlay may render under
        // the rescue alert either — the backstop that keeps ANY live mode,
        // present or future, from painting beneath the modal. force remains
        // the deliberate escape hatch (hold-preview's own render).
        if (!force && livePaused) { Log.w(TAG, "showLiveOverlay BLOCKED: livePaused=true"); return }
        val ui = CaptureBackendResolver.activeOverlayUi
        if (ui == null) { Log.w(TAG, "showLiveOverlay BLOCKED: overlayUi=null"); return }
        val dm = getSystemService(DisplayManager::class.java)
        val display = dm.getDisplay(displayId)
        if (display == null) { Log.w(TAG, "showLiveOverlay BLOCKED: display=null for id=$displayId"); return }
        Log.d(TAG, "showLiveOverlay: ${boxes.size} boxes, crop=($cropLeft,$cropTop), screen=${screenshotW}x$screenshotH on display $displayId")
        ui.showTranslationOverlay(
            display, boxes, cropLeft, cropTop, screenshotW, screenshotH,
            pinholeMode, oneShot,
            renderConfig = OverlayRenderConfig.from(Prefs(this)),
            authoritativeBounds = authoritativeBounds,
            growthLimits = growthLimits,
        )
    }

    /** Persist [raw] to the screenshot cache via the active capture backend:
     *  one file per display, which this write replaces. Whoever still shows
     *  a result of an earlier capture of that display is told
     *  ([OverlayUiController.onCaptureImageSaved]), on the main thread.
     *  [byCaptureJob] says the writer is the service's one capture job (a
     *  capture or a re-read, [runFrameCycle]); a hold-to-preview and an
     *  auto-translate cycle run beside that job and are not it. */
    internal fun captureSaveToCache(raw: Bitmap, displayId: Int, byCaptureJob: Boolean = false): String? =
        CaptureBackendResolver.active().captureSource?.saveToCache(raw, displayId)?.also {
            val tell = { CaptureBackendResolver.activeOverlayUi?.onCaptureImageSaved(displayId, byCaptureJob) }
            if (Looper.myLooper() == Looper.getMainLooper()) tell() else mainHandler.post { tell() }
        }

    /** Provenance for a panel-emitted live result — the panel presenter's
     *  path to the re-OCR gear (region + source language resolved the same
     *  way the one-shot pipeline resolves them). [attribution] is who read
     *  the frame: the reconciler or pinhole tier's reading's, or one derived
     *  from a device result ([DeviceFrameReader.attributionOf]); null gives a
     *  null provenance, as [ocrProvenanceFor] does. */
    internal fun panelOcrProvenance(
        attribution: ReaderAttribution?,
        displayId: Int,
        frameIncludesSystemUi: Boolean,
        frameIncludesOwnOverlays: Boolean,
    ): OcrProvenance? = ocrProvenanceFor(
        attribution,
        displayId, activeRegionForDisplay(displayId),
        Prefs(this).sourceLangId, frameIncludesSystemUi, frameIncludesOwnOverlays,
    )

    /** Build the [OcrProvenance] of a read, the one place every result's and
     *  every no-text state's provenance is made. [attribution] is who read
     *  the frame (a [com.yumikata.app.ocr.FrameReading]'s, or derived from a
     *  device result by [DeviceFrameReader]); null means no engine identity
     *  (the empty engine, or no OCR backend available for a no-text look),
     *  and the provenance is then null too, which suppresses the source OCR
     *  row and re-OCR. [sourceLangId] is the EXACT source language (variant
     *  included) the caller snapshotted at capture time — passed in, NOT
     *  derived from the OCR code, because OCR is variant-agnostic (ZH and
     *  ZH_HANT both OCR as "zh"), so reconstructing from the code would
     *  collapse Traditional → Simplified and break the picker's backend key +
     *  `sourceIsTraditional` on re-OCR. [displayId] + [region] re-crop the
     *  identical rectangle on a re-OCR. */
    private fun ocrProvenanceFor(
        attribution: ReaderAttribution?,
        displayId: Int,
        region: RegionEntry,
        sourceLangId: SourceLangId,
        // The captured frame's stamped facts, when the caller has the frame
        // in hand — they persist with the result so a re-OCR re-crops the
        // same pixels and re-blacks our own chrome out of raw frames. Null
        // (panel-emit paths without a frame, and the live tiers' no-text
        // state, which pins no screenshot) reads as legacy — full-display,
        // clean — downstream.
        frameIncludesSystemUi: Boolean? = null,
        frameIncludesOwnOverlays: Boolean? = null,
        frameGeometry: DisplayGeometry? = null,
    ): OcrProvenance? {
        attribution ?: return null
        return OcrProvenance(
            attribution.label, attribution.token, displayId, sourceLangId, region,
            frameIncludesSystemUi = frameIncludesSystemUi,
            frameIncludesOwnOverlays = frameIncludesOwnOverlays,
            frameGeometry = frameGeometry,
        )
    }

    companion object {

        /**
         * What a live session keeps capturing after a display unplugged:
         * [pruned] is the selection without that display. The remainder
         * itself, unfiltered, for [setLiveDisplays] to resolve through the
         * backend shim and the skip predicate like every other caller; or
         * null when [backend] can capture nothing in it
         * ([CaptureBackend.canCapture]: on accessibility a connected,
         * non-private display; on MediaProjection the default display),
         * which ends the session the way an empty remainder always did
         * (stop, and the toast). The decision is made BEFORE the shim's
         * fallback, which is right at a start (the user asked for live mode
         * and nothing else can serve) and wrong after an unplug (the chosen
         * screen is gone, and the fallback is the app's own screen on a
         * dual-screen device). So an id the backend rejects, a dead one or
         * this app's own private projection display, must neither keep the
         * session alive on the fallback nor end it silently, which the
         * skip-then-resolve order did until 2026-10-14 (Codex review); a
         * first cut asked whether the id existed, which a private display
         * does (second Codex review).
         */
        internal fun liveSelectionAfterUnplug(context: Context, backend: CaptureBackend, pruned: Set<Int>): Set<Int>? =
            if (pruned.any { backend.canCapture(context, it) }) pruned else null

        /** Process-scoped reference for in-process callers (e.g. DragLookupController). */
        @Volatile
        var instance: CaptureService? = null
            private set

        /** A [ReadRequest.frameId] for a read of a frame from [displayId]: the
         *  display and the read's moment, which names the frame in a reader's logs
         *  without carrying anything of its content. */
        internal fun frameIdFor(displayId: Int): String = FrameReaders.frameId("d$displayId")

        const val ACTION_STOP_SESSION = "com.yumikata.app.action.STOP_SESSION"
        const val ACTION_TRANSLATE_NOW = "com.yumikata.app.action.TRANSLATE_NOW"

        /** Empty-id, full-screen region used as the initial saved/active value
         *  before [configureSaved] runs and as the defensive fallback in
         *  [activeRegion]. Centralized so the literal isn't duplicated. */
        val DEFAULT_REGION = RegionEntry("", 0f, 1f)

    }

    fun resetConfiguration() {
        // Translation backends are owned by TranslationBackendRegistry at
        // app scope and are not reset here — they survive service teardown
        // and reconfigure cycles untouched.
        gameDisplayIds = emptySet()
        overrideRegions.clear()
        hasCaptureStateConfigured = false
        _statusUpdates.tryEmit(getString(R.string.status_idle))
        // The activity flips the panel to Idle on that signal: it leaves its
        // Result state, so both delivery records clear (identical text read
        // after this must deliver again). livePanelRecord was not cleared
        // here before: a furigana-tier gap of the same shape.
        livePanelRecord.clear()
        panelEmissions.clear()
    }

    /** True iff [configureSaved] has run (display + region set). Explicitly
     *  decoupled from translator availability — translation backends are
     *  always present via [TranslationBackendRegistry], so a
     *  translation-only path (e.g. one that doesn't capture) still has
     *  to advance through display/region setup before [isConfigured]
     *  flips. */
    val isConfigured: Boolean get() = hasCaptureStateConfigured

    // ── Capture cycle ─────────────────────────────────────────────────────

    /** Synchronous cache lookup for previously translated text under the
     *  current pair ([GroupTranslator.cachedTranslation]). */
    internal fun getCachedTranslation(sourceText: String): GroupTranslation? =
        translator.cachedTranslation(sourceText)

    /** [GroupTranslator.translateGroupsSeparately] on this service's translator. */
    internal suspend fun translateGroupsSeparately(
        groupTexts: List<String>,
        sourceOverride: SourceLangId? = null,
        reader: ReaderTranslations? = null,
        onProgress: (suspend (List<GroupTranslation?>) -> Unit)? = null,
    ): List<GroupTranslation> = translator.translateGroupsSeparately(groupTexts, sourceOverride, reader, onProgress)

    /** [GroupTranslator.translationsAtOnce] on this service's translator. */
    internal fun translationsAtOnce(
        groupTexts: List<String>,
        reader: ReaderTranslations?,
        sourceOverride: SourceLangId? = null,
    ): List<GroupTranslation?> = translator.translationsAtOnce(groupTexts, reader, sourceOverride)

    /**
     * Active cooldown for the floating-icon pill while the degradation
     * kind is [DegradedWarningKind.Offline]: the soonest-ending cooldown
     * (with its typed cause) among backends usable for the CURRENT
     * language pair, or null when the degradation isn't cooldown-driven
     * (genuinely offline, or a fresh failure nothing has cooled down
     * yet). Null with no network — same ordering rule as the note above.
     */
    fun currentDegradedCooldown(): com.yumikata.app.translation.ActiveCooldown? =
        translator.currentDegradedCooldown()

    /**
     * Returns the status bar height in pixels for [displayId], or 0 if there is no
     * status bar or it cannot be determined.
     */
    internal fun getStatusBarHeightForDisplay(displayId: Int): Int {
        val dm = getSystemService(android.hardware.display.DisplayManager::class.java) ?: return 0
        val display = dm.getDisplay(displayId) ?: return 0
        return try {
            createDisplayContext(display).statusBarHeightPx()
        } catch (_: Exception) { 0 }
    }

    // ── Notification ──────────────────────────────────────────────────────

    /**
     * La notificación permanente existe exactamente mientras haya sesión. Una
     * sesión en vivo no depende de que la app esté visible: se controla desde
     * la notificación, el mosaico y los atajos. La única excepción es el modo
     * «solo pantalla inferior», que sin la app a la vista capturaría sin
     * mostrar nada.
     */
    fun updateForegroundState() {
        if (sessionStopping) return
        val panelOnly = liveModes.values.any { it.flavor == OverlayFlavor.IN_APP_ONLY }
        if (panelOnly && !MainActivity.isInForeground) {
            stopLive()
            return
        }
        if (isLive || isLiveStartPending || mediaProjectionActivated) {
            enterForeground()
        } else {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        publishSessionState()
    }

    /** Android 14 exige el tipo `mediaProjection` antes de abrir la proyección. */
    internal fun ensureMediaProjectionForegroundType() = enterForeground()

    private fun enterForeground() {
        if (Build.VERSION.SDK_INT < 34) {
            startForeground(NOTIF_ID, buildNotification())
            return
        }
        try {
            if (mediaProjectionController.hasConsent) {
                try {
                    startForeground(
                        NOTIF_ID, buildNotification(),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
                    )
                    return
                } catch (e: SecurityException) {
                    Log.w(TAG, "mediaProjection FGS type rejected: ${e.message}")
                    mediaProjectionController.invalidateConsent()
                }
            }
            startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } catch (e: IllegalStateException) {
            // Arranque en segundo plano no permitido (atajo con el juego delante):
            // con el servicio de accesibilidad activo la captura funciona igual.
            Log.w(TAG, "foreground promotion refused", e)
        }
    }

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_STOP_SESSION -> stopCaptureSession("notification")
                ACTION_TRANSLATE_NOW -> translateNow()
                Intent.ACTION_SCREEN_OFF -> stopCaptureSession("screen_off")
            }
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply { setShowBadge(false) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        fun action(code: Int, name: String) = PendingIntent.getBroadcast(
            this, code, Intent(name).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(if (isLive) R.string.notif_text_live else R.string.notif_text_ready))
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setContentIntent(open)
            .addAction(0, getString(R.string.notif_action_translate), action(1, ACTION_TRANSLATE_NOW))
            .addAction(0, getString(R.string.notif_action_stop), action(2, ACTION_STOP_SESSION))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }
}

