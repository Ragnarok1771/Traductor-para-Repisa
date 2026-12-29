package com.yumikata.app.ocr.core

import android.graphics.Rect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** La pantalla que se estaba leyendo ya es otra: el resto de la lectura no serviría de nada. */
class StaleRead : CancellationException("la pantalla ya es otra")

/**
 * Viaja con una lectura para que, entre buscar el texto y reconocerlo, se pueda preguntar si sigue en la pantalla: el
 * motor no se puede interrumpir, pero la segunda mitad puede no empezar. [gone] recibe dónde hay texto, en
 * coordenadas de la captura; [left] y [top] son el sitio de la imagen que se lee dentro de ella.
 */
class StillThere(
    private val left: Int = 0, private val top: Int = 0, private val gone: suspend (List<Rect>) -> Boolean,
) : AbstractCoroutineContextElement(Key) {

    fun at(left: Int, top: Int) = StillThere(this.left + left, this.top + top, gone)

    companion object Key : CoroutineContext.Key<StillThere> {
        suspend fun check(texts: List<Rect>) {
            val me = currentCoroutineContext()[Key] ?: return
            if (texts.isNotEmpty() && me.gone(texts.map { Rect(it).apply { offset(me.left, me.top) } })) throw StaleRead()
        }
    }
}
