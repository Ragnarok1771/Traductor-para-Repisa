package com.yumikata.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.View
import android.view.WindowManager
import com.yumikata.app.capture.CaptureBackendResolver
import com.yumikata.app.overlay.OverlayEnvironment
import com.yumikata.app.overlay.OverlayHost
import com.yumikata.app.overlay.OverlayPlacement
import com.yumikata.app.overlay.OwnWindows
import com.yumikata.app.translation.TranslationError
import com.yumikata.app.ui.GrowthLimits
import com.yumikata.app.ui.OverlayRenderConfig
import com.yumikata.app.ui.TextBox
import com.yumikata.app.ui.TranslationErrorPills
import com.yumikata.app.ui.TranslationOverlayView
import kotlin.math.roundToInt

private const val TAG = "OverlayUiController"

/**
 * Lo único que Traductor dibuja sobre el juego: los recuadros traducidos, el
 * contorno y el editor de región, y los avisos breves. No hay botón flotante:
 * los controles viven en la pantalla inferior, en la notificación, en los
 * atajos físicos y en el mosaico de ajustes rápidos.
 *
 * El servicio de accesibilidad y [CaptureService] tienen cada uno su instancia;
 * la activa se obtiene con `CaptureBackendResolver.activeOverlayUi`. Solo hilo
 * principal.
 */
