package com.yumikata.app.capture

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.yumikata.app.CaptureService
import com.yumikata.app.PlayTranslateTileService

/** Encendido y apagado de la sesión de captura, igual para la pantalla
 *  principal, la notificación y el azulejo de ajustes rápidos. */
object CaptureLifecycle {

    fun isActive(): Boolean = CaptureService.instance?.hasActiveCaptureSession == true

    fun deactivate(ctx: Context, reason: String) {
        CaptureService.instance?.stopCaptureSession(reason)
        PlayTranslateTileService.TileSync.refresh(ctx)
    }

    /** Arranca el servicio en primer plano; la acción pide además iniciar. */
    fun startCaptureService(ctx: Context, action: String? = null) {
        ContextCompat.startForegroundService(
            ctx, Intent(ctx, CaptureService::class.java).setAction(action),
        )
    }
}
