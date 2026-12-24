package com.yumikata.app.ui

import android.text.format.Formatter
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.nl.translate.TranslateLanguage
import com.yumikata.app.Prefs
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.net.NetworkConnectivity
import com.yumikata.app.recursos.Resource
import com.yumikata.app.recursos.ResourceManager
import com.yumikata.app.recursos.State
import com.yumikata.app.translation.llm.OnDeviceLlmDownloader
import com.yumikata.app.translation.llm.humanSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/** Baja lo que falta para el par elegido, comprueba que funciona y sigue con lo que se pidió. */
class PrepareDialog(private val activity: AppCompatActivity) {

    private val prefs = Prefs(activity)

    fun show(missing: List<Resource>, languageChanged: () -> Unit, then: () -> Unit) {
        val source = prefs.sourceLangId
        val target = prefs.targetLang
        val pair = "de ${source.displayName().lowercase()} a ${Choices.languageName(target).lowercase()}"
        if (!NetworkConnectivity.isAvailable(activity)) return offline(source, target, pair, missing, languageChanged)
        val total = missing.sumOf { it.sizeBytes }
        MaterialAlertDialogBuilder(activity)
            .setTitle("Preparar traducción")
            .setMessage(
                "Para traducir $pair necesitas descargar aproximadamente ${Formatter.formatFileSize(activity, total)}." +
                    if (OnDeviceLlmDownloader.isMetered(activity)) "\n\nEstás usando datos móviles." else "",
            )
            .setPositiveButton("Descargar y empezar") { _, _ -> download(source, target, missing, then) }
            .setNeutralButton("Ver detalles") { _, _ -> activity.open<ResourcesActivity>() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Sin red no se puede bajar nada: se dice qué falta y a qué sí se puede traducir ya. */
    private fun offline(source: SourceLangId, target: String, pair: String, missing: List<Resource>, languageChanged: () -> Unit) {
        activity.lifecycleScope.launch {
            val other = TranslateLanguage.ENGLISH.takeIf { target != it && ResourceManager.localEngineFor(source, it) != null }
            MaterialAlertDialogBuilder(activity)
                .setTitle("Sin conexión")
                .setMessage(
                    "Para traducir $pair falta descargar:\n" +
                        missing.joinToString("\n") { "• ${it.name} (${humanSize(activity, it.sizeBytes)})" } +
                        if (other != null) "\n\nMientras tanto puedes traducir al inglés con lo que ya tienes." else "",
                )
                .apply {
                    if (other != null) setPositiveButton("Traducir al inglés") { _, _ ->
                        Choices(activity).setTarget(other)
                        languageChanged()
                    }
                }
                .setNeutralButton("Ver detalles") { _, _ -> activity.open<ResourcesActivity>() }
                .setNegativeButton("Cancelar", null)
                .show()
        }
    }

    private fun download(source: SourceLangId, target: String, resources: List<Resource>, then: () -> Unit) {
        var work: Job? = null
        val cancellable = resources.filter { it.helper != null }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("Preparar traducción")
            .setMessage("Conectando…")
            .setCancelable(false)
            .setNegativeButton("Cancelar") { _, _ ->
                work?.cancel()
                cancellable.forEach(ResourceManager::cancel)
            }
            .show()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        work = activity.lifecycleScope.launch {
            val progress = launch { ResourceManager.states.collect { dialog.setMessage(progressText(resources, it)) } }
            try {
                resources.map { ResourceManager.download(activity, it) }.joinAll()
                progress.cancel()
                val failed = resources.firstNotNullOfOrNull { ResourceManager.states.value[it.id] as? State.Failed }
                if (failed != null) return@launch problem(failed.message)
                dialog.setMessage("Comprobando que lee y traduce…")
                val check = ResourceManager.checkPair(activity, source, target)
                if (check.ok) then() else problem(check.message)
            } finally {
                dialog.dismiss()
            }
        }
    }

    private fun problem(message: String) {
        MaterialAlertDialogBuilder(activity)
            .setTitle("No se pudo preparar")
            .setMessage(message)
            .setPositiveButton("Ver detalles") { _, _ -> activity.open<ResourcesActivity>() }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun progressText(resources: List<Resource>, states: Map<String, State>): String {
        val total = resources.sumOf { it.sizeBytes }
        val done = resources.sumOf { r ->
            when (val s = states[r.id]) {
                State.Installed, State.Checking -> r.sizeBytes
                is State.Downloading -> s.received
                else -> 0L
            }
        }
        val now = resources.firstOrNull { states[it.id].let { s -> s is State.Downloading || s is State.Checking } }
        // ML Kit no informa de su avance: un 0 % quieto parecería atascado.
        val silent = (states[now?.id] as? State.Downloading)?.total == 0L
        return (now?.name ?: "Descargando") + if (total == 0L || silent) "…"
            else "\n${done * 100 / total} % de ${humanSize(activity, total)}"
    }
}
