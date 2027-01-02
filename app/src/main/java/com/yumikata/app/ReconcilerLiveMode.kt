package com.yumikata.app

import com.yumikata.app.ocr.FrameReaders
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import com.yumikata.app.capture.CaptureBackendResolver
import com.yumikata.app.capture.LiveCaptureSource
import com.yumikata.app.capture.StreamKind
import com.yumikata.app.diagnostics.LiveStats
import com.yumikata.app.language.SourceLanguageProfiles
import com.yumikata.app.language.TextDirection
import com.yumikata.app.overlay.WindowChurnGate
import com.yumikata.app.ui.GrowthLimits
import com.yumikata.app.ui.TextBox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Grown from the clean-stream TRANSLATION mode and carrying all of its review hardening; see
 * docs/single-app-capture-audit-2026-07-10.md §7 for the design record.
 *
 * Overlay-painting presenters ([LivePresenter.rendersOverlays]) run only
 * on a **clean** MediaProjection stream — the API 34+ "a single app" grant,
 * where the mirror contains only the captured task's surface subtree
 * ([StreamKind.CLEAN], measured by
 * [com.yumikata.app.capture.StreamKindProbe]). Our overlay windows, system
 * UI, and every other app are structurally absent from the frames, which
 * dissolves the occlusion problem the pinhole tier exists to fight. A
 * non-painting presenter (panel-only) runs on ANY stream kind and backend —
 * it contaminates nothing, so there is nothing to model.
 *
 * On clean streams specifically:
 *
 *  - Every frame is clean by construction — no cleanRef, no blend model, no
 *    `fillOverlayRegions`, no offscreen overlay renders, no layout-settle
 *    polling, no pixel change gates.
 *  - The game text under a displayed box stays directly visible to OCR, so
 *    "did it change?" is answered in TEXT space by [ScanlineReconciler]:
 *    read the screen, translate the screen, update the screen (Level 0),
 *    plus the sentence-gated typewriter dispatch ([TypewriterGate]).
 *  - Our own repaints never composite into a task mirror, so there is no
 *    self-echo class: no forced follow-up looks, no gate exclusions, no
 *    self-paint epochs.
 *  - Boxes render solid ([CaptureService.showLiveOverlay] `pinholeMode =
 *    false`) — no hole veil; the window alpha cap is a touch-security matter
 *    and unchanged.
 *
 * ## The loop
 * pace → park on the delivery gate (no frame delivered since the last one we
 * consumed ⇒ the screen is unchanged ⇒ free skip) → visibility guard →
 * capture the latched frame → secure-black check → identity guard → full-crop
 * OCR → reconcile → stability hold → apply (kept verbatim; removals now;
 * placeholders for the rest, cached translations instantly, the remainder
 * translated in-cycle). The displayed box list is the only cross-cycle
 * overlay state; the hold map is the only other state of any kind.
 *
 * ## Guards, and why each one is load-bearing
 *  - **Visibility**: when the captured task leaves the foreground the
 *    platform hides the mirrored surface — the stream turns BLACK, not
 *    frozen. A black frame reaching the reconciler would REMOVE every box.
 *    So: hide the overlay window immediately (boxes floating over the
 *    launcher are stale + leak content), keep the box list, park until the
 *    task returns, then force a look — unchanged text re-shows instantly via
 *    KEEP.
 *  - **Identity**: a non-fullscreen task is letterboxed into the frame and
 *    its on-screen offset has NO public API — box placement is impossible,
 *    not just unimplemented. `contentSize != frame size` ⇒ pause with a
 *    message rather than misplace.
 *  - **Secure content**: FLAG_SECURE renders black with no callback — but so
 *    do ordinary loading screens and fades, which games show constantly. So
 *    black frames are handled as content (boxes clear immediately, exactly
 *    as an OCR of a black frame would clear them) while the *message* needs
 *    sustained evidence: only a blackout lasting [SECURE_BLACK_NOTIFY_MS]
 *    earns the "this app blocks capture" error, at most once per session —
 *    a scary permission message on every loading screen costs more trust
 *    than a late explanation costs waiting.
 *  - **Verdict lifetime**: the CLEAN verdict is trusted for the whole
 *    session, with no runtime tripwires — a projection token's scope is
 *    immutable, so a correct verdict cannot become wrong later, and the
 *    probe ([com.yumikata.app.capture.StreamKindProbe]) carries the whole
 *    burden of being right. A wrong CLEAN manifests as visible overlay
 *    churn; restarting live mode re-probes. The one mid-session transition
 *    that IS handled: consent teardown RESETS the verdict under a running
 *    mode — the cycle-start guard rebuilds via
 *    [CaptureService.onStreamKindChanged].
 */
