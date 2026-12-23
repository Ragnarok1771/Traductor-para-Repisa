package com.yumikata.app.audio

import android.content.Context
import com.yumikata.app.language.SourceLanguageEngines
import com.yumikata.app.tts.ttsTextForWord

/**
 * The single place that turns an [AudioRequest] into the text fed to TTS, so the
 * old call sites and the new [AudioSource]s can't drift apart:
 *  - WORD → reading-aware [ttsTextForWord] (JA kana swap so audio matches furigana).
 *  - SENTENCE → the language engine's `spokenForm` (e.g. JA kanji→kana), under
 *    the request's card reading override when it has one.
 */
object SpokenText {
    suspend fun forRequest(ctx: Context, req: AudioRequest): String = when (req.kind) {
        AudioRequest.Kind.WORD -> ttsTextForWord(req.surface, req.reading, req.lang)
        AudioRequest.Kind.SENTENCE ->
            SourceLanguageEngines.get(ctx, req.lang).spokenForm(req.surface, req.readingOverride)
    }
}