class OverlayUiController(
    private val context: Context,
    private val overlayHost: OverlayHost,
) {
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}

        override fun onDisplayRemoved(displayId: Int) {
            hideTranslationOverlayForDisplay(displayId)
            if (pillDisplayId == displayId) hideNoTextPill()
        }

        override fun onDisplayChanged(displayId: Int) {
            dropResizedTranslationOverlay(displayId)
            overlayHost.onDisplayChanged(displayId)
        }
    }

    fun attach() {
        displayManager.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
    }

    private val displayManager: DisplayManager
        get() = context.applicationContext.getSystemService(DisplayManager::class.java)

    /**
     * One display's translation overlay: a single full-screen
     * [TranslationOverlayView] window. Boxes that pinhole detection flags
     * as changed are removed and re-OCR'd on the next cycle (no smooth-
     * transition buffer — see [docs/dirty-overlay-archived-design.md] for
     * the prior two-window design and why it was retired).
     */
    private val translationOverlayHandles: MutableMap<Int, TranslationOverlayView> = mutableMapOf()

    /** Translation overlay view for [displayId], or null. */
    fun translationOverlayForDisplay(displayId: Int): TranslationOverlayView? =
        translationOverlayHandles[displayId]

    /** True iff [displayId] currently has a translation overlay. */
    fun hasTranslationOverlay(displayId: Int): Boolean =
        translationOverlayHandles.containsKey(displayId)

    /** Screen rects of the overlay's text-box children on [displayId]
     *  — pinhole detection samples these for change detection. */
    fun boxScreenRects(displayId: Int): List<Rect> =
        translationOverlayHandles[displayId]?.getChildScreenRects() ?: emptyList()

    /** Drawn footprints of the overlay's text-box children on [displayId]
     *  (rect + rotation + laid-out dims) — the outside gate's exclusion
     *  channel. Same child order as [boxScreenRects]. */
    fun boxFootprints(displayId: Int): List<com.yumikata.app.ui.TranslationOverlayView.ChildFootprint> =
        translationOverlayHandles[displayId]?.getChildFootprints() ?: emptyList()

    /** Display size cached on the overlay window (the view's dimensions
     *  match the display because the window is MATCH_PARENT). Returns null
     *  when no overlay is registered. */
    fun translationOverlayDisplaySize(displayId: Int): Point? {
        val view = translationOverlayHandles[displayId] ?: return null
        if (view.width <= 0 || view.height <= 0) return null
        return Point(view.width, view.height)
    }

    /** True once the overlay (and its children) on [displayId] is laid
     *  out — pinhole detection must defer its offscreen render until then. */
    fun areTranslationBoxesLaidOut(displayId: Int): Boolean =
        translationOverlayHandles[displayId]?.areChildrenLaidOut() == true

    /**
     * Render the overlay's content (no pinholes) to a bitmap — the
     * "overlay_rendered" reference [PinholeOverlayMode.checkPinholes] needs.
     * The caller owns the returned bitmap.
     */
    fun renderTranslationOverlayOffscreen(displayId: Int): Bitmap? =
        translationOverlayHandles[displayId]?.renderToOffscreen()

    /**
     * The window α we request for the visible main + dirty overlays. On the
     * MediaProjection backend with `FLAG_NOT_TOUCHABLE` (live pinhole mode),
     * the QTI BSP visually clamps any layer at α > 0.8; voluntarily landing
     * at-or-below the system threshold bypasses the clamp deterministically
     * and also keeps the AOSP untrusted-touch rule from blocking touches
     * passing through to the underlying app (the rule's check is `> cap`,
     * per-window). Elsewhere — accessibility (cap-exempt window type), or
     * MP one-shot (touchable, BSP-exempt) — we use full opacity.
     *
     * A small epsilon is subtracted so we land strictly below the
     * threshold even after any IPC float-rounding.
     */
    private fun systemMaxObscuringOpacityForBackend(): Float {
        val backendNeedsClamp = overlayHost.windowType ==
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        if (!backendNeedsClamp) return 1.0f
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(InputManager::class.java)
                ?.maximumObscuringOpacityForTouch ?: 0.8f
        } else {
            // API 30 fallback: untrusted-touch protection landed in API 31,
            // and the QTI BSP visual clamp is a vendor patch added against
            // that AOSP rule — but we can't query its presence on API 30.
            // Default to the AOSP default (0.8) as the safer choice; if the
            // pt_api30 verification shows API-30 devices don't clamp in
            // practice, this can be raised to 1.0 later.
            0.8f
        }
        return (raw - 0.001f).coerceAtLeast(0.5f)
    }

    /**
     * Mask alpha byte that, paired with [windowAlpha] on the overlay window,
     * gives an effective pinhole α of 0.5 — the value
     * [PinholeOverlayMode.checkPinholes] assumes in its
     * `predicted = (cleanRef + overlay) / 2` math. Throws if windowAlpha is
     * below the floor where the mask grid would degrade pinhole signal
     * past the SPLATTER_THRESHOLD; callers should fall back to a non-pinhole
     * configuration in that case.
     */
    private fun pinholeMaskAlphaForWindowAlpha(windowAlpha: Float): Int {
        if (windowAlpha >= 1f) return PinholeCalibration.MASK_ALPHA
        require(windowAlpha >= 0.7f) {
            "windowAlpha=$windowAlpha below 0.7 floor — pinhole detection unreliable"
        }
        return ((1f - 0.5f / windowAlpha) * 255f).roundToInt().coerceIn(0, 255)
    }

    /**
     * Show (or update) the translation/furigana overlay for [display]. Both
     * are now served from a single full-screen [TranslationOverlayView]; the
     * legacy per-box-window path was retired so the BufferQueue + composition
     * cost no longer scales with detected-box count.
     *
     * Touchability matrix — touchable only in the (one-shot + MediaProjection)
     * cell, non-touchable everywhere else:
     *
     *   - Live pinhole translation (pinhole=true): always non-touchable. On
     *     MP, α = system obscuring cap with a compensated mask alpha so the
     *     pinhole 50/50 blend math is preserved. On accessibility, α=1.0
     *     and default mask alpha.
     *   - Live furigana (pinhole=false, oneShot=false): always non-touchable
     *     so taps pass through to the game. α=1.0 on both backends — the
     *     MP BSP visual clamp does *not* engage for furigana because there's
     *     no per-pixel mask whose blend ratio matters; the clamp just dims
     *     uniformly, which is acceptable for the outlined-text rendering.
     *   - One-shot (oneShot=true) + MediaProjection: **touchable**, α=1.0.
     *     Touchable layers are exempt from the QTI BSP clamp, and an active-
     *     hold gesture means the user's finger is already committed to a
     *     trigger; capturing extra touches is acceptable. A tap-to-dismiss
     *     listener is attached as a backup release path.
     *   - One-shot + Accessibility: non-touchable, α=1.0 (cap-exempt by
     *     window type — no BSP/AOSP rule applies).
     *
     * `oneShot` distinguishes a hold-triggered overlay from a continuously-
     * running live overlay. `pinholeMode` alone is insufficient because both
     * live furigana and one-shot translation use pinholeMode=false but need
     * opposite touchability.
     */
    fun showTranslationOverlay(
        display: Display,
        boxes: List<TextBox>,
        cropLeft: Int, cropTop: Int,
        screenshotW: Int, screenshotH: Int,
        pinholeMode: Boolean = false,
        oneShot: Boolean = false,
        renderConfig: OverlayRenderConfig = OverlayRenderConfig.DEFAULT,
        authoritativeBounds: Boolean = false,
        growthLimits: GrowthLimits = GrowthLimits.NONE,
    ) {
        // Overlay is appearing — dismiss the loading spinner across all icons.
        // Through the service rather than straight at the icons: the service
        // holds the state of record, and [syncIconState] re-pushes it whenever
        // an icon is installed. Clearing only the views here would leave that
        // record armed, so the next sync would resurrect a spinner for a hold
        // that already delivered.
        CaptureService.instance?.setHoldLoading(false)

        val displayId = display.displayId
        // Reuse the existing view only if its pinhole mode, oneShot flag, AND
        // render config all match. The first two differing means the window
        // flags (FLAG_NOT_TOUCHABLE), params.alpha, mask alpha, or
        // tap-to-dismiss listener would need to change — those are fixed at
        // construction and at addOverlayWindow time. The render config is also
        // a constructor val (it selects the per-box render path and layout)
        // and derives from user-mutable prefs (target language, grow, minimum
        // text size), so a mid-session change must force a fresh view rather
        // than silently reuse the stale layout; comparing it whole means a
        // setting added to it is guarded without touching this line. In the
        // current call flow none of these transitions hit this reuse path
        // (beginHoldPreview/endHoldPreview teardown ensures a fresh create,
        // and the settings rows stop live mode), but the guard prevents a
        // future caller from silently inheriting a stale view.
        val existing = translationOverlayHandles[displayId]
        if (existing != null && existing.pinholeMode == pinholeMode && existing.oneShot == oneShot) {
            existing.updateRenderConfig(renderConfig)
            existing.setBoxes(
                boxes, cropLeft, cropTop, screenshotW, screenshotH, authoritativeBounds,
                growthLimits = growthLimits,
            )
            return
        }
        hideTranslationOverlayForDisplay(displayId)

        val displayCtx = context.createDisplayContext(display)
        val themedCtx = android.view.ContextThemeWrapper(displayCtx, android.R.style.Theme_DeviceDefault)
        val wm = OwnWindows.manager(displayCtx) ?: return

        val isMediaProjection = overlayHost.windowType ==
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val mainTouchable = oneShot && isMediaProjection
        // Any LIVE mode on MP (pinhole OR furigana) needs α ≤ the system
        // obscuring cap so touches pass through to the game and so the QTI
        // BSP visual clamp doesn't engage. Only the (oneShot + MP) cell is
        // exempt — its window is touchable, which both bypasses the BSP
        // clamp and consumes touches itself.
        val mainWindowAlpha = if (!oneShot && isMediaProjection) {
            systemMaxObscuringOpacityForBackend()
        } else {
            1.0f
        }
        // Pinhole math only relevant when pinholeMode AND α < 1. Furigana on
        // MP also gets α < 1 from the rule above but doesn't use the mask
        // (pinholeMode is false → onSizeChanged skips the allocation).
        //
        // If a user/OEM has driven the system obscuring cap below 0.7, the
        // compensated mask alpha can't satisfy SPLATTER_THRESHOLD anymore
        // (per [pinholeMaskAlphaForWindowAlpha]'s floor). Rather than crash,
        // fall back to the default mask alpha; pinhole detection on that
        // device will be unreliable (potential oscillation on stable text)
        // but live mode still renders. A future improvement could disable
        // pinhole-classification entirely below the floor and run with
        // unconditional re-OCR — for now the soft fall-back avoids a hard
        // crash path.
        val mainMaskAlpha = when {
            !pinholeMode || mainWindowAlpha >= 1f -> PinholeCalibration.MASK_ALPHA
            mainWindowAlpha >= 0.7f -> pinholeMaskAlphaForWindowAlpha(mainWindowAlpha)
            else -> {
                Log.w(
                    TAG,
                    "obscuring-opacity cap=$mainWindowAlpha below 0.7 floor — " +
                        "using default mask alpha; pinhole detection may misfire on this device",
                )
                PinholeCalibration.MASK_ALPHA
            }
        }
        // Boost overlay-vs-text contrast on the configurations where the
        // hosting window's composited α is below 1.0 (MP non-touchable
        // live mode — the BSP clamps to ~0.8 and our cap-aware code
        // matches that). One-shot MP stays at α=1.0 (touchable), so no
        // boost; accessibility stays at α=1.0, no boost.
        val mainBoostContrast = mainWindowAlpha < 1f

        // One-shot MP cell only — the full-screen touchable window captures
        // every touch in its frame. The normal teardown path is the hold
        // release (icon/hotkey/button); the view's own onTouchEvent below
        // is a backup so any tap that lands on the overlay (e.g. a second
        // finger during hold, or a tap that races the hold-release
        // callback) still dismisses instead of being silently swallowed.
        // ACTION_DOWN is what dismisses; super.onTouchEvent leaves the
        // window in its touchable state.
        val mainView = TranslationOverlayView(
            themedCtx,
            pinholeMode = pinholeMode,
            maskAlpha = mainMaskAlpha,
            oneShot = oneShot,
            boostContrast = mainBoostContrast,
            renderConfig = renderConfig,
            onDismiss = if (mainTouchable) {
                { CaptureService.instance?.dismissLiveOverlay(displayId) }
            } else null,
        ).apply {
            setBoxes(boxes, cropLeft, cropTop, screenshotW, screenshotH, growthLimits = growthLimits)
        }
        val mainParams = buildOverlayLayoutParams(
            touchable = mainTouchable,
            windowAlpha = mainWindowAlpha,
        )
        if (!overlayHost.addOverlayWindow(mainView, wm, mainParams, displayId, OverlayPlacement.CaptureSpace)) return
        translationOverlayHandles[displayId] = mainView

        // Re-raise the floating icon above any touchable overlay so its
        // tap target stays accessible (one-shot MP cell). Unconditional —
        // cheap, and matches the previous per-box code's behavior.
    }

    /** Traductor 0.3.0: redraw every showing translation overlay with the
     *  current style prefs, reusing the boxes already on screen. */
    fun refreshTranslationStyle() {
        val config = OverlayRenderConfig.from(Prefs(context))
        for (view in translationOverlayHandles.values) view.updateRenderConfig(config)
    }

    private fun buildOverlayLayoutParams(
        touchable: Boolean,
        windowAlpha: Float,
    ): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!touchable) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayHost.windowType,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            windowAnimations = 0
            alpha = windowAlpha
        }
    }

    /** Tear down a single display's translation overlay. Idempotent. */
    fun hideTranslationOverlayForDisplay(displayId: Int) {
        val view = translationOverlayHandles.remove(displayId) ?: return
        overlayHost.removeOverlayWindow(view)
    }

    /** Tear down translation overlays across every display. */
    fun hideTranslationOverlay() {
        if (translationOverlayHandles.isEmpty()) return
        val ids = translationOverlayHandles.keys.toList()
        for (id in ids) hideTranslationOverlayForDisplay(id)
    }

    /** Drop the translation overlay handle for [displayId] when the display
     *  has been resized / rotated since the windows were built. The main
     *  view's cached dimensions (width × height of the MATCH_PARENT window)
     *  drive the OCR→screen mapping inside [TranslationOverlayView]; a
     *  stale size mispositions every box. Removing the handle lets the
     *  next capture cycle rebuild at the current dimensions. No-op when
     *  the size is unchanged, so non-resize onDisplayChanged events
     *  (refresh rate, HDR) don't churn a live overlay. */
    private fun dropResizedTranslationOverlay(displayId: Int) {
        val view = translationOverlayHandles[displayId] ?: return
        val display = (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
            ?.getDisplay(displayId) ?: return
        val size = getDisplaySize(display)
        if (size.x != view.width || size.y != view.height) {
            hideTranslationOverlayForDisplay(displayId)
        }
    }

    /** Remove specific boxes from the overlay on [displayId] without
     *  rebuilding the entire view. */
    fun removeOverlayBoxes(
        toRemove: List<TextBox>,
        displayId: Int = CaptureService.instance?.primaryGameDisplayId()
            ?: android.view.Display.DEFAULT_DISPLAY,
    ) {
        translationOverlayHandles[displayId]?.removeBoxesByContent(toRemove)
    }

    // ── Región ────────────────────────────────────────────────────────────

    private val regionController = RegionOverlayController(
        context, overlayHost,
        hideTranslationOverlay = { hideTranslationOverlay() },
        onRegionCleared = { id ->
            Prefs(context).setSelectedRegionIdForDisplay(id, Prefs.DEFAULT_REGION_LIST[0].id)
            CaptureService.instance?.clearOverride(id)
        },
    )

    val isRegionEditorActive: Boolean get() = regionController.isRegionEditorActive

    fun showRegionEditor(display: Display) = regionController.showRegionEditor(display)

    fun hideRegionEditor() = regionController.hideRegionEditor()

    fun showRegionIndicator(display: Display, region: RegionEntry) =
        regionController.showRegionIndicator(display, region)

    fun hideRegionIndicator() = regionController.hideRegionIndicator(force = true)

    // ── Avisos breves ─────────────────────────────────────────────────────

    private var pillView: View? = null
    private var pillDisplayId: Int? = null
    private val pillHandler = Handler(Looper.getMainLooper())
    private val errorPills = TranslationErrorPills(overlayHost).also {
        it.onWithdrawn = com.yumikata.app.translation.TranslationErrors::onPillsWithdrawn
        it.onSettings = { _, _ ->
            context.startActivity(
                Intent(context, com.yumikata.app.ui.TranslationServicesActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /**
     * Shows a brief pill-shaped overlay near the top of the game display with
     * the app icon and [message]. Auto-dismisses with a fade-out.
     */
    fun showNoTextPill(display: Display, message: String) {
        hideNoTextPill()

        val ctx = context.createDisplayContext(display)
        val wm = OwnWindows.manager(ctx) ?: return
        val dp = ctx.resources.displayMetrics.density
        val icon = ctx.packageManager.getApplicationIcon(ctx.applicationInfo)

        val iconSizePx = (20 * dp).toInt()
        val padH = (14 * dp).toInt()
        val padV = (10 * dp).toInt()
        val iconTextGap = (8 * dp).toInt()
        val cornerRadius = 24 * dp

        val view = object : View(ctx) {
            private val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(210, 30, 30, 30)
            }
            private val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 13 * dp
                typeface = android.graphics.Typeface.DEFAULT
            }

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val textW = textPaint.measureText(message).toInt()
                val w = padH + iconSizePx + iconTextGap + textW + padH
                val h = padV + maxOf(iconSizePx, (textPaint.descent() - textPaint.ascent()).toInt()) + padV
                setMeasuredDimension(w, h)
            }

            override fun onDraw(canvas: android.graphics.Canvas) {
                val w = width.toFloat()
                val h = height.toFloat()
                canvas.drawRoundRect(0f, 0f, w, h, cornerRadius, cornerRadius, bgPaint)

                val iconTop = ((h - iconSizePx) / 2f).toInt()
                icon.setBounds(padH, iconTop, padH + iconSizePx, iconTop + iconSizePx)
                icon.draw(canvas)

                val textX = (padH + iconSizePx + iconTextGap).toFloat()
                val textY = (h - textPaint.descent() - textPaint.ascent()) / 2f
                canvas.drawText(message, textX, textY, textPaint)
            }
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayHost.windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        )
        val displayId = display.displayId
        var placed = false
        overlayHost.addOverlayWindow(
            view, wm, params, displayId,
            OverlayPlacement.Placed { env, p ->
                // Below a stack whose size is not known yet the pill keeps
                // where it is; only its first placement has nowhere to keep.
                if (placed && errorPills.stackPendingOn(displayId)) return@Placed
                placeNoTextPill(displayId, dp, env, p)
                placed = true
            },
        )
        pillView = view
        pillDisplayId = displayId

        // Brief display, then fade out
        pillHandler.postDelayed({
            view.animate()
                .alpha(0f)
                .setDuration(500L)
                .withEndAction { hideNoTextPill() }
                .start()
        }, 1500L)
    }

    fun hideNoTextPill() {
        pillHandler.removeCallbacksAndMessages(null)
        val view = pillView
        if (view != null) {
            view.animate().cancel()
            overlayHost.removeOverlayWindow(view)
        }
        pillView = null
        pillDisplayId = null
    }

    /** The no-text pill's layout ([OverlayPlacement.Placed]), run by the host
     *  whenever it lays the display out: centred in the pills' clear span, on
     *  the pills' line ([TranslationErrorPills.topLinePx]: the error pills
     *  and this one hang from the same line, 2026-10-11), or just
     *  below the translation-error pills when they are up on this display,
     *  not on top of them. The stack's first layout and every change of its
     *  height lay the display out again, so the two never overlap whatever
     *  order they came in (an error and a failed capture land in the same
     *  frame). */
    private fun placeNoTextPill(displayId: Int, density: Float, env: OverlayEnvironment, p: WindowManager.LayoutParams) {
        p.gravity = android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL
        p.x = TranslationErrorPills.centreOffsetPx(env)
        p.y = errorPills.belowStackY(displayId) ?: TranslationErrorPills.topLinePx(env, density)
    }

    /**
     * Put [error]'s pill up; true when it is on screen afterwards (the
     * tracker counts the error as shown only then). A pill shows whenever
     * there's an error, whatever is in front, and × closes it
     * (2026-09-27). It goes to the display the stack is already on, else the
     * primary game display (the one the user last interacted with), else
     * the first configured capture display. A display that leaves the
     * capture set takes its pills with it ([reconcileFloatingIcons]).
     */
    fun showTranslationErrorPill(error: TranslationError): Boolean {
        val displayId = errorPills.displayId
            ?: CaptureService.instance?.primaryGameDisplayId()
            ?: CaptureBackendResolver.active().capturableTargets(context, Prefs(context).captureDisplayIds).firstOrNull()
            ?: Display.DEFAULT_DISPLAY
        val display = (context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .getDisplay(displayId) ?: return false
        return errorPills.show(context.createDisplayContext(display), displayId, error)
    }

    /** Make the pill of [error]'s owner say [error] if it has one up; see
     *  [com.yumikata.app.translation.TranslationErrorPresenter.update]. */
    fun updateTranslationErrorPill(error: TranslationError) {
        errorPills.update(error)
    }

    /** Take down the pills of [keys]' owners (their service works again). */
    fun hideTranslationErrorPills(keys: Collection<TranslationErrorKey>) {
        errorPills.hide(keys.map { it.owner }.distinct())
    }

    /** Todo lo nuestro que podría entrar en una captura y leerse como texto del juego. */
    fun ownChromeRects(displayId: Int): List<Rect> =
        listOfNotNull(noTextPillRect(displayId)) + errorPills.screenRects(displayId)

    /** The transient pill's rect on [displayId] while it is up there and laid
     *  out. "Translating from …" goes up as the restarted session takes its
     *  first frames, and a pill's message is real words. */
    private fun noTextPillRect(displayId: Int): Rect? {
        if (pillDisplayId != displayId) return null
        val view = pillView ?: return null
        if (!view.isLaidOut || view.width <= 0 || view.height <= 0) return null
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        return Rect(loc[0], loc[1], loc[0] + view.width, loc[1] + view.height)
    }

    private fun getDisplaySize(display: Display): Point =
        context.createDisplayContext(display).displaySizePx()

    // ── Cierre ────────────────────────────────────────────────────────────

    /** Retira todas nuestras ventanas. Es la mitad visible de detener la sesión. */
    fun hideAll() {
        hideTranslationOverlay()
        regionController.hideAll()
        hideNoTextPill()
        errorPills.removeAll()
        com.yumikata.app.translation.TranslationErrors.onCaptureSessionEnded()
        overlayHost.removeAll()
        Log.i(TAG, "hideAll")
    }

    fun destroy() {
        displayManager.unregisterDisplayListener(displayListener)
        hideAll()
        regionController.destroy()
        pillHandler.removeCallbacksAndMessages(null)
    }
}
