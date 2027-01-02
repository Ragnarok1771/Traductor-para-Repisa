package com.yumikata.app

import android.view.InputDevice
import android.view.KeyEvent

/**
 * Pure decision logic for hotkey combo detection. Extracted from
 * [PlayTranslateAccessibilityService.checkHotkeyCombos] so the state machine
 * can be unit-tested without mocking the accessibility service.
 *
 * The problem this solves: if the user binds both `A` and `A+B`, pressing
 * them together can briefly look like "A alone" for a few ms before `B`
 * arrives, causing the wrong combo to fire. The fix is to defer any combo
 * that is a proper subset of another configured combo (a "shadowed" combo)
 * by a short window, giving the chord a chance to complete before we
 * commit. Combos that aren't shadowed fire immediately — zero latency.
 *
 * The machine is agnostic to a combo's [HotkeyTrigger]: HOLD and TAP combos
 * flow through identically (activate on press, "release" on key-up). The
 * trigger only changes what the *caller* does on activation/release — a HOLD
 * shows a momentary overlay preview, a TAP runs its action once (toggling the
 * persistent auto session, say) — so the shadowing window must consider every
 * binding together (a TAP combo can shadow a HOLD combo and vice-versa).
 *
 * The input-source policy below lives here for the same reason. Only
 * compile-time `InputDevice.SOURCE_*` constants are referenced, so the file
 * stays unit-testable on a plain JVM.
 */

// ── Input-source policy ────────────────────────────────────────────────

/**
 * Whether key events from [source] may drive a hotkey combo.
 *
 * Deliberately wider than [isGameInputSource]: a hotkey press is something the
 * user chose to do, so any button-style device qualifies — a controller, a
 * handheld's built-in pad, or a plain keyboard (USB / Bluetooth, or a PC
 * driving the phone over a HID bridge). Keyboards were excluded for years
 * because a single gate served both this role and the gameplay-interaction
 * signal, and admitting them there would have made ordinary typing read as
 * "the player is using the controls".
 *
 * This is the whole eligibility rule. Binding a key that types is *permitted*
 * and only warned about at setup (see [comboTakesTypingKey]) — matching how
 * GameSentenceMiner and LunaTranslator both behave, where any key may be bound
 * and the tool steers rather than refuses.
 * [PlayTranslateAccessibilityService.isHotkeyEligible] is the single site that
 * composes it with the gamepad-*keycode* escape hatch for controllers whose
 * source mask advertises neither bit, so hotkey *capture* (the setup dialog)
 * and hotkey *dispatch* cannot drift apart. A binding the user is allowed to
 * record is exactly a binding that can fire.
 */
fun isHotkeySource(source: Int): Boolean =
    isGameInputSource(source) || isKeyboardSource(source)

/**
 * Whether [source] can produce text. Exactly the `SOURCE_KEYBOARD` bit, which
 * is what Android sets for any device with keys — including controllers, which
 * commonly report `GAMEPAD | DPAD | KEYBOARD` (0x701). Which is why the typing
 * warning is decided per *keycode* rather than per device: a controller's
 * buttons produce no glyph, so a 0x701 handheld never trips it.
 */
fun isKeyboardSource(source: Int): Boolean =
    source hasSource InputDevice.SOURCE_KEYBOARD

// ── Typing-collision warning ───────────────────────────────────────────

/**
 * Modifiers that make a combo a *command* rather than text, identified by
 * keycode — the same form a binding is stored in, so the warning shown at
 * setup and the combo that was saved are decided from identical data. (Meta
 * state would be the other option and is worse: it needs normalizing across
 * directional bits, and injected input may carry the aggregate bits without
 * the directional ones.)
 *
 * Two deliberate absences:
 *  - **Shift**, a text modifier. Shift+T still types a letter.
 *  - **Right Alt**, which is AltGr on most layouts and types too: of the 46
 *    layouts Android ships in InputDevices.apk, 40 give it text meaning (all
 *    but US English, Dvorak, Colemak, Workman, Arabic and Persian). German
 *    AltGr+E is €, AltGr+Q is @. Microsoft's own guidance is to keep shortcuts
 *    away from AltGr rather than try to detect it; excluding the keycode is
 *    that advice applied. Costs US-layout users a modifier they rarely reach
 *    for, and only costs them an unnecessary warning at that.
 */
