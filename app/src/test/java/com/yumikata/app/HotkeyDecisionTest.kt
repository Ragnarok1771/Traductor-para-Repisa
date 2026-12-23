package com.yumikata.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HotkeyDecisionTest {

    // The pure machine is trigger-agnostic, so most cases use the HOLD
    // assignments; dedicated cases below cover TAP and mixed hold/tap shadowing.
    private val TRANSLATION = HotkeyAssignment.TRANSLATION_HOLD

    private fun combo(assignment: HotkeyAssignment, vararg keys: Int) =
        HotkeyCombo(keys.toSet(), assignment)

    // ── Baseline / no-op cases ─────────────────────────────────────────

    @Test
    fun `no combos configured returns NoChange regardless of held keys`() {
        val action = decideHotkeyAction(
            held = setOf(1, 2, 3),
            state = HotkeyState(active = null, pending = null),
            combos = emptyList(),
        )
        assertEquals(HotkeyAction.NoChange, action)
    }

    // ── Immediate activation (no shadowing) ────────────────────────────

    @Test
    fun `single non-shadowed combo fully held activates immediately`() {
        val action = decideHotkeyAction(
            held = setOf(1),
            state = HotkeyState(null, null),
            combos = listOf(combo(TRANSLATION, 1)),
        )
        assertEquals(HotkeyAction.ActivateNow(TRANSLATION), action)
    }

    // ── Deferred activation (shadowed combos) ──────────────────────────

    // ── Pending → superset transitions ─────────────────────────────────

    @Test
    fun `pending subset TAP — combo released before window expires — fires the tap`() {
        // Codex adversarial-review finding (no-ship): A bound to a TAP, A+B to a
        // larger combo. Pressing A defers it (shadowed by A+B); releasing before
        // the 60ms window must still TOGGLE. A tap-to-toggle hotkey that happens
        // to overlap a larger combo cannot be silently dropped on a quick tap —
        // and unlike a HOLD (above), there is no preview to spuriously flash.
        val action = decideHotkeyAction(
            held = emptySet(),
            state = HotkeyState(active = null, pending = HotkeyAssignment.TRANSLATION_TAP),
            combos = listOf(
                combo(HotkeyAssignment.TRANSLATION_TAP, 1),
                combo(HotkeyAssignment.TRANSLATION_HOLD, 1, 2),
            ),
        )
        assertEquals(HotkeyAction.ActivateNow(HotkeyAssignment.TRANSLATION_TAP), action)
    }

    // ── Active combo release ───────────────────────────────────────────

    @Test
    fun `active combo fully released returns Release`() {
        val action = decideHotkeyAction(
            held = emptySet(),
            state = HotkeyState(active = TRANSLATION, pending = null),
            combos = listOf(combo(TRANSLATION, 1)),
        )
        assertEquals(HotkeyAction.Release, action)
    }

    // ── "Extra" held keys ──────────────────────────────────────────────

    @Test
    fun `extra held keys do not prevent matching a configured combo`() {
        // User holds an unrelated key plus the TRANSLATION combo.
        val action = decideHotkeyAction(
            held = setOf(1, 99),
            state = HotkeyState(null, null),
            combos = listOf(combo(TRANSLATION, 1)),
        )
        assertEquals(HotkeyAction.ActivateNow(TRANSLATION), action)
    }

    // ── Tap combos + mixed hold/tap shadowing ──────────────────────────

    @Test
    fun `tap combo flows through identically — activates immediately`() {
        val action = decideHotkeyAction(
            held = setOf(5),
            state = HotkeyState(null, null),
            combos = listOf(combo(HotkeyAssignment.TRANSLATION_TAP, 5)),
        )
        assertEquals(HotkeyAction.ActivateNow(HotkeyAssignment.TRANSLATION_TAP), action)
    }

    // ── Reachability gate ──────────────────────────────────────────────

    @Test
    fun `unreachable with no active combo and no pending suppresses activation`() {
        // Icon hidden, app backgrounded, user presses a hotkey. Should
        // drop the event rather than fire a ghost overlay.
        val action = decideHotkeyAction(
            held = setOf(1),
            state = HotkeyState(active = null, pending = null),
            combos = listOf(combo(TRANSLATION, 1)),
            reachable = false,
        )
        assertEquals(HotkeyAction.NoChange, action)
    }

    @Test
    fun `unreachable with empty held and no state returns NoChange`() {
        val action = decideHotkeyAction(
            held = emptySet(),
            state = HotkeyState(active = null, pending = null),
            combos = listOf(combo(TRANSLATION, 1)),
            reachable = false,
        )
        assertEquals(HotkeyAction.NoChange, action)
    }

    // ── Same key bound to both Hold and Tap (instant hold + tap-on-release) ──

    @Test
    fun `a key bound to both hold and tap resolves to the hold on press`() {
        // Load-bearing for "instant hold": the hold preview must win combo
        // resolution so it shows immediately; the tap fires later, on a quick
        // release (see tapOnQuickRelease). Holds are listed first so the
        // same-size tie breaks to them.
        val action = decideHotkeyAction(
            held = setOf(1),
            state = HotkeyState(null, null),
            combos = listOf(
                combo(HotkeyAssignment.TRANSLATION_HOLD, 1),
                combo(HotkeyAssignment.TRANSLATION_TAP, 1),
            ),
        )
        assertEquals(HotkeyAction.ActivateNow(HotkeyAssignment.TRANSLATION_HOLD), action)
    }

    @Test
    fun `quick release of a shared key fires the same-key tap`() {
        val tap = tapOnQuickRelease(
            releasedHold = HotkeyAssignment.TRANSLATION_HOLD,
            heldDurationMs = 120,
            thresholdMs = 350,
            combos = listOf(
                combo(HotkeyAssignment.TRANSLATION_HOLD, 1),
                combo(HotkeyAssignment.TRANSLATION_TAP, 1),
            ),
        )
        assertEquals(HotkeyAssignment.TRANSLATION_TAP, tap)
    }

    @Test
    fun `long press of a shared key does not fire the tap`() {
        val tap = tapOnQuickRelease(
            releasedHold = HotkeyAssignment.TRANSLATION_HOLD,
            heldDurationMs = 900,
            thresholdMs = 350,
            combos = listOf(
                combo(HotkeyAssignment.TRANSLATION_HOLD, 1),
                combo(HotkeyAssignment.TRANSLATION_TAP, 1),
            ),
        )
        assertEquals(null, tap)
    }

    @Test
    fun `release exactly at the threshold is a pure hold`() {
        // Boundary: thresholdMs is exclusive — at the threshold it's a hold.
        val tap = tapOnQuickRelease(
            releasedHold = HotkeyAssignment.TRANSLATION_HOLD,
            heldDurationMs = 350,
            thresholdMs = 350,
            combos = listOf(
                combo(HotkeyAssignment.TRANSLATION_HOLD, 1),
                combo(HotkeyAssignment.TRANSLATION_TAP, 1),
            ),
        )
        assertEquals(null, tap)
    }

    @Test
    fun `quick release with no tap on the same key fires nothing`() {
        // Hold-only key: a quick release is just a short hold, not a tap.
        val tap = tapOnQuickRelease(
            releasedHold = HotkeyAssignment.TRANSLATION_HOLD,
            heldDurationMs = 100,
            thresholdMs = 350,
            combos = listOf(
                combo(HotkeyAssignment.TRANSLATION_HOLD, 1),
                combo(HotkeyAssignment.TRANSLATION_TAP, 9), // tap is on a different key
            ),
        )
        assertEquals(null, tap)
    }

    @Test
    fun `tapOnQuickRelease ignores a released tap assignment`() {
        // Defensive: only a released HOLD can trigger a tap-on-release.
        val tap = tapOnQuickRelease(
            releasedHold = HotkeyAssignment.TRANSLATION_TAP,
            heldDurationMs = 50,
            thresholdMs = 350,
            combos = listOf(combo(HotkeyAssignment.TRANSLATION_TAP, 1)),
        )
        assertEquals(null, tap)
    }

    // ── buildHotkeyCombos: reading-hint gating ─────────────────────────

    // ── shouldLatchActive (quick-release tap must not latch) ───────────

    @Test
    fun `shouldLatchActive latches while the combo keys are held`() {
        // On-press tap / hold: keys still down, so a key-up must release it.
        assertTrue(shouldLatchActive(activatedKeys = setOf(1, 2), heldKeys = setOf(1, 2, 3)))
    }

    @Test
    fun `shouldLatchActive does not latch when the keys are already released`() {
        // The quick-release tap: keys are up at activation, nothing to release —
        // latching would swallow an immediate re-tap as "still active".
        assertFalse(shouldLatchActive(activatedKeys = setOf(1), heldKeys = emptySet()))
    }

    @Test
    fun `shouldLatchActive does not latch a partially-held combo`() {
        assertFalse(shouldLatchActive(activatedKeys = setOf(1, 2), heldKeys = setOf(1)))
    }

    @Test
    fun `shouldLatchActive does not latch an empty combo`() {
        assertFalse(shouldLatchActive(activatedKeys = emptySet(), heldKeys = setOf(1)))
    }
}
