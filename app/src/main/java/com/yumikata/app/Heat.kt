package com.yumikata.app

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock

/**
 * Lo que Android dice de la temperatura del aparato. No son grados, que dependen de cada consola, sino si el sistema
 * ya está frenando para enfriarse; no necesita permisos. Mientras frena de verdad, se mira y se lee al ritmo de
 * [Performance.BATTERY], elija lo que elija la persona: el juego va antes que la traducción. Un paso antes, cuando solo
 * avisa de que está caliente, se espacian las relecturas de escenas que no paran; un texto nuevo sale igual de pronto.
 *
 * Sube al momento y baja de un escalón en otro, tras un rato en él: si no, el alivio de descansar devolvería el ritmo
 * entero, y este el calor, una y otra vez.
 */
object Heat {

    @Volatile var status = PowerManager.THERMAL_STATUS_NONE
        private set
    private var held = PowerManager.THERMAL_STATUS_NONE
    private var heldAt = 0L

    /** El calor con el que se trabaja. */
    val level: Int @Synchronized get() {
        val now = SystemClock.elapsedRealtime()
        if (status >= held) {
            held = status
            heldAt = now
        } else if (now - heldAt >= COOLING_MS) {
            held--
            heldAt = now
        }
        return held
    }

    val slowsDown: Boolean get() = level >= PowerManager.THERMAL_STATUS_SEVERE
    val isWarm: Boolean get() = level >= PowerManager.THERMAL_STATUS_MODERATE

    val title: String
        get() = when (level) {
            PowerManager.THERMAL_STATUS_NONE -> "normal"
            PowerManager.THERMAL_STATUS_LIGHT -> "algo caliente"
            PowerManager.THERMAL_STATUS_MODERATE -> "caliente: se espacian las relecturas de escenas que no paran"
            else -> "muy caliente: Traductor va al ritmo de «${Performance.BATTERY.title}» hasta que baje"
        }

    private val listener = PowerManager.OnThermalStatusChangedListener { status = it; level }
    private const val COOLING_MS = 30_000L

    fun watch(context: Context) = context.getSystemService(PowerManager::class.java).addThermalStatusListener(listener)

    fun unwatch(context: Context) = context.getSystemService(PowerManager::class.java).removeThermalStatusListener(listener)
}
