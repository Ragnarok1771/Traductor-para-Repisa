package com.yumikata.app

import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.yumikata.app.language.SourceLanguageProfiles
import com.yumikata.app.translation.MlKitModelPresence
import com.yumikata.app.translation.OfflineModelReclaimer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Traductor 0.3.0: «Preparar para viajar».
 *
 * Checks which LOCAL resources the selected language pair needs, offers ONE
 * confirmation to download only the missing ones, verifies that they load with
 * a short local translation, and lets the user check/delete/redownload them.
 * Nothing leaves the device here: every step uses on-device ML Kit models.
 */
class TravelPrepActivity : AppCompatActivity() {

    private lateinit var statusView: TextView
    private lateinit var detailView: TextView
    private lateinit var btnDownload: Button
    private lateinit var btnTest: Button
    private lateinit var btnDelete: Button
    private var busy = false

    private val prefs by lazy { Prefs(this) }

    private fun sourceCode(): String =
        SourceLanguageProfiles[prefs.sourceLangId].translationCode

    private fun targetCode(): String = prefs.targetLang

    private fun neededCodes(): Set<String> {
        val src = sourceCode()
        val tgt = targetCode()
        return buildSet {
            if (src != tgt) add(src)
            add(tgt)
            add("en")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themeColor(R.attr.ptBg))
            fitsSystemWindows = true
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
        }
        header.addView(TextView(this).apply {
            text = "Preparar para viajar"
            setTextColor(themeColor(R.attr.ptText))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(this).apply {
            text = "Cerrar"
            setTextColor(themeColor(R.attr.ptAccent))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener { finish() }
        })
        root.addView(header)

        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(24))
        }
        detailView = TextView(this).apply {
            setTextColor(themeColor(R.attr.ptText))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        statusView = TextView(this).apply {
            setTextColor(themeColor(R.attr.ptAccent))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(10), 0, dp(8))
        }
        body.addView(detailView)
        body.addView(statusView)

        btnDownload = actionButton("Descargar lo que falta") { downloadMissing() }
        btnTest = actionButton("Comprobar y probar sin conexión") { verifyAndTest() }
        btnDelete = actionButton("Eliminar recursos de este par") { deleteResources() }
        body.addView(btnDownload)
        body.addView(btnTest)
        body.addView(btnDelete)
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
        refreshState()
    }

    private fun actionButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { if (!busy) onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) }
        }

    private fun refreshState() {
        lifecycleScope.launch {
            val info = withContext(Dispatchers.IO) {
                val downloaded = runCatching { OfflineModelReclaimer.downloadedMlKitCodes() }
                    .getOrDefault(emptySet())
                val needed = neededCodes()
                Triple(needed, downloaded, needed - downloaded)
            }
            val (needed, downloaded, missing) = info
            val srcName = prefs.sourceLangId.displayName(java.util.Locale("es"))
            val tgtName = targetCode().uppercase()
            detailView.text = buildString {
                appendLine("Par actual: $srcName → $tgtName")
                appendLine()
                appendLine("Recursos que necesita este par:")
                appendLine("• Reconocimiento de texto (OCR ML Kit): incluido en la app, no requiere descarga.")
                appendLine("• Identificación de idioma (ML Kit Language ID): incluida, funciona sin conexión.")
                appendLine("• Traducción local: modelos de Google Play Services (pivote por inglés).")
                needed.sorted().forEach { code ->
                    val ok = code in downloaded
                    appendLine("  - ${code.uppercase()}: ${if (ok) "disponible" else "falta descargar"}")
                }
                appendLine()
                appendLine("Tamaño: cada modelo de traducción ocupa unos 30 MB aprox. (varía por idioma).")
                appendLine("Los diccionarios educativos y los modelos de IA grandes no se descargan.")
                appendLine()
                appendLine("Motor local disponible: ML Kit (Solo dispositivo). El texto no sale del equipo.")
            }
            if (missing.isEmpty()) {
                statusView.text = "Recursos presentes. Pulsa «Comprobar y probar sin conexión»."
                btnDownload.isEnabled = false
            } else {
                statusView.text = "Faltan ${missing.size} recurso(s): ${missing.joinToString(", ") { it.uppercase() }}"
                btnDownload.isEnabled = true
            }
            btnTest.isEnabled = true
            btnDelete.isEnabled = downloaded.isNotEmpty()
        }
    }

    private fun downloadMissing() {
        busy = true
        lifecycleScope.launch {
            statusView.text = "Descargando modelos faltantes…"
            btnDownload.isEnabled = false
            val src = sourceCode()
            val tgt = targetCode()
            val ok = withContext(Dispatchers.IO) {
                runCatching { preloadMlKitFallbackModels(src, tgt) }.getOrDefault(false)
            }
            busy = false
            statusView.text = if (ok) {
                "Descarga terminada. Verifica con la prueba local."
            } else {
                "La descarga no se completó. Revisa la conexión e inténtalo de nuevo."
            }
            refreshState()
        }
    }

    private fun verifyAndTest() {
        busy = true
        lifecycleScope.launch {
            statusView.text = "Comprobando que los archivos se puedan cargar…"
            btnTest.isEnabled = false
            val src = sourceCode()
            val tgt = targetCode()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val ready = MlKitModelPresence.hasModelsFor(src, tgt)
                    if (!ready) {
                        "Falta algún modelo de traducción para este par. Descárgalo primero."
                    } else {
                        val tm = TranslationManager(src, tgt)
                        try {
                            tm.ensureModelReady()
                            val sample = if (src == "ja") "こんにちは" else "Hello"
                            val out = tm.translate(sample)
                            if (out.isBlank()) {
                                "La prueba local no devolvió texto."
                            } else {
                                "Listo sin conexión. Prueba local: \"$sample\" → \"$out\""
                            }
                        } finally {
                            tm.close()
                        }
                    }
                }.getOrElse { e ->
                    "Error de carga del motor local: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            busy = false
            statusView.text = result
            btnTest.isEnabled = true
            btnDownload.isEnabled = true
        }
    }

    private fun deleteResources() {
        busy = true
        lifecycleScope.launch {
            statusView.text = "Eliminando los modelos de este par…"
            val codes = listOf(sourceCode(), targetCode()).distinct()
            withContext(Dispatchers.IO) {
                for (code in codes) {
                    runCatching {
                        val model = TranslateRemoteModel.Builder(code).build()
                        kotlinx.coroutines.suspendCancellableCoroutine<Unit> { cont ->
                            RemoteModelManager.getInstance().deleteDownloadedModel(model)
                                .addOnSuccessListener { if (cont.isActive) cont.resume(Unit) }
                                .addOnFailureListener { if (cont.isActive) cont.resume(Unit) }
                        }
                    }
                }
                MlKitModelPresence.invalidate()
            }
            busy = false
            statusView.text = "Recursos de este par eliminados. Otros pares no se tocaron."
            refreshState()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