val COMMAND_MODIFIER_KEYCODES: Set<Int> = setOf(
    KeyEvent.KEYCODE_CTRL_LEFT,
    KeyEvent.KEYCODE_CTRL_RIGHT,
    KeyEvent.KEYCODE_META_LEFT,
    KeyEvent.KEYCODE_META_RIGHT,
    KeyEvent.KEYCODE_ALT_LEFT,
)

/**
 * Whether binding [heldKeys] would take a key away from typing — true when the
 * combo includes a key that types ([typingKeys], the subset the caller found
 * to produce a character) and carries no command modifier to distinguish it.
 *
 * Advisory only. The user may bind it anyway; this decides whether to say so.
 */
fun comboTakesTypingKey(heldKeys: Set<Int>, typingKeys: Set<Int>): Boolean =
    typingKeys.isNotEmpty() && heldKeys.none { it in COMMAND_MODIFIER_KEYCODES }

/**
 * Whether key events from [source] count as *gameplay* input — the signal that
 * the user is actively working the controls, which invalidates live-mode
 * overlays and suppresses presentation while a button is down.
 *
 * Held to controller-style sources on purpose. Typing is not that signal: a
 * keyboard here would tear down live overlays on every keystroke of a game
 * chat message or an IME composition.
 */
fun isSystemKey(keyCode: Int): Boolean = keyCode in SYSTEM_KEYS

/** Las que atiende Android y no el juego: encender, volumen, captura de pantalla, recientes. */
private val SYSTEM_KEYS = setOf(
    KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
    KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_SLEEP, KeyEvent.KEYCODE_WAKEUP, KeyEvent.KEYCODE_APP_SWITCH, KeyEvent.KEYCODE_SYSRQ,
    KeyEvent.KEYCODE_ASSIST, KeyEvent.KEYCODE_NOTIFICATION, KeyEvent.KEYCODE_BRIGHTNESS_UP, KeyEvent.KEYCODE_BRIGHTNESS_DOWN,
    // Las de KeyEvent.isMediaSessionKey, que antes de Android 12 no existe.
    KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MUTE,
    KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
    KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_RECORD, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
)

fun isGameInputSource(source: Int): Boolean =
    source hasSource InputDevice.SOURCE_GAMEPAD || source hasSource InputDevice.SOURCE_DPAD

/**
 * Bitmask test: [this] carries every bit of [mask]. The source constants are
 * composites that overlap — SOURCE_KEYBOARD (0x101), SOURCE_DPAD (0x201) and
 * SOURCE_GAMEPAD (0x401) all include SOURCE_CLASS_BUTTON (0x1) — so a bare
 * `and mask != 0` would match any of them against any other.
 */
private infix fun Int.hasSource(mask: Int): Boolean = this and mask == mask

/** How a hotkey combo is triggered. */
enum class HotkeyTrigger { HOLD, TAP }

/** Lo que puede hacer un atajo físico. El orden no importa: gana la
 *  combinación más larga que esté pulsada. */
enum class HotkeyAssignment(val trigger: HotkeyTrigger) {
    /** Mantener pulsado: traduce mientras se sostiene. */
    TRANSLATION_HOLD(HotkeyTrigger.HOLD),
    /** Pulsar: inicia o pausa la traducción en vivo. */
    TRANSLATION_TAP(HotkeyTrigger.TAP),
    /** Pulsar: una única captura. */
    CAPTURE_TAP(HotkeyTrigger.TAP),
}

/** A configured hotkey: a set of keycodes bound to an [assignment]. */
data class HotkeyCombo(
    val keys: Set<Int>,
    val assignment: HotkeyAssignment,
)

