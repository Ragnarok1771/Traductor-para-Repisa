package com.yumikata.app.translation

/**
 * Backends that participate in the waterfall's skip-when-down policy.
 * When the provider signals it's unavailable (429 rate limit, 456
 * monthly quota, OpenAI `insufficient_quota`, persistent network
 * failure), the backend records a future `retryAt` timestamp via its
 * own [com.yumikata.app.translation.CooldownState] and the registry
 * waterfall skips this backend in [TranslationBackendRegistry.translate]
 * / [TranslationBackendRegistry.translateBatch] until then.
 *
 * Auth failures (401/403) are NOT cooldown — they stay on the existing
 * "Invalid Key" path because the user has to fix something, not wait.
 *
 * Implementations are pair-agnostic singletons (same as
 * [TranslationBackend]); the state machine lives in [CooldownState]
 * which mirrors to SharedPreferences so a future `retryAt` survives
 * process restarts (no wasted call on every cold launch).
 */
interface Cooldownable {
    /** The epoch-ms timestamp until which the waterfall should skip
     *  this backend, or null when the backend is ready. The registry
     *  checks `it > System.currentTimeMillis()`. */
    fun unavailableUntil(): Long?

    /** Short human-readable reason for the current cooldown
     *  ("Rate limited", "Billing exhausted", "Monthly quota used", etc.).
     *  Returned alongside [unavailableUntil] for the Settings renderer;
     *  null when [unavailableUntil] is null. */
    fun unavailableDescription(): String?

    /** Typed cause of the current cooldown, for user-facing message
     *  selection (the description above is hardcoded English and must
     *  never reach localized UI). Null when [unavailableUntil] is null
     *  or the implementation predates cause tracking; consumers treat
     *  null as the transient class. */
    fun unavailableCause(): CooldownCause? = null

    /** Called by [TranslationBackendRegistry] when this backend wins
     *  the waterfall. [attemptStartedAtMs] is the epoch-ms time at
     *  which the registry began the winning translate call. The
     *  implementation MUST refuse to clear a cooldown whose `setAt`
     *  is newer than [attemptStartedAtMs] — otherwise a stale
     *  in-flight success from a parallel waterfall pass could erase a
     *  cooldown recorded by a later failure. Idempotent for the
     *  already-clean case. */
    fun recordSuccess(attemptStartedAtMs: Long)

    /** The device regained a network (fanned out by
     *  [TranslationBackendRegistry.onConnectivityRestored] from
     *  [com.yumikata.app.net.NetworkConnectivity]). A connection failure
     *  describes the device, not the provider, so the implementation drops
     *  an active [CooldownCause.CONNECTION_FAILED] cooldown together with
     *  the network ladder's rung and the forgiven-first-failure tracker,
     *  and leaves rate-limit / server-error / quota / billing cooldowns
     *  alone. Returns true when an active cooldown was cleared (the
     *  registry names the backend in its forensics log). Called off the
     *  main thread, from the ConnectivityManager callback. */
    fun onConnectivityRestored(): Boolean

    /** Clean slate on a user gesture that means "try it again now": the
     *  services-page toggle, a credentials change, deletion. Drops the
     *  active cooldown whatever its cause and resets both ladders. A
     *  quota / billing cooldown reset this way costs one re-probe that
     *  records the same state again, which is the price of honouring
     *  the gesture. */
    fun resetCooldown()
}

/**
 * Backends that can translate a list of strings in ONE remote call.
 * Implementations are smart-cast at call sites (`backend as? BatchTranslator`).
 *
 * Motivated by real-world rate-limit thrashing on parallel fan-out:
 * Gemini's free tier throttles simultaneous requests so a 2-group
 * screen capture often loses ~half its translations to 429s when both
 * fire at once. Batching means one HTTP request → one rate-limit slot
 * → all groups complete together.
 *
 * **All-or-nothing contract.** Implementations MUST return a list whose
 * size equals [texts] and whose order matches it. Any deviation
 * (response parse failure, size mismatch, blank elements where a real
 * result is required, oversize input, HTTP error) MUST throw — the
 * registry catches the throw as "this backend failed for this batch"
 * and falls to the next backend with the full input list. Partial
 * results are not represented; callers depend on positional ordering.
 *
 * **Cancellation.** [CancellationException] from the HTTP call MUST be
 * re-thrown without wrapping, matching the existing single-text
 * [TranslationBackend.translate] contract.
 */
interface BatchTranslator {
    suspend fun translateBatch(
        texts: List<String>,
        source: String,
        target: String,
    ): List<String>
}

/**
 * Thrown by [BatchTranslator] implementations when the remote response
 * could not be parsed in the expected shape, when the returned list
 * length does not match the request, or when a structural input
 * constraint is violated (e.g. DeepL's 50-string cap). The registry
 * catches this and retries the texts one at a time on the same backend
 * ([TranslationBackendRegistry.translateBatch]), so it is not a failure of
 * the pass by itself; classified as [BackendFailureKind.BAD_RESPONSE] in
 * case one ever ends a call. [serverAnswered] is false only for a refusal
 * before anything was sent (DeepL's cap); every other throw follows a
 * reply, which proves the service's server was reached
 * ([OnlineAttempt.reachedServer]).
 */
class BatchParseException(
    message: String,
    cause: Throwable? = null,
    override val serverAnswered: Boolean = true,
) : java.io.IOException(message, cause), ClassifiedFailure {
    override val failure = BackendFailure(BackendFailureKind.BAD_RESPONSE)
}

/**
 * Thrown by translation backends when a response is deliberately
 * rejected for a non-transport reason — HTTP 4xx the user has to fix
 * (bad model id, malformed request), a 5xx, a structurally empty
 * response body, or a missing required field. The cooldown layer's
 * outer IOException catch keys off the type to skip recordNetworkFailure
 * for these throws; only OkHttp-originated connection failures advance
 * the network ladder.
 *
 * [failure] is required, not defaulted: every throw site states what went
 * wrong, because the translation-error pill words it for the user and a
 * default would silently mislabel any site that forgot.
 *
 * Subclass of [java.io.IOException] so the registry's existing
 * fall-through-to-next-backend behaviour still applies — the
 * registry doesn't need to know the difference.
 */
class StructuralFailureException(
    message: String,
    override val failure: BackendFailure,
    cause: Throwable? = null,
    /** False for a refusal made before any request went out
     *  ([ClassifiedFailure.serverAnswered]); the default, true, is every
     *  refusal a reply earned. */
    override val serverAnswered: Boolean = true,
) : java.io.IOException(message, cause), ClassifiedFailure

/**
 * Thrown by [TranslationBackendRegistry.translateWith] when the one service
 * the user picked did not translate every text. [backend] is that service
 * (null when it is no longer registered) and [cause] what it threw, the
 * failure to tell the user about; null when nothing was sent (the service
 * gone, or not set up for the pair).
 */
class ChosenServiceFailedException(
    val backend: TranslationBackend?,
    cause: Throwable?,
) : Exception("The chosen service did not translate", cause)
