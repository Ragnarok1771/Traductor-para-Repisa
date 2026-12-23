package com.yumikata.app.processtext

import com.yumikata.app.CaptureSession
import com.yumikata.app.CaptureState
import com.yumikata.app.translation.GroupTranslation
import com.yumikata.app.cancelledStateOrNull
import com.yumikata.app.model.PendingTranslation
import com.yumikata.app.model.TextSegments
import com.yumikata.app.model.TranslationLangContext
import com.yumikata.app.model.TranslationResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Builds a [CaptureSession] from a plain string — the PROCESS_TEXT flow's
 * stand-in for the OCR pipeline. The flow starts directly at
 * [CaptureState.Translating] (the source is known instantly; its blank
 * translatedText renders the panel's "Translating…" placeholder) and lands
 * on [CaptureState.Done] with null overlayData and null screenshotPath —
 * which keeps the panel's "Show on screen" toggle hidden and the Anki card
 * image-less, the contract this flow's no-image requirements ride on.
 */
object ProcessTextSession {

    /** [translate] is injected (the activity passes its
     *  [com.yumikata.app.translation.GroupTranslator]) so the state machine
     *  tests against a fake.
     *  [deferTranslation] (translation section hidden, source ≠ target): the
     *  session skips [translate] entirely and lands a Done whose
     *  [PendingTranslation] marks the blank translatedText as "never ran" —
     *  NOT the stuck-Translating case the blank-Done guard below fails. The
     *  panel's deferred funnel completes it on reveal via the host-supplied
     *  completeDeferred hook. No History rows on this surface, so
     *  historySessionId stays null. */
    fun build(
        text: String,
        langContext: TranslationLangContext,
        scope: CoroutineScope,
        failedMessage: String,
        deferTranslation: Boolean = false,
        translate: suspend (String) -> GroupTranslation?,
    ): CaptureSession {
        val segments = TextSegments.ofText(text)
        val state = MutableStateFlow<CaptureState>(CaptureState.Translating(text, segments))
        val job = scope.launch {
            state.value = try {
                if (deferTranslation) {
                    CaptureState.Done(
                        TranslationResult(
                            originalText = text,
                            segments = segments,
                            translatedText = "",
                            timestamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                                .format(Date()),
                            pendingTranslation = PendingTranslation(
                                groupTexts = listOf(text),
                                sourceLangId = langContext.sourceLangId,
                                targetLang = langContext.targetLang,
                            ),
                            langContext = langContext,
                        ),
                    )
                } else {
                    val d = translate(text)
                    if (d == null || d.text.isEmpty()) {
                        // A Done with blank translatedText (and no pending)
                        // renders as a permanently stuck "Translating…" —
                        // fail instead.
                        CaptureState.Failed(failedMessage)
                    } else {
                        CaptureState.Done(
                            TranslationResult(
                                originalText = text,
                                segments = segments,
                                translatedText = d.text,
                                timestamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                                    .format(Date()),
                                note = d.note,
                                backendDisplayName = d.backendDisplayName,
                                langContext = langContext,
                            ),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CaptureState.Failed(e.message ?: failedMessage)
            }
        }
        job.invokeOnCompletion { cause ->
            cancelledStateOrNull(cause, state.value)?.let { state.value = it }
        }
        return CaptureSession(state.asStateFlow(), job)
    }
}