/** Parse a stored combo ("keyCode+keyCode") into a key-set. Blank = empty. */
fun parseHotkeyCombo(stored: String): Set<Int> {
    if (stored.isBlank()) return emptySet()
    return stored.split("+").mapNotNull { it.toIntOrNull() }.toSet()
}

/** Combinaciones configuradas; las vacías se descartan. */
fun buildHotkeyCombos(
    translationHold: String,
    translationTap: String,
    captureTap: String,
): List<HotkeyCombo> = listOf(
    HotkeyCombo(parseHotkeyCombo(translationHold), HotkeyAssignment.TRANSLATION_HOLD),
    HotkeyCombo(parseHotkeyCombo(translationTap), HotkeyAssignment.TRANSLATION_TAP),
    HotkeyCombo(parseHotkeyCombo(captureTap), HotkeyAssignment.CAPTURE_TAP),
).filter { it.keys.isNotEmpty() }

/** Snapshot of mutable hotkey state, used as input to [decideHotkeyAction]. */
data class HotkeyState(
    val active: HotkeyAssignment?,
    val pending: HotkeyAssignment?,
)

/** Action the caller should apply after calling [decideHotkeyAction]. */
sealed class HotkeyAction {
    /** No state transition — nothing to do. */
    object NoChange : HotkeyAction()

    /** Activate [assignment] immediately. Any pending activation should be cancelled. */
    data class ActivateNow(val assignment: HotkeyAssignment) : HotkeyAction()

    /**
     * Defer activation of [assignment] by the combo window. Any prior pending
     * activation should be cancelled and a new deferred activation scheduled.
     */
    data class DeferActivation(val assignment: HotkeyAssignment) : HotkeyAction()

    /** The currently active combo was released. Fire release and clear state. */
    object Release : HotkeyAction()

    /** The pending combo was released before the window expired. Clear pending. */
    object ClearPending : HotkeyAction()
}

/**
 * Decide what action the hotkey state machine should take given the current
 * set of held keycodes, current state, and configured combos.
 *
 * Design notes:
 * - Active combos are not upgraded to larger combos while held. Once `A+B`
 *   has activated, pressing an extra `C` (even if `A+B+C` is configured)
 *   does not swap assignments — the user must release and re-press to change.
 * - A "shadowed" combo (proper subset of another configured combo) is
 *   always deferred. Non-shadowed combos fire immediately.
 * - When a combo is pending and a larger combo subsequently becomes fully
 *   held, the pending combo is superseded by the larger one, which itself
 *   is either activated immediately or re-deferred depending on whether it
 *   is also shadowed.
 * - If [reachable] is false (the user has no visible indication the app is
 *   listening — icon hidden and app backgrounded), new activations are
 *   suppressed. Release of an already-active combo still flows through so
 *   state cannot latch across a gate closure.
 */
fun decideHotkeyAction(
    held: Set<Int>,
    state: HotkeyState,
    combos: List<HotkeyCombo>,
    reachable: Boolean = true,
): HotkeyAction {
    // 0. Gate: if the user can't see the app and no combo is currently
    //    active, ignore new presses. A pending activation must be cleared
    //    so the deferred runnable does not fire into empty space. An
    //    already-active combo is allowed to flow through so it can release
    //    cleanly — otherwise state would latch until the service restarts.
    if (!reachable && state.active == null) {
        return if (state.pending != null) HotkeyAction.ClearPending
            else HotkeyAction.NoChange
    }

    // 1. If a combo is already active, only check whether it is still held.
    //    We deliberately do not upgrade to a larger combo mid-hold.
    state.active?.let { active ->
        val activeCombo = combos.firstOrNull { it.assignment == active }
        return if (activeCombo == null || !held.containsAll(activeCombo.keys)) {
            HotkeyAction.Release
        } else {
            HotkeyAction.NoChange
        }
    }

    // 2. Find the longest configured combo currently satisfied by held keys.
    val best = combos
        .filter { it.keys.isNotEmpty() && held.containsAll(it.keys) }
        .maxByOrNull { it.keys.size }

    // 3. If a combo is pending, either keep waiting, supersede it with a
    //    larger match, or clear it if the user released.
    state.pending?.let { pending ->
        if (best == null) {
            // Pending combo is no longer fully held — released before the
            // window expired. A HOLD is swallowed (a brief subset press must
            // not flash a preview); a TAP is exactly a quick tap of a shadowed
            // combo and must still fire its toggle rather than be dropped.
            return if (pending.trigger == HotkeyTrigger.TAP) {
                HotkeyAction.ActivateNow(pending)
            } else {
                HotkeyAction.ClearPending
            }
        }
        if (best.assignment == pending) {
            // Same pending combo is still the best match. Let the timer tick.
            return HotkeyAction.NoChange
        }
        // A larger combo is now matched. Supersede the pending one.
        return if (isShadowed(best, combos)) {
            HotkeyAction.DeferActivation(best.assignment)
        } else {
            HotkeyAction.ActivateNow(best.assignment)
        }
    }

    // 4. No active, no pending. If a combo now matches, activate or defer.
    if (best == null) return HotkeyAction.NoChange
    return if (isShadowed(best, combos)) {
        HotkeyAction.DeferActivation(best.assignment)
    } else {
        HotkeyAction.ActivateNow(best.assignment)
    }
}

