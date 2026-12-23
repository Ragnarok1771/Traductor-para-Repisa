package com.yumikata.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yumikata.app.PlayTranslateAccessibilityService

/** Los dos caminos para leer la pantalla. Se piden al usarlos, nunca al abrir la app. */
object CapturePermission {

    fun granted(ctx: Context): Boolean =
        PlayTranslateAccessibilityService.isEnabled(ctx) || Settings.canDrawOverlays(ctx)

    fun ask(activity: Activity) {
        val accessible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        MaterialAlertDialogBuilder(activity)
            .setTitle("Permiso para leer la pantalla")
            .setMessage(
                "Traductor necesita uno de estos permisos:\n\n" +
                    (if (accessible) {
                        AccessibilityHelp.withRestrictedSettingsStep(
                            activity,
                            "• Accesibilidad (recomendado en la AYN Thor): lee la pantalla del juego que elijas y recibe los " +
                                "atajos del mando.",
                        ) + "\n\n"
                    } else "") +
                    "• Mostrar sobre otras apps: Android pedirá además confirmar la captura en cada sesión. " +
                    "Lee solo la pantalla principal.",
            )
            .apply {
                if (accessible) setPositiveButton("Accesibilidad") { _, _ -> openAccessibility(activity) }
            }
            .setNegativeButton("Sobre otras apps") { _, _ -> openOverlay(activity) }
            .setNeutralButton("Ahora no", null)
            .show()
    }

    fun openAccessibility(ctx: Context) = open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    fun openOverlay(ctx: Context) = open(
        ctx, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", ctx.packageName, null)),
    )

    private fun open(ctx: Context, intent: Intent) {
        try {
            ctx.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            ctx.toast("Este sistema no tiene esa pantalla de ajustes")
        }
    }
}

fun Context.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
