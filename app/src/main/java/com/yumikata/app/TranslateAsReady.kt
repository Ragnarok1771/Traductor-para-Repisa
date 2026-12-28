package com.yumikata.app

import android.os.SystemClock
import com.yumikata.app.diagnostics.LiveStats
import com.yumikata.app.translation.GroupTranslation
import com.yumikata.app.ui.TextBox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Traduce [boxes] y las va enseñando ya terminadas, cada una una sola vez: las que se sabían ([known]) al
 * momento y las demás cuando acaba todo su grupo visual ([visualGroups]), sin esperar al texto más lento de la
 * pantalla. [show] recibe siempre todas las listas hasta entonces, en el orden de [boxes].
 *
 * Antes de enseñar, y cada [everyMs] mientras se traduce, pregunta a [moved] qué textos ya no están donde se
 * leyeron: el grupo que ha perdido alguno no se enseña, porque saldría a medias o fuera de sitio. Si no queda nada
 * por enseñar devuelve nulo; si no, las traducidas. Un texto que falla se queda sin enseñar; si fallan todos, sale el error.
 */
internal suspend fun translateAsReady(
    boxes: List<TextBox>,
    known: List<GroupTranslation?>,
    translate: suspend (String) -> GroupTranslation,
    everyMs: Long,
    moved: suspend (pending: List<TextBox>) -> List<Boolean>,
    show: suspend (ready: List<TextBox>) -> Unit,
): List<TextBox>? = coroutineScope {
    val out = boxes.filledFrom(known).toMutableList()
    val finished = BooleanArray(boxes.size) { out[it].translatedText.isNotEmpty() }
    val shown = BooleanArray(boxes.size)
    val atOnce = finished.copyOf()
    val group = visualGroups(boxes)
    val bell = Channel<Unit>(Channel.CONFLATED)
    var failure: Throwable? = null
    val started = SystemClock.uptimeMillis()
    var heldSince = 0L

    boxes.indices.filterNot { finished[it] }.groupBy { boxes[it].sourceText }.forEach { (text, at) ->
        launch {
            val answer = try {
                translate(text)
            } catch (e: Exception) {
                // Una cancelación que no viene de aquí es un fallo más del motor.
                if (e is CancellationException && !isActive) throw e
                failure = failure ?: e
                null
            }
            for (i in at) {
                if (answer != null) out[i] = out[i].copy(translatedText = answer.text, backendDisplayName = answer.backendDisplayName)
                finished[i] = true
            }
            if (heldSince == 0L) heldSince = SystemClock.uptimeMillis()
            LiveStats.translated++
            if (answer != null) LiveStats.answeredBy(answer.backendDisplayName)
            if (finished.all { it }) LiveStats.add(LiveStats.Stage.TRANSLATE, SystemClock.uptimeMillis() - started)
            bell.trySend(Unit)
        }
    }

    val dropped = BooleanArray(boxes.size)
    /** Descarta los grupos que ya no están; falso si con eso no queda nada. */
    suspend fun check(): Boolean {
        val pending = boxes.indices.filter { !shown[it] && !dropped[it] }
        val lost = pending.zip(moved(pending.map { boxes[it] })).filter { it.second }.map { group[it.first] }.toSet()
        pending.forEach { if (group[it] in lost) dropped[it] = true }
        return boxes.indices.any { !dropped[it] }
    }

    var lookAt = if (everyMs == Long.MAX_VALUE) everyMs else started + everyMs
    var showAt = 0L
    while (true) {
        val now = SystemClock.uptimeMillis()
        val all = finished.all { it }
        val slow = heldSince != 0L && now - heldSince >= SLOW_GROUP_MS
        val ready = boxes.indices.filter { i ->
            finished[i] && !shown[i] && !dropped[i] && out[i].translatedText.isNotEmpty() &&
                (atOnce[i] || slow || boxes.indices.all { group[it] != group[i] || finished[it] })
        }
        if (ready.isNotEmpty() && (all || now >= showAt)) {
            if (!check()) {
                coroutineContext.cancelChildren()
                return@coroutineScope null
            }
            if (ready.all { dropped[it] }) continue
            ready.forEach { shown[it] = !dropped[it] }
            heldSince = 0L
            show(out.filterIndexed { i, _ -> shown[i] })
            showAt = SystemClock.uptimeMillis() + BETWEEN_SHOWS_MS
            continue
        }
        if (boxes.indices.all { finished[it] || dropped[it] }) {
            coroutineContext.cancelChildren()
            break
        }
        val next = minOf(
            lookAt,
            if (ready.isNotEmpty()) showAt else Long.MAX_VALUE,
            if (heldSince != 0L && !slow) heldSince + SLOW_GROUP_MS else Long.MAX_VALUE,
        )
        if (next == Long.MAX_VALUE) bell.receive() else withTimeoutOrNull(next - now) { bell.receive() }
        if (SystemClock.uptimeMillis() >= lookAt) {
            if (!check()) {
                coroutineContext.cancelChildren()
                return@coroutineScope null
            }
            lookAt = SystemClock.uptimeMillis() + everyMs
        }
    }
    val answered = out.filterIndexed { i, it -> !dropped[i] && it.translatedText.isNotEmpty() }
    failure?.let { e ->
        if (out.all { it.translatedText.isEmpty() }) throw e as? Exception ?: RuntimeException(e)
        LiveStats.error("Un texto no se pudo traducir (${e.javaClass.simpleName})")
    }
    answered
}

/** A qué conjunto pertenece cada caja: las filas de un menú o las líneas de un diálogo aparecen juntas. */
internal fun visualGroups(boxes: List<TextBox>): IntArray {
    val of = IntArray(boxes.size) { it }
    fun lineHeight(b: TextBox) = b.bounds.height().toFloat() / b.lineCount.coerceAtLeast(1)
    fun together(a: TextBox, b: TextBox): Boolean {
        val low = minOf(lineHeight(a), lineHeight(b))
        val high = maxOf(lineHeight(a), lineHeight(b))
        if (high > low * 1.6f) return false
        val sideBySide = minOf(a.bounds.bottom, b.bounds.bottom) - maxOf(a.bounds.top, b.bounds.top)
        if (sideBySide >= low / 2) return true
        val stacked = minOf(a.bounds.right, b.bounds.right) - maxOf(a.bounds.left, b.bounds.left)
        return stacked > 0 && -sideBySide <= high * 1.5f
    }
    for (i in boxes.indices) for (j in 0 until i) if (of[i] != of[j] && together(boxes[i], boxes[j])) {
        val from = of[i]
        val to = of[j]
        for (k in of.indices) if (of[k] == from) of[k] = to
    }
    return of
}

/** Un grupo que tarda más que esto se enseña por partes: con los motores avanzados cada texto cuesta segundos. */
private const val SLOW_GROUP_MS = 2_500L

/** Cada aparición recompone la superposición: las que llegan casi a la vez van juntas. */
private const val BETWEEN_SHOWS_MS = 150L

/** Con los motores rápidos la traducción acaba antes y no se gasta ni una captura en vigilarla. */
internal const val WATCH_MIN_MS = 700L
