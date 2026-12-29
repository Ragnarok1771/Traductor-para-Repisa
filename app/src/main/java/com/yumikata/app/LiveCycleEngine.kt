package com.yumikata.app

import android.os.SystemClock
import android.util.Log
import com.yumikata.app.diagnostics.LiveStats
import com.yumikata.app.capture.LiveCaptureSource
import com.yumikata.app.translation.MissingOfflineModelException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The cycle scheduler shared by the live modes ([PinholeOverlayMode],
 * [ReconcilerLiveMode]): pacing delay → delivery-gate park → one [cycle] →
 * reschedule, plus the force flag and the A4 input-burst machinery that
 * feed the gate. Extracted because two hand-kept copies of this exact
 * logic had already begun to drift (the hold-deadline bound existed in one,
 * the identity-fallback source fork in the other) — and every subtle fix
 * here must land in ALL live loops or none.
 *
 * ## The delivery gate ([awaitCycleReason])
 * Park before the cycle until there is a reason to run it. Reasons, in the
 * order checked:
 *  - the capture source exposes no [com.yumikata.app.capture.DeliverySignal]
 *    (accessibility `takeScreenshot` — no silence evidence, poll exactly as
 *    before);
 *  - a hold is active (the cycle's 100 ms hold-poll must keep polling);
 *  - a forced cycle is pending ([forceNext]);
 *  - the mirror delivered a frame newer than the one the last cycle consumed
 *    (`seqNow > lastServedSeq`);
 *  - [parkDeadlineMs] (when the owner supplies one — the reconciler's
 *    stability-hold cap) expired: a typewriter that finishes into a static
 *    screen must still get its releasing read.
 *
 * Pacing (the `delay` before the park) always runs first, so cycles can
 * never fire closer together than they did on the blind timer — the gate
 * only ever *skips* work. The park is a cancellable suspend; stop/refresh/
 * dismiss cancel the current job while parked exactly as they cancelled a
 * pending `delay`.
 *
 * ## Loop integrity
 * The loop is a cancel-and-relaunch chain: each job launches its successor.
 * That shape is only sound if a cancelled job NEVER reaches its relaunch —
 * so after [cycle] returns, the job re-asserts its own liveness
 * (`ensureActive`) before scheduling. Without that, any swallowed
 * cancellation inside the cycle (a broad catch around a suspend) would fork
 * a second, untracked chain next to the canceller's replacement.
 *
 * Main-thread confined, like the mode state it choreographs. Owns no
 * scope: jobs launch on the owner's [scope], so a mode's `stop()`
 * (scope.cancel) kills the chain exactly as before.
 *
 * @param source the capture source the cycles AND the gate use. Both must
 *   resolve identically — parking on one source's delivery signal while
 *   capturing from another would desync the served-frame cursor the gate
 *   compares against.
 * @param parkDeadlineMs uptime deadline past which a park must end in a
 *   forced cycle, re-read each wait; null = park indefinitely.
 * @param firstCycleGate suspends exactly once, before cycle 1's park — the
 *   live-start gate (engine warm-up joined, so no cycle pays the lazy model
 *   load mid-pass). A CANCELLED gate (stop, input kick) re-runs on the
 *   relaunch; any other failure marks it done so a broken gate cannot
 *   re-park the loop forever.
 * @param cycle one full capture→detect→apply pass; returns the delay (ms)
 *   before the next cycle.
 */
internal class LiveCycleEngine(
    private val scope: CoroutineScope,
    private val service: CaptureService,
    private val displayId: Int,
    private val tag: String,
    private val source: () -> LiveCaptureSource?,
    private val parkDeadlineMs: () -> Long? = { null },
    /** Lo mismo, pero solo para mirar: no obliga a leer. */
    private val recheckAtMs: () -> Long? = { null },
    private val firstCycleGate: suspend () -> Unit = {},
    /** Lleva varios fallos seguidos: lo que hay en pantalla ya no se puede comprobar. */
    private val onStuck: () -> Unit = {},
    private val cycle: suspend () -> Long,
) {

    private var currentJob: Job? = null

    /** Run the next cycle regardless of delivery silence. Starts true (the
     *  bootstrap look); set by resets, failures, and every path that must
     *  not wait for the screen to change. Consumed by the owner right
     *  before its capture attempt ([consumeForce]). */
    private var forceNextCycle = true

    /** Mirar otra vez aunque no llegue otra imagen, sin obligar a leer. */
    private var recheckNext = false

    fun recheckNext() {
        recheckNext = true
    }

    /** Timestamp until which cycles pace at the backend floor because game
     *  input predicted a change (audit A4). */
    private var inputBurstUntilMs = 0L
    private var closeWatchUntilMs = 0L

    /** El ciclo está leyendo o traduciendo, no esperando. */
    private var busy = false
    private var kicked = false

    /** The one-time [firstCycleGate] COMPLETED. Cancellation must not set
     *  it: [onGameInput] cancels a waiting job and relaunches, and a gate
     *  killed mid-park (warm-up unjoined) must run again on the relaunch. A
     *  non-cancellation failure DOES set it — a broken gate must not
     *  re-park the loop forever (the gate itself is idempotent, so
     *  re-running after cancellation is safe). */
    private var firstCycleGateRan = false

    /** Por qué la sesión no puede traducir ahora mismo, para decírselo a la persona. Lo pone el ciclo; nulo si puede. */
    var problem: String? = null

    private var failures = 0
    private var missed = false

    /** El último trabajo que se canceló a propósito. */
    private var cancelled: Job? = null

    /**
     * Launch the next link of the chain: pace → previous link gone → park → cycle → relaunch.
     *
     * El eslabón anterior puede tardar en irse aunque se cancele, porque el OCR nativo no se interrumpe: se
     * espera a que acabe, para que nunca haya dos lecturas de la misma pantalla a la vez ni la vieja escriba
     * sobre lo que ya ha puesto la nueva. La espera tiene tope: un motor colgado no deja la sesión muerta.
     */
    fun scheduleNext(delayMs: Long = 0) {
        val previous = currentJob
        currentJob = scope.launch {
            val self = coroutineContext.job
            try {
                if (delayMs > 0) delay(delayMs)
                if (previous != null && withTimeoutOrNull(MAX_WAIT_PREVIOUS_MS) { previous.join() } == null) {
                    LiveStats.error("Una lectura cancelada no terminaba y se dejó atrás")
                }
                if (!firstCycleGateRan) {
                    try {
                        firstCycleGate()
                        firstCycleGateRan = true
                    } catch (e: Exception) {
                        if (e !is CancellationException) firstCycleGateRan = true
                        throw e
                    }
                }
                LiveStats.doing = LiveStats.Doing.WAITING
                LiveStats.timed(LiveStats.Stage.CHANGE_WAIT) { awaitCycleReason() }
                problem = service.nothingToRead(displayId)
                missed = false
                // Con todo excluido no se captura siquiera; quitar una exclusión despierta el ciclo.
                busy = true
                val began = SystemClock.uptimeMillis()
                kicked = false
                val nextDelay = try {
                    if (problem != null) BLOCKED_MS.also { forceNextCycle = false } else cycle()
                } finally {
                    if (currentJob === self) busy = false
                }
                // A cancelled job must never launch its successor — see the
                // class doc's loop-integrity contract.
                ensureActive()
                // Una mirada que aún debe la lectura no dice que lo que fallaba se haya arreglado.
                if (!missed && !forceNextCycle) failures = 0
                if (failures == 0 || problem != null) service.liveProblem.value = problem
                // El intervalo cuenta desde la mirada anterior: lo que se tardó en leer ya fue espera.
                scheduleNext(maxOf(minOf(nextDelay, LookGate.STEP_MS), nextDelay - (SystemClock.uptimeMillis() - began)))
            } catch (e: CancellationException) {
                // Normal cancellation (stop/refresh/dismiss) — propagate. Una cancelación que no pidió nadie
                // de aquí (un cliente cerrado, un plazo interno) no puede acabar con la cadena: la sesión
                // seguiría «activa» sin volver a leer nunca.
                if (currentJob !== self || cancelled === self || !scope.isActive) throw e
                failed(e)
            } catch (e: Exception) {
                ensureActive()
                failed(e)
            } catch (e: OutOfMemoryError) {
                ensureActive()
                failed(e)
            }
        }
    }

    /**
     * Unexpected throw (display went away, WindowManager token invalidated, bitmap op on detached view, etc.).
     * Log and reschedule so the cycle self-heals instead of silently going dormant. Force the retry —
     * self-healing must not depend on the screen changing. Los reintentos seguidos se espacian: algo que no
     * se arregla solo no debe calentar la consola.
     */
    private fun failed(e: Throwable) {
        Log.e(tag, "runCycle failed, rescheduling", e)
        LiveStats.restarts++
        LiveStats.error("La lectura falló y se repitió (${e.javaClass.simpleName} en ${origin(e)})")
        if (e is MissingOfflineModelException) service.emitError(e.message.orEmpty())
        forceNextCycle = true
        val wait = retryDelay()
        if (failures == TELL_AFTER) onStuck()
        if (e is MissingOfflineModelException) service.liveProblem.value = e.message
        else if (failures >= TELL_AFTER) service.liveProblem.value =
            "La lectura falla una y otra vez (${e.javaClass.simpleName}). Se sigue intentando; el detalle está en Ajustes → Diagnóstico."
        LiveStats.doing = LiveStats.Doing.FAILING
        scheduleNext(wait)
    }

    /** Android no entregó la imagen. Devuelve cuánto esperar para volver a pedirla. */
    fun captureFailed(): Long {
        forceNextCycle = true
        missed = true
        val wait = retryDelay().coerceAtMost(MAX_CAPTURE_RETRY_MS)
        if (failures == TELL_AFTER) {
            onStuck()
            LiveStats.error("Android no entrega la imagen del juego")
        }
        if (failures >= TELL_AFTER) problem = "Android no entrega la imagen del juego. Se sigue intentando."
        return wait
    }

    private fun retryDelay(): Long {
        failures++
        return (Prefs(service).lookMs * 2 shl (failures - 1).coerceAtMost(5)).coerceAtMost(MAX_RETRY_MS)
    }

    /** Dónde nació el error. En el APK los nombres van acortados: se descifran con su mapa (`scripts/retrace.sh`). */
    private fun origin(e: Throwable) = e.stackTrace
        .filterNot { f -> SYSTEM.any(f.className::startsWith) }.take(3)
        .joinToString(" < ") { "${it.className.removePrefix("com.yumikata.app.")}.${it.methodName}:${it.lineNumber}" }.ifEmpty { "Android" }

    /** Cancel the in-flight/parked job without scheduling a successor. */
    fun cancelCurrent() {
        cancelled = currentJob
        currentJob?.cancel()
    }

    /** Arm the force flag: the next park is a pass-through and the owner's
     *  next [consumeForce] reads true. */
    fun forceNext() {
        forceNextCycle = true
    }

    /** Read-and-clear the force flag. The owner calls this at its real
     *  capture attempt — after its early-return guards — so those returns
     *  can't eat a force set by dismiss/refresh during a hold. */
    fun consumeForce(): Boolean {
        val forced = forceNextCycle
        forceNextCycle = false
        return forced
    }

    fun inInputBurst(): Boolean = SystemClock.uptimeMillis() < inputBurstUntilMs

    /** Cuánto esperar antes de la siguiente mirada: menos si se acaba de pulsar algo. */
    fun pace(): Long {
        val interval = Prefs(service).lookMs
        return when {
            SystemClock.uptimeMillis() < closeWatchUntilMs -> LookGate.STEP_MS
            inInputBurst() -> maxOf(source()?.minCaptureIntervalMs ?: 500L, interval / 2)
            else -> interval
        }
    }

    /** Disarm the input burst (mode state reset). */
    fun resetInputBurst() {
        inputBurstUntilMs = 0L
        closeWatchUntilMs = 0L
    }

    /**
     * Se pulsó o se tocó algo: es probable que la pantalla cambie, así que se mira antes y más seguido. Solo se
     * mira: no se oculta nada, no se obliga a leer y no se interrumpe lo que esté en marcha, para que una ráfaga
     * de pulsaciones no deje al juego sin traducir ni a la consola leyendo sin parar.
     */
    fun onGameInput() {
        val now = SystemClock.uptimeMillis()
        LiveStats.input(now)
        inputBurstUntilMs = now + PinholeCalibration.INPUT_BURST_MS
        // Andar con la cruceta también es pulsar: la vigilancia más seguida no se renueva con cada pulsación.
        if (now - closeWatchUntilMs >= CLOSE_WATCH_REST_MS) closeWatchUntilMs = now + CLOSE_WATCH_MS
        recheckNext = true
        if (busy || kicked || !firstCycleGateRan) return
        kicked = true
        cancelCurrent()
        scheduleNext(KICK_MS)
    }

    private suspend fun awaitCycleReason() {
        val recheck = recheckNext
        recheckNext = false
        val signal = source()?.deliverySignal
        if (signal == null) {
            if (parkDeadlineMs()?.let { it <= SystemClock.uptimeMillis() } == true) forceNextCycle = true
            return
        }
        while (!forceNextCycle && !recheck && !service.livePausedOn(displayId) &&
            signal.seqNow() <= signal.lastServedSeq
        ) {
            val forced = parkDeadlineMs()
            val deadline = listOfNotNull(forced, recheckAtMs()).minOrNull()
            val remainingMs = if (deadline == null) null
            else deadline - SystemClock.uptimeMillis()
            if (remainingMs != null && remainingMs <= 0) {
                if (deadline == forced) forceNextCycle = true
                break
            }
            // Aunque nadie avise, de vez en cuando se mira: cuesta una comparación y un aviso perdido no deja
            // la sesión parada para siempre.
            withTimeoutOrNull(remainingMs ?: MAX_PARK_MS) { signal.awaitSeqAfter(signal.lastServedSeq) }
                ?: if (remainingMs == null) return else Unit
        }
    }

    private companion object {
        /** Lo que tarda un juego en empezar a responder a un botón. */
        const val KICK_MS = 60L
        const val CLOSE_WATCH_MS = 600L
        const val CLOSE_WATCH_REST_MS = 1_200L
        const val MAX_WAIT_PREVIOUS_MS = 5_000L
        const val MAX_RETRY_MS = 15_000L
        const val MAX_CAPTURE_RETRY_MS = 4_000L
        const val MAX_PARK_MS = 60_000L
        const val BLOCKED_MS = 1_000L
        val SYSTEM = listOf("java.", "javax.", "android.", "androidx.", "com.android.", "dalvik.", "kotlin.", "kotlinx.", "_COROUTINE.")

        /** Fallos seguidos a partir de los que se le dice a la persona. */
        const val TELL_AFTER = 3
    }
}
