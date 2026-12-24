package com.yumikata.app.language

import com.google.android.gms.tasks.Task
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/** Espera a una tarea de ML Kit que no usa ninguna imagen. */
internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine(::into)

/**
 * Como [await], pero sin irse antes de que ML Kit termine aunque se cancele la espera: ML Kit no se puede
 * interrumpir, y quien espera libera la imagen al irse. Leer una imagen liberada cierra la aplicación desde
 * código nativo.
 */
internal suspend fun <T> Task<T>.awaitUninterrupted(): T {
    val result = suspendCoroutine(::into)
    currentCoroutineContext().ensureActive()
    return result
}

/** Cerrar el cliente cancela la tarea sin avisar de éxito ni de fallo; aquí es un fallo, o se esperaría para siempre. */
private fun <T> Task<T>.into(cont: Continuation<T>) {
    addOnCompleteListener { done ->
        val error = done.exception
        when {
            done.isCanceled -> cont.resumeWithException(IllegalStateException("ML Kit canceló la operación"))
            error != null -> cont.resumeWithException(error)
            else -> cont.resume(done.result)
        }
    }
}
