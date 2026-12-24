package com.yumikata.app

import android.content.Context
import android.os.PowerManager

/**
 * Lo que Android dice de la temperatura del aparato. No son grados, que dependen de cada consola, sino si el sistema
 * ya está frenando para enfriarse; no necesita permisos. Mientras frena de verdad, se mira y se lee al ritmo de
 * [Performance.BATTERY], elija lo que elija la persona: el juego va antes que la traducción.
 */
object Heat {

    @Volatile var status = PowerManager.THERMAL_STATUS_NONE
        private set

    val slowsDown: Boolean get() = status >= PowerManager.THERMAL_STATUS_SEVERE

    val title: String
        get() = when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "normal"
            PowerManager.THERMAL_STATUS_LIGHT -> "algo caliente"
            PowerManager.THERMAL_STATUS_MODERATE -> "caliente"
            else -> "muy caliente: Traductor va al ritmo de «${Performance.BATTERY.title}» hasta que baje"
        }

    private val listener = PowerManager.OnThermalStatusChangedListener { status = it }

    fun watch(context: Context) = context.getSystemService(PowerManager::class.java).addThermalStatusListener(listener)

    fun unwatch(context: Context) = context.getSystemService(PowerManager::class.java).removeThermalStatusListener(listener)
}