/**
 * True if [combo] is a proper subset of any other combo in [all]. A shadowed
 * combo cannot fire immediately: we must wait for the detection window to
 * see whether the user is building toward its superset. Self-comparison is
 * harmless — a set cannot be strictly larger than itself.
 */
private fun isShadowed(combo: HotkeyCombo, all: List<HotkeyCombo>): Boolean {
    return all.any { other ->
        other.keys.size > combo.keys.size && other.keys.containsAll(combo.keys)
    }
}

/**
 * "Instant hold, tap on quick release" — lets the user bind the *same* key
 * combo to both a HOLD and a TAP action.
 *
 * When a key-set carries both, [decideHotkeyAction] resolves it to the HOLD
 * (holds are listed first, so `maxByOrNull` ties break to them), and its
 * preview shows immediately on press. This decides what the *release* does:
 * if the press was brief — held under [thresholdMs] — and a TAP shares the
 * released hold's exact key-set, the release also fires that TAP (so a quick
 * tap toggles auto, with the preview only flashing). A longer press is a pure
 * hold and returns null.
 *
 * Pure so the tap/hold-on-one-button timing is unit-testable without the
 * accessibility service.
 *
 * @param releasedHold the assignment whose hold preview just ended.
 * @param heldDurationMs how long that hold was active before release.
 * @param thresholdMs the longest press that still counts as a tap.
 * @param combos the currently-configured combos (empty key-sets filtered out).
 * @return the TAP assignment to fire, or null to leave it a pure hold.
 */
fun tapOnQuickRelease(
    releasedHold: HotkeyAssignment,
    heldDurationMs: Long,
    thresholdMs: Long,
    combos: List<HotkeyCombo>,
): HotkeyAssignment? {
    if (releasedHold.trigger != HotkeyTrigger.HOLD) return null
    if (heldDurationMs >= thresholdMs) return null
    val holdKeys = combos.firstOrNull { it.assignment == releasedHold }?.keys
    if (holdKeys.isNullOrEmpty()) return null
    return combos.firstOrNull {
        it.assignment.trigger == HotkeyTrigger.TAP && it.keys == holdKeys
    }?.assignment
}

/**
 * Whether a just-activated combo should be tracked as the "active" assignment
 * so a later key-up releases it. True only while its keys are still held.
 *
 * A tap fired on quick-release of a shadowed combo (its keys already up — see
 * the pending-TAP branch of [decideHotkeyAction]) has nothing left to release;
 * latching it would make an immediate re-tap of the same key look like the
 * combo is "still active" and get swallowed. Holds and on-press taps activate
 * while their keys are down, so they latch normally.
 */
fun shouldLatchActive(activatedKeys: Set<Int>, heldKeys: Set<Int>): Boolean =
    activatedKeys.isNotEmpty() && heldKeys.containsAll(activatedKeys)
