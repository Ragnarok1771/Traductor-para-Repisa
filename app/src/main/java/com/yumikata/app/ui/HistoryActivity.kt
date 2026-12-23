package com.yumikata.app.ui

import com.yumikata.app.language.UI_LOCALE
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.BitmapFactory
import android.widget.ImageView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.yumikata.app.CaptureService
import com.yumikata.app.Prefs
import com.yumikata.app.translationlog.HistoryImageStore
import com.yumikata.app.translationlog.TranslationHistoryStore
import com.yumikata.app.translationlog.TranslationHistoryStore.HistoryEntry
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Últimas traducciones guardadas, si el historial está activado. */
class HistoryActivity : PageActivity() {

    override val pageTitle = "Historial"
    private var entries: List<HistoryEntry>? = null
    private var limit = PAGE

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                TranslationHistoryStore.revision.collectLatest {
                    load()
                }
            }
        }
    }

    private suspend fun load() {
        entries = TranslationHistoryStore.recent(this, limit)
        redraw()
    }

    override fun content(page: Page) = with(page) {
        val list = entries ?: return
        if (list.isEmpty()) {
            note(
                if (Prefs(this@HistoryActivity).translationHistoryEnabled) "Todavía no hay traducciones guardadas."
                else "El historial está apagado. Se activa en Privacidad y permisos.",
            )
        }
        val day = DateFormat.getDateInstance(DateFormat.LONG, UI_LOCALE)
        val time = DateFormat.getTimeInstance(DateFormat.SHORT)
        list.groupBy { day.format(Date(it.atMs)) }.forEach { (date, rows) ->
            section(date)
            rows.forEach { e ->
                row(e.translation ?: e.sourceText, e.sourceText.takeIf { e.translation != null }, time.format(Date(e.atMs))) {
                    actions(e)
                }
            }
        }
        if (list.size == limit) button("Ver más antiguas", primary = false) {
            limit += PAGE
            lifecycleScope.launch { load() }
        }
    }

    private fun actions(e: HistoryEntry) {
        val image = HistoryImageStore.fileFor(this, e.sessionId).takeIf { it.isFile }
        pick(
            e.sourceText.take(60),
            listOfNotNull(1 to "Copiar", if (image != null) 2 to "Ver la imagen" else null, 3 to "Borrar"), null,
        ) { action ->
            when (action) {
                1 -> getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Traductor", listOfNotNull(e.sourceText, e.translation).joinToString("\n")))
                2 -> com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setView(ImageView(this).apply {
                        adjustViewBounds = true
                        setImageBitmap(BitmapFactory.decodeFile(image!!.path))
                        contentDescription = "Captura guardada"
                    })
                    .setPositiveButton("Cerrar", null).show()
                3 -> lifecycleScope.launch {
                    TranslationHistoryStore.delete(this@HistoryActivity, e.id)
                    CaptureService.instance?.translationLogRecorderIfInitialized?.onEntryDeleted(e.normKey)
                }
            }
        }
    }

    private companion object { const val PAGE = 200 }
}

/** Muestra un documento incluido en la app: la licencia y los créditos. */
class DocumentActivity : PageActivity() {
    override val pageTitle get() = intent.getStringExtra("title").orEmpty()
    override fun content(page: Page) {
        val text = assets.open(intent.getStringExtra("asset")!!).bufferedReader().use { it.readText() }
        page.add(label(text, 12.5f, com.yumikata.app.R.attr.ptText).apply { setTextIsSelectable(true) })
    }
}
