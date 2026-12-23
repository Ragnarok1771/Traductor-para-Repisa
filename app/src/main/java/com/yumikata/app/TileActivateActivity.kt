package com.yumikata.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import com.yumikata.app.capture.CaptureLifecycle

/**
 * Puente invisible entre el azulejo y la sesión. El diálogo de captura del
 * sistema no puede salir mientras el panel rápido retiene el foco: esta ventana
 * espera a recibirlo y entonces arranca la sesión.
 */
class TileActivateActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    /** True once the tap is settled: acted on, or abandoned. */
    private var settled = false

    private val fallback = Runnable { act("fallback") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settled = savedInstanceState?.getBoolean(KEY_SETTLED) ?: false
        if (settled) {
            finish()
            return
        }
        // The window exists for the focus signal and SystemUI's launch
        // animation; the game under it keeps its touches meanwhile.
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        handler.postDelayed(fallback, FOCUS_FALLBACK_MS)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SETTLED, settled)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) act("focus")
    }

    override fun onStop() {
        if (!settled && !isChangingConfigurations) {
            settled = true
            handler.removeCallbacks(fallback)
            Log.i(PlayTranslateTileService.TAG, "activate abandoned: left before the shade let go")
            finish()
        }
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacks(fallback)
        super.onDestroy()
    }

    private fun act(signal: String) {
        if (settled) return
        settled = true
        handler.removeCallbacks(fallback)
        Log.i(PlayTranslateTileService.TAG, "activate($signal)")
        CaptureLifecycle.startCaptureService(this, CaptureService.ACTION_START_LIVE)
        finish()
    }

    companion object {
        /** Margen por encima de lo que tarda el sistema en soltar el panel. */
        private const val FOCUS_FALLBACK_MS = 2_000L
        private const val KEY_SETTLED = "settled"

        fun intent(ctx: Context): Intent =
            Intent(ctx, TileActivateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
