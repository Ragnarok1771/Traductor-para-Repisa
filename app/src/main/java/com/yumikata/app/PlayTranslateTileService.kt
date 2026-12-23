package com.yumikata.app

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.yumikata.app.capture.CaptureBackendResolver
import com.yumikata.app.capture.CaptureLifecycle

/**
 * Azulejo de ajustes rápidos: enciende y apaga la misma sesión que la pantalla
 * principal. Sin permisos concedidos abre la aplicación, que explica cuál falta.
 *
 * Es `ACTIVE_TILE`: el sistema solo lo enlaza bajo petición, así que cada cambio
 * de sesión lo refresca con [TileSync].
 */
class PlayTranslateTileService : TileService() {

    private var listening = false

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        Prefs(this).quickTileAdded = true
        renderState()
    }

    override fun onTileRemoved() {
        super.onTileRemoved()
        Prefs(this).quickTileAdded = false
    }

    override fun onStartListening() {
        super.onStartListening()
        listening = true
        CaptureBackendResolver.reresolve(this)
        renderState()
    }

    override fun onStopListening() {
        listening = false
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        CaptureBackendResolver.reresolve(this)
        when {
            CaptureLifecycle.isActive() -> CaptureLifecycle.deactivate(this, "tile")
            PlayTranslateAccessibilityService.instance != null || Settings.canDrawOverlays(this) ->
                collapseAndStart(TileActivateActivity.intent(this))
            else -> collapseAndStart(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        renderState()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun collapseAndStart(intent: Intent) {
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun renderState(): Boolean {
        val tile = qsTile ?: return false
        tile.state = if (CaptureLifecycle.isActive()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
        return true
    }

    object TileSync {
        fun refresh(ctx: Context) {
            val bound = instance
            if (bound != null && bound.listening && bound.renderState()) return
            requestListeningState(ctx, ComponentName(ctx, PlayTranslateTileService::class.java))
        }
    }

    companion object {
        const val TAG = "PlayTranslateTile"

        @Volatile
        private var instance: PlayTranslateTileService? = null
    }
}
