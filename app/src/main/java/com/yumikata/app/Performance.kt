package com.yumikata.app

/**
 * Cuánto trabaja Traductor. [intervalSec] es la pausa entre miradas; [animatedReadMs], lo mínimo entre dos
 * lecturas de una escena que no deja de moverse y no trae texto nuevo ([LookGate]).
 */
enum class Performance(
    val id: String, val title: String, val summary: String, val intervalSec: Float, val animatedReadMs: Long,
) {
    BATTERY("bateria", "Ahorro de batería", "Mira la pantalla cada 2 s. Para juegos por turnos, menús y viajes.", 2f, 4_000),
    BALANCED("equilibrado", "Equilibrado", "Mira cada segundo y descansa si solo se mueve el fondo.", 1f, 1_500),
    DIALOGUE("dialogos", "Diálogos rápidos", "Mira dos veces por segundo. Para diálogos que avanzan solos; gasta más.", 0.5f, 800);

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: BALANCED
    }
}