/**
 * @param streamSource the capture source of this display, read at each use:
 *  the resolver's. A parameter only so a JVM test can hand the mode frames;
 *  production passes nothing.
 */
class ReconcilerLiveMode(
    private val service: CaptureService,
    private val displayId: Int,
    private val presenter: LivePresenter,
    private val streamSource: () -> LiveCaptureSource? =
        { CaptureBackendResolver.liveCaptureSourceFor(displayId) },
) : LiveMode {

    override val flavor: OverlayFlavor get() = presenter.flavor

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var visibilityJob: Job? = null

    /** Displayed boxes, bounds in OCR-crop space — the mode's only
     *  cross-cycle overlay state (Level 0). */
    private var cachedBoxes: List<TextBox>? = null
    private var cropLeft = 0
    private var cropTop = 0
    private var screenshotW = 0
    private var screenshotH = 0
    /** The OCR crop's size: the region boxes may grow inside (see
     *  [GrowthLimits]); 0 until a placement-capable cycle sets it, and kept
     *  current by every one after (a region can change size in place). */
    private var cropWidth = 0
    private var cropHeight = 0
    /** Whether the limits the overlay was last shown with named unboxed text
     *  ([showBoxes]). Held text that vanishes before it dispatches changes no
     *  box, so nothing else would re-show; one re-show after it goes lets the
     *  view drop it from its limits, and a neighbour's growth take the room. */
    private var shownUnboxedText = false
    /** A result was translated and kept ([cachedBoxes]) but not delivered:
     *  while its translation ran, the user opened something from the
     *  detached window whose page it was for, or began to move or type in
     *  that window ([CaptureService.livePausedOn]), and a page is not
     *  rewritten under what was opened from it. The loop's own checks
     *  cannot cover that wait: they run before the read and before the
     *  translation, and a translation takes seconds. Owed to the page on
     *  the first cycle that finds the window free; a cycle that finds the
     *  same text changes nothing and would deliver nothing by itself, so
     *  that cycle delivers what is kept, with its own frame as the
     *  picture. Any other delivery, and the kept boxes going, settle it. */
    private var deliveryOwed = false
    private var cycleNum = 0

    private val typewriterGate = TypewriterGate()

    /** Lo que evita volver a leer una pantalla que no ha cambiado. */
    private val lookGate = LookGate()
    private var readMs = 0L

    private val presence = Presence()
    private val memory = ReadMemory()

    /** Earliest open hold's cap deadline (uptime ms) — the delivery gate
     *  parks only until this, so a typewriter that finishes into a static
     *  screen still gets its releasing read. */
    private var holdDeadlineMs: Long? = null

    /** The shared pacing/gate/input scheduler — see [LiveCycleEngine].
     *  Our own repaints never wake its gate — a task mirror doesn't
     *  composite them — which is exactly right: nothing we draw can change
     *  what needs reading. The park is bounded by the earliest stability-
     *  hold deadline via [holdDeadlineMs]. */
    private val engine = LiveCycleEngine(
        scope, service, displayId, TAG,
        source = ::liveSource,
        parkDeadlineMs = { listOfNotNull(holdDeadlineMs, lookGate.deadlineMs, service.languageCheckAtMs).minOrNull() },
        recheckAtMs = { lookGate.recheckAtMs },
        firstCycleGate = { service.awaitFirstCycleClear() },
        onStuck = ::clearDisplayed,
    ) { runCycle() }

    /** Uptime when the current run of all-black frames began (0 = screen is
     *  not black). Lives OUTSIDE [clearEvidenceState]: the black branch
     *  clears the displayed boxes, and resetting this with them would
     *  restart the notify clock mid-blackout. Reset by any non-black frame
     *  and by [resetState]. */
    private var blackSinceMs = 0L
    private var secureNotified = false

    /** The overlay WINDOW was hidden (visibility park) while the box list
     *  was kept. An all-KEEP cycle after the task returns would otherwise
     *  early-return without repainting — re-show must be explicit
     *  (review finding: overlay gone until the text changed). Cleared by
     *  [showBoxes]. */
    private var overlayHidden = false

    override fun start() {
        engine.cancelCurrent()
        CaptureBackendResolver.active().startInputMonitoring(displayId) { engine.onGameInput() }
        // Hide the overlay the moment the captured task leaves the foreground
        // — and force a look (with a wake) the moment it returns. drop(1)
        // skips the StateFlow's replay of the current value; runCycle's
        // visibility guard covers the started-while-hidden case.
        visibilityJob?.cancel()
        visibilityJob = scope.launch {
            service.mediaProjectionController.contentVisible.drop(1).collect { visible ->
                // The flow describes the MP stream; act only if that stream
                // is what feeds THIS display (re-checked per emission).
                if (liveSource()?.contentVisible == null) return@collect
                if (!visible) {
                    // Cancel any in-flight cycle FIRST: one suspended in
                    // OCR/MT would otherwise complete after this hide and
                    // resurrect the overlay over whatever replaced the task
                    // (review finding: boxes floating over the launcher).
                    engine.cancelCurrent()
                    overlayHidden = true
                    CaptureBackendResolver.activeOverlayUi
                        ?.hideTranslationOverlayForDisplay(displayId)
                } else {
                    engine.forceNext()
                    engine.cancelCurrent()
                    engine.scheduleNext()
                }
            }
        }
        // Once per mode instance (setLiveDisplays starts each new one exactly once): later cycles
        // read back to back on a connection already in use.
        FrameReaders.warm(Prefs(service).sourceLangId, deviceOnly = false)
        engine.scheduleNext()
    }

    override fun stop() {
        scope.cancel()
        resetState()
        // Always-on (non-debug) counters — ride the diagnostics log export
        // so a field report self-attributes without logcat instructions.
        Log.i(TAG, "typewriter stats: ${typewriterGate.stats.summary()}")
        CaptureBackendResolver.active().stopInputMonitoring(displayId)
        CaptureBackendResolver.activeOverlayUi?.hideTranslationOverlayForDisplay(displayId)
    }

    override fun refresh() {
        resetState()
        memory.forget()
        engine.scheduleNext(LiveMode.HIDE_SETTLE_MS)
    }

    override fun dismiss() {
        CaptureBackendResolver.activeOverlayUi?.hideTranslationOverlayForDisplay(displayId)
        resetState()
        engine.scheduleNext(Prefs(service).lookMs)
    }

    /** Rotation: same shape as [dismiss] — hide, forget, look again — but
     *  paced by [LiveMode.ROTATION_SETTLE_MS] instead of the user interval,
     *  so overlays are gone before the rotation animation lands and the
     *  rebuild pass reads a settled screen. [resetState] cancels any
     *  in-flight cycle (one suspended in OCR/MT over a pre-rotation frame
     *  must not resurrect boxes at void coordinates) and arms the force
     *  flag, so the settle-delayed cycle passes the delivery gate even if
     *  the post-rotation screen is already static. */
    override fun onDisplayRotated() {
        CaptureBackendResolver.activeOverlayUi?.hideTranslationOverlayForDisplay(displayId)
        resetState()
        engine.scheduleNext(LiveMode.ROTATION_SETTLE_MS)
    }

    override fun getCachedState(): CachedOverlayState? {
        val anchors = cachedBoxes ?: return null
        val display = anchors.flatMap { presenter.displayBoxesFor(it) }
        return CachedOverlayState(display, cropLeft, cropTop, screenshotW, screenshotH)
    }

    /**
     * The single owner of every piece of evidence + geometry state a cycle's
     * guards key on or accumulate. Every reset path routes through here so a
     * guard is always disarmed by the reset it triggers — the dims guard once
     * kept its own key (screenshotW/H) across its clear, which turned every
     * rotation into an endless clear/retry loop with translation silently
     * dead (adversarial-review finding). Geometry reseeds from the next OCR
     * pass.
     *
     * The user-facing notification latch ([secureNotified]) and the blackout
     * clock ([blackSinceMs]) deliberately live OUTSIDE this clear: the black
     * branch clears displayed state on every blackout, and clearing them
     * with it would re-emit the message (or restart its clock) mid-blackout.
     * They reset in [resetState] (mode restart) and where their condition
     * clears.
     */
    private fun clearEvidenceState() {
        cachedBoxes?.let { presenter.onAnchorsDropped(it) }
        cachedBoxes = null
        typewriterGate.clear()
        lookGate.forget()
        presence.forget()
        holdDeadlineMs = null
        cropLeft = 0
        cropTop = 0
        screenshotW = 0
        screenshotH = 0
        cropWidth = 0
        cropHeight = 0
        shownUnboxedText = false
        deliveryOwed = false
        engine.forceNext()
    }

    private fun resetState() {
        engine.cancelCurrent()
        clearEvidenceState()
        engine.resetInputBurst()
        blackSinceMs = 0L
        secureNotified = false
    }

    /** This mode exists only on the MediaProjection stream; the resolver
     *  returns it whenever consent is held. Consent loss is caught by the
     *  stream-kind check at the top of [runCycle]. */
    private fun liveSource(): LiveCaptureSource? = streamSource()

    /** Run one read→reconcile→update cycle. Returns the delay (ms) before the
     *  next cycle. */
    private suspend fun runCycle(): Long {
        val prefs = Prefs(service)
        if (service.livePausedOn(displayId)) return 100L
        val controller = service.mediaProjectionController
        if (presenter.rendersOverlays && controller.streamKind != StreamKind.CLEAN) {
            // Consent teardown reset the verdict (a backend switch can follow
            // it) — an overlay-painting mode must not keep running on a
            // stream that is no longer provably clean. Rebuild through the
            // mutator; our scope is cancelled inside this call.
            service.onStreamKindChanged()
            return prefs.lookMs
        }
        val mgr = liveSource()
        if (mgr == null) {
            engine.forceNext()
            return prefs.lookMs
        }
        if (CaptureBackendResolver.activeOverlayUi == null) {
            engine.forceNext()
            return prefs.lookMs
        }

        // Visibility guard — see the class doc. Keyed to THIS instance's
        // capture source: only the MP stream has visibility semantics (its
        // mirror goes black when the captured task backgrounds); an
        // accessibility-fed display must not park on some other stream's
        // state. The collector in [start] already hid the overlay window;
        // keep the box list and suspend until the task returns (cancellable
        // park; no polling).
        val visibility = mgr.contentVisible
        if (visibility != null && !visibility.value) {
            visibility.first { it }
            engine.forceNext()
            return 0L
        }

        cycleNum++
        val forced = engine.consumeForce()

        // Which frame a non-painting presenter takes on a contaminated
        // source (one whose frames contain this app's own overlay windows)
        // follows where its results show ([CaptureService.liveSurface]).
        //
        // The app's page: a clean capture, which blanks our windows on the
        // game display for the grab, as the deleted InAppOnlyMode did. The
        // frame is saved with the result as its picture and is what the
        // page's OCR gear re-reads, and both want a frame with nothing of
        // ours in it. Pacing consequence: requestClean does not advance the
        // delivery-gate cursor, so these sessions poll at the interval —
        // exactly the deleted mode's pacing.
        //
        // The detached window's page: a raw frame. A clean capture would
        // blank the window the user is reading, on every cycle. The window
        // is in the frame instead and the OCR paints it black (the frame is
        // stamped as holding our overlays, and [CaptureService.runOcrRead]
        // blacks out [OverlayUiController.ownChromeRects], the window's
        // rect among them); whatever else of ours can be over the game
        // holds the loop instead ([CaptureService.livePausedOn], checked
        // above). One gap is left between the two: a window of ours just
        // removed is still in the frames until its removal has composited,
        // and by then it has no rect and holds nothing. The removal gate
        // knows ([WindowChurnGate.hasUncompositedGhostOn], the signal a
        // clean capture waits on for the same reason), so the look waits
        // for it. Pacing consequence: raw frames advance the delivery-gate
        // cursor, so this session parks on a still screen, and the window's
        // own repaints wake it like any other change on the display.
        //
        // The fact is THE SOURCE'S OWN (framesIncludeSystemUi), never the
        // global MP verdict — on a non-default display mgr is the
        // accessibility source while an unrelated MP session's verdict
        // floats globally (review finding). Painting presenters only run
        // on CLEAN streams (routing), where raw frames are clean by
        // construction. Read each cycle, not held: the surface changes
        // under a running instance (the app coming forward on a second
        // screen takes the results to its own page with no rebuild).
        val contaminated = !presenter.rendersOverlays && mgr.framesIncludeSystemUi
        val frame = LiveStats.timed(LiveStats.Stage.CAPTURE) { service.withFirstGrabCardBlink(displayId, mgr) {
            if (contaminated) {
                mgr.requestClean(displayId)
            } else {
                mgr.requestRaw(displayId)
            }
        } }
        if (frame == null) {
            // Generators of a null capture, enumerated: transient failure
            // (retry), consent loss (requestRaw's checkConsentLost stops live
            // mode itself), or the SOURCE's geometry refusal — CLEAN stream
            // whose task stopped filling the frame (split screen / freeform;
            // the source owns the one-time user message). For the refusal,
            // stale boxes must not float over wrong geometry: drop them and
            // poll at interval until the task is fullscreen again.
            // Geometry refusal is an MP-stream concept; consult it only
            // when THIS display's frames come from the MP stream
            // (contentVisible is non-null exactly for the MP source — its
            // documented discriminator). An a11y-fed display must not clear
            // its boxes over an unrelated MP task's letterboxing.
            if (mgr.contentVisible != null && !controller.frameGeometryProven()) {
                clearDisplayed()
            }
            return engine.captureFailed()
        }
        val raw = frame.bitmap
        // The hold's cap anchor: stamped by the source at serve time
        // (CapturedFrame) — not a caller-side clock read.
        val captureAtMs = frame.capturedAtMs
        LiveStats.captured(raw.width, raw.height, continuous = mgr.contentVisible != null)
        val crop = OverlayToolkit.computeOcrCrop(
            raw.width, raw.height, service.activeRegionForDisplay(displayId),
            service.statusBarHeightForFrame(displayId, frame.includesSystemUi),
        )
        /** Si la lectura trajo algo nuevo; nulo mientras no se haya completado. */
        var found: Boolean? = null
        var readTexts = emptyList<Rect>()

        try {
            // Rotation / display reconfig: crop-space bounds are void.
            if (screenshotW != 0 && (raw.width != screenshotW || raw.height != screenshotH)) {
                Log.w(TAG, "Capture dims changed (${screenshotW}x$screenshotH → ${raw.width}x${raw.height}), clearing state")
                clearDisplayed()
                return prefs.lookMs
            }

            // (Identity itself is enforced upstream: the capture source
            // refuses to serve CLEAN frames while geometry is unproven or
            // non-fullscreen, so a frame reaching here is coordinate-safe.)

            // Black-frame handling. A black frame is ORDINARY game content
            // (loading screens, fades) far more often than FLAG_SECURE, so
            // the two concerns split: displayed boxes clear immediately —
            // exactly what an OCR of a black frame would do, minus the OCR
            // cost, and stale boxes must never float over a blackout — while
            // the secure-content MESSAGE needs sustained evidence (a blackout
            // outliving any plausible loading screen) and fires at most once
            // per session. The 3-consecutive-frames version fired a scary
            // permission error on every long loading screen, re-emitted per
            // episode (review finding).
            if (isAllBlack(raw)) {
                val now = SystemClock.uptimeMillis()
                if (blackSinceMs == 0L) blackSinceMs = now
                if (cachedBoxes != null) clearDisplayed()
                if (now - blackSinceMs >= SECURE_BLACK_NOTIFY_MS && !secureNotified) {
                    secureNotified = true
                    service.emitError(service.getString(R.string.error_capture_blocked_secure))
                }
                // Un fundido entre dos pantallas dura menos que esto; una carga larga no necesita tanta prisa.
                return if (now - blackSinceMs < 2_000) minOf(LIVELY_PACE_MS, engine.pace()) else engine.pace()
            }
            blackSinceMs = 0L

            val settled = holdDeadlineMs == null && !overlayHidden && !deliveryOwed &&
                cachedBoxes.orEmpty().none { it.translatedText.isEmpty() }
            val mustRead = forced || !settled
            val lookMs = SystemClock.uptimeMillis()
            val ignored = service.unreadRects(displayId, raw.width, raw.height, crop) +
                if (frame.includesOwnOverlays) CaptureBackendResolver.activeOverlayUi?.ownChromeRects(displayId).orEmpty()
                else emptyList()
            val look = LiveStats.timed(LiveStats.Stage.CHANGES) {
                lookGate.look(raw, crop, ignored, prefs.pace, lookMs, mustRead, engine.inInputBurst(), prefs.readGapMs)
            }
            LiveStats.looked(captureAtMs, lookGate.changed > 0)
            val lifted = presenter.rendersOverlays && holdDeadlineMs == null && lift(lookMs)
            if (look != LookGate.Look.READ) {
                LiveStats.unchanged++
                if (lifted) return LookGate.STEP_MS
                if (look == LookGate.Look.SETTLING) {
                    if (mustRead) engine.forceNext() else engine.recheckNext()
                    return LookGate.STEP_MS
                }
                return if (lookGate.lively(lookMs)) minOf(LIVELY_PACE_MS, engine.pace()) else engine.pace()
            }
            LiveStats.readFrom(captureAtMs)
            val screen = lookGate.remember()

            // OCR the full crop. No status-bar exclusion: a task stream contains no system UI —
            // those top rows are game content.
            val ocrStartMs = SystemClock.uptimeMillis()
            val read = memory.read(
                screen, ignored, covered = emptyList(), lookGate.background, full = "confirmar el idioma".takeIf { service.languageCheckDue() }, held = lookGate.held, cause = lookGate.why.title,
            ) { areas, around ->
                service.runOcrRead(raw, displayId, frame.includesSystemUi, frame.includesOwnOverlays, only = areas, around = around)
            }
            val pipeline = read.result
            val ocrMs = SystemClock.uptimeMillis() - ocrStartMs
            readMs = ocrMs
            readTexts = read.textsAt(crop)
            presence.read(read.result?.ocrResult?.groups.orEmpty().map { it.text to it.bounds }, SystemClock.uptimeMillis()) {
                lookGate.looksAt(Rect(it).apply { offset(crop.left, crop.top) })
            }

            // A hold gesture (or the rescue alert) may have started during
            // the OCR suspension, or the user opened something from the
            // detached window: what the page shows is not replaced under it.
            if (service.livePausedOn(displayId)) return 100L

            val boxes = cachedBoxes ?: emptyList()
            if (pipeline == null && boxes.isEmpty()) {
                // Still a full look — the gate's once-per-full-look sweep
                // contract applies, or a stale hold deadline pins pacing()
                // at the floor forever on a textless screen.
                holdDeadlineMs = typewriterGate.sweepEmptyBatch(SystemClock.uptimeMillis())
                LiveStats.waiting(holdDeadlineMs != null)
                found = false
                presenter.emitNoText(read.attribution)
                return pacing()
            }

            // Crop bookkeeping: seed on the first placement-capable cycle,
            // reset on drift (statusBar/region changes mid-session).
            if (pipeline != null) {
                val (_, _, pipeLeft, pipeTop, sw, sh) = pipeline
                if (boxes.isEmpty()) {
                    cropLeft = pipeLeft; cropTop = pipeTop
                    screenshotW = sw; screenshotH = sh
                } else if (pipeLeft != cropLeft || pipeTop != cropTop) {
                    Log.w(TAG, "Crop offsets changed ($cropLeft,$cropTop → $pipeLeft,$pipeTop), clearing state")
                    clearDisplayed()
                    return prefs.lookMs
                }
                cropWidth = pipeline.cropWidth; cropHeight = pipeline.cropHeight
            }

            val groups = pipeline?.ocrResult?.groups ?: emptyList()
            lastGroups = groups
            keptBounds = pipeline?.ocrResult?.keptBounds.orEmpty()

            // Reconcile in text space; then the sentence-gated typewriter dispatch.
            val srcProfile = SourceLanguageProfiles[prefs.sourceLangId]
            val verdicts = ScanlineReconciler.reconcile(
                groups, boxes, srcProfile.translationCode,
            )
            val nowMs = SystemClock.uptimeMillis()
            val holdOut = typewriterGate.filterVerdicts(
                verdicts,
                srcProfile.translationCode,
                sourceIsRtl = srcProfile.textDirection == TextDirection.RTL,
                captureAtMs = captureAtMs, nowMs = nowMs,
                allowPartialPrefix = presenter.flavor == OverlayFlavor.TRANSLATION,
            )
            typewriterGate.touchRegions(verdicts.keptBoxes.map { it.bounds }, nowMs)
            if (cycleNum % 120 == 0) {
                Log.i(TAG, "typewriter stats c$cycleNum: ${typewriterGate.stats.summary()}")
            }
            holdDeadlineMs = holdOut.nextDeadlineMs
            LiveStats.waiting(holdDeadlineMs != null)

            val kept = verdicts.keptBoxes + holdOut.heldBoxes
            val toTranslate = holdOut.toTranslate
            // Every anchor leaving the display is announced: REMOVEs, the
            // gate's dead-lineage drops (a hold opened on a NEW message —
            // its box must not linger; same-chain holds keep theirs), and
            // the boxes RETRANSLATE entries replace (post-hold). Presenters
            // with per-anchor state depend on seeing every exit. No double
            // announce on release: the dropped box left [cachedBoxes] this
            // cycle, so the release read reconciles as ADDED (replacesBox
            // null), not RETRANSLATE.
            val dropped = verdicts.removals + holdOut.dropNow +
                toTranslate.mapNotNull { it.replacesBox }
            if (dropped.isNotEmpty()) presenter.onAnchorsDropped(dropped)


            val mutated = verdicts.removals.isNotEmpty() || toTranslate.isNotEmpty() ||
                holdOut.dropNow.isNotEmpty() || verdicts.repositioned > 0
            found = mutated || holdDeadlineMs != null
            if (!mutated) {
                // Steady state: what's displayed is already exactly right
                // (kept verbatim + held verbatim) — but if the WINDOW was
                // hidden by a visibility park, "already right" content still
                // needs an explicit re-show (all-KEEP never repaints). And
                // text with no box on it (a line typing out under a hold)
                // limits the boxes' minimum-text-size growth and comes and
                // goes without any box changing: re-show while it is there
                // and once after it goes, and the view relayouts only if the
                // limits it drew with changed.
                val unboxed = GrowthLimits.unboxedText(groups.map { it.drawBounds }, kept).isNotEmpty()
                if (overlayHidden || unboxed || shownUnboxedText) showBoxes(kept, groups)
                if (deliveryOwed) {
                    // The window is free again (the check after the read
                    // passed, and nothing has suspended since): the result
                    // held back while it was busy goes to its page now.
                    deliveryOwed = false
                    presenter.emitApplied(
                        kept, pipeline?.ocrResult,
                        frame.includesSystemUi, frame.includesOwnOverlays,
                        screenshotPath = { mgr.saveToCache(raw, displayId) },
                        attribution = read.attribution,
                    )
                }
                return pacing()
            }

            // Every path from here delivers what the screen holds now.
            deliveryOwed = false
            if (toTranslate.isEmpty()) {
                cachedBoxes = kept.ifEmpty { null }
                if (kept.isEmpty()) {
                    // Nothing displayed — but an open hold IS text (the
                    // reveal being gated; pinhole's FarOutcome.held rule).
                    // Signaling no-text mid-reveal would flash a false
                    // "no text found" status on every dialogue advance
                    // whose old box a dead-lineage drop just erased. Erase
                    // the window silently; the release dispatch (bounded
                    // by the hold cap) repaints or resolves for real.
                    if (holdOut.nextDeadlineMs != null) {
                        CaptureBackendResolver.activeOverlayUi
                            ?.hideTranslationOverlayForDisplay(displayId)
                    } else {
                        presenter.emitNoText(read.attribution)
                    }
                } else {
                    showBoxes(kept, groups)
                    presenter.emitApplied(
                        kept, pipeline?.ocrResult,
                        frame.includesSystemUi, frame.includesOwnOverlays,
                        screenshotPath = { mgr.saveToCache(raw, displayId) },
                        attribution = read.attribution,
                    )
                }
                return pacing()
            }

            val recordPrefs = Prefs(service)
            val recordSrc = recordPrefs.sourceLangId
            val recordTgt = recordPrefs.targetLang

            // The presenter turns regions into anchors — serially, in-cycle,
            // so at most one OCR and one present pass (MT / tokenizer) are
            // ever in flight (the loop's backpressure).
            LiveStats.doing = LiveStats.Doing.TRANSLATING
            presence.placing(toTranslate.map { TextBox("", it.bounds, sourceText = it.text) })
            var firstShown = false
            suspend fun showReady(ready: List<TextBox>) {
                cachedBoxes = kept + ready
                LiveStats.timed(LiveStats.Stage.SHOW) { showBoxes(kept + ready, groups) }
                if (!firstShown) LiveStats.shown(SystemClock.uptimeMillis(), complete = false)
                firstShown = true
            }
            // Las cajas que se sustituyen se quitan ya: dejarían la traducción vieja sobre el texto nuevo.
            if (cachedBoxes != null) showBoxes(kept, groups)
            cachedBoxes = kept.ifEmpty { null }
            fun hideIfEmpty() {
                if (cachedBoxes == null) CaptureBackendResolver.activeOverlayUi?.hideTranslationOverlayForDisplay(displayId)
            }
            val finalAnchors = presenter.present(
                toTranslate, frame, cropLeft, cropTop,
                everyMs = if (contaminated) Long.MAX_VALUE else maxOf(prefs.lookMs, WATCH_MIN_MS),
                moved = { pending ->
                    if (contaminated) pending.map { false } else {
                        // Esta captura no cuenta como mirada: el ciclo siguiente mira por su cuenta.
                        engine.recheckNext()
                        presence.moved(pending, screen, captureAtMs, cropLeft, cropTop, crop, mgr, displayId)
                            .also { if (true in it) engine.forceNext() }
                    }
                },
                onReady = ::showReady,
            )
            if (finalAnchors == null) {
                // Nada de lo leído sigue donde estaba: no se enseña y se vuelve a mirar.
                LiveStats.cancelled++
                hideIfEmpty()
                return LookGate.STEP_MS
            }
            if (finalAnchors.isEmpty()) {
                // Sin traducción no hay nada que enseñar, y no es motivo para volver a leer enseguida.
                found = false
                hideIfEmpty()
                return pacing()
            }
            // Recording backend (Text History / LLM context): the presenter
            // return is the one seam where source, translation, and rect
            // co-locate for BOTH fresh and cache-hit boxes. Purely additive —
            // reads nothing from reconciler state, recorder swallows failures.
            if (presenter.flavor == OverlayFlavor.TRANSLATION) {
                finalAnchors.forEach { box ->
                    if (box.sourceText.isNotEmpty() && box.translatedText.isNotEmpty()) {
                        service.translationLogRecorder.onShown(
                            box.sourceText, box.translatedText, box.bounds, recordSrc, recordTgt,
                            box.backendDisplayName,
                        )
                    }
                }
            }
            cachedBoxes = kept + finalAnchors
            LiveStats.shown(SystemClock.uptimeMillis(), complete = true)
            presenter.emitApplied(
                kept + finalAnchors, pipeline?.ocrResult,
                frame.includesSystemUi, frame.includesOwnOverlays,
                screenshotPath = { mgr.saveToCache(raw, displayId) },
                attribution = read.attribution,
            )
            return pacing()
        } finally {
            val complete = found.takeIf { currentCoroutineContext().isActive }
            if (complete != null) {
                lookGate.read(complete, captureAtMs, readMs, readTexts)
                if (holdDeadlineMs == null) LiveStats.changeOver()
            }
            if (!raw.isRecycled) raw.recycle()
        }
    }

    /** Quita ya, sin esperar a leer, las cajas cuyo texto cambió o se fue. */
    private fun lift(nowMs: Long): Boolean {
        val boxes = cachedBoxes ?: return false
        val gone = lookGate.goneSinceRead(boxes.map { Rect(it.bounds).apply { offset(cropLeft, cropTop) } })
        val changed = boxes.filterIndexed { i, box -> gone[i] && presence.mayLift(box, PinholeResult.REMOVE, nowMs, engine.inInputBurst()) }
        if (changed.isEmpty()) return false
        presence.lifted(changed, nowMs)
        presenter.onAnchorsDropped(changed)
        val left = boxes.filter { box -> changed.none { it === box } }
        cachedBoxes = left.ifEmpty { null }
        showBoxes(left, lastGroups)
        if (lookGate.lifted(changed.map { Rect(it.bounds).apply { offset(cropLeft, cropTop) } })) engine.recheckNext() else engine.forceNext()
        return true
    }

    private var lastGroups: List<OcrManager.OcrGroup> = emptyList()

    /** Next-cycle delay: the interval (floor-paced during an input burst),
     *  and the FLOOR outright while any typewriter hold is open — every
     *  held-window read is either growth tracking or the releasing read,
     *  and the gap between reveal-end and release is pure user-visible
     *  latency (the field "brutal wait"). Safe by construction: the cycle
     *  chain is serial, so the delay starts only after OCR returns — slow
     *  pipelines self-limit at OCR+floor — and holds close the moment the
     *  region settles, so the faster cadence is scoped to active reveals.
     *  The engine's park stays bounded by the cap deadline for the
     *  static-screen case. */
    private fun pacing(): Long =
        if (holdDeadlineMs != null) {
            engine.recheckNext() // una segunda lectura igual confirma el texto y ya no cuesta
            liveSource()?.minCaptureIntervalMs ?: 500L
        } else engine.pace()

    /** Texto que el filtro dejó sin traducir: ninguna traducción debe taparlo. */
    private var keptBounds: List<Rect> = emptyList()

    /** Panel-only presenters paint nothing — anchors still back hold-to-preview. */
    private fun showBoxes(anchors: List<TextBox>, groups: List<OcrManager.OcrGroup>) {
        overlayHidden = false
        if (!presenter.rendersOverlays) return
        val avoid = GrowthLimits.unboxedText(groups.map { it.drawBounds }, anchors) + keptBounds
        shownUnboxedText = avoid.isNotEmpty()
        service.showLiveOverlay(
            anchors.flatMap { presenter.displayBoxesFor(it) },
            cropLeft, cropTop, screenshotW, screenshotH,
            pinholeMode = false, displayId = displayId,
            // Reconciler-tier bounds are hysteresis-filtered upstream — the
            // view must not fuzzy-hold children in place (drift lag bug).
            authoritativeBounds = true,
            growthLimits = GrowthLimits(
                bounds = if (cropWidth > 0 && cropHeight > 0) Rect(0, 0, cropWidth, cropHeight) else null,
                avoid = avoid,
            ),
        )
    }

    /** Drop everything displayed + all evidence/geometry state and hide the
     *  overlay window; the next cycle rebuilds from a fresh OCR pass. */
    private fun clearDisplayed() {
        clearEvidenceState()
        CaptureBackendResolver.activeOverlayUi?.hideTranslationOverlayForDisplay(displayId)
    }

    /** Strided luma scan — true when every sample is near-black (the
     *  FLAG_SECURE / hidden-surface signature). ~300 samples at 1080p. */
    private fun isAllBlack(bmp: Bitmap): Boolean {
        val step = 64
        var x = step / 2
        while (x < bmp.width) {
            var y = step / 2
            while (y < bmp.height) {
                val p = bmp.getPixel(x, y)
                if ((p shr 16 and 0xFF) > BLACK_LEVEL_MAX ||
                    (p shr 8 and 0xFF) > BLACK_LEVEL_MAX ||
                    (p and 0xFF) > BLACK_LEVEL_MAX
                ) return false
                y += step
            }
            x += step
        }
        return true
    }

    private companion object {
        const val TAG = "ReconcilerLive"

        /** Continuous blackout (ms) before the secure-content message —
         *  longer than any plausible loading screen or fade, because the
         *  message reads as a permission problem and must not fire on
         *  routine black game content. Only accrues while cycles run
         *  (polling sources; an MP stream parked on a static black screen
         *  never re-reads it — parity with the shipped behavior). */
        const val SECURE_BLACK_NOTIFY_MS = 8_000L

        /** Per-channel level at or below which a sample counts as black. */
        const val BLACK_LEVEL_MAX = 12

    }
}

