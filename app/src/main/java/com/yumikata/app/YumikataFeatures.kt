package com.yumikata.app

/**
 * Yumikata feature switches.
 *
 * Yumikata is a game translator only. Learning-oriented features inherited
 * from PlayTranslate (Anki, Yomitan, camera translation, furigana/pinyin
 * study aids, dictionary lookup, game-audio recording for flashcards) stay
 * in the code base while OCR / translation still need them, but their UI
 * entries are hidden. See DECISIONS.md.
 */
object YumikataFeatures {
    /** Ask, Anki, Yomitan and text-to-speech cells in Settings. */
    const val LEARNING_TOOLS: Boolean = false
    /** Game-audio recording row in Settings (only fed Anki sentence cards). */
    const val GAME_AUDIO: Boolean = false
    /** In-app self-update: disabled, the upstream check targets PlayTranslate. */
    const val SELF_UPDATE: Boolean = false
    /** PlayTranslate Cloud (accounts, remote OCR/translation): off for Yumikata. */
    const val CLOUD: Boolean = false
    /** MNN OCR packs (Meiki, PaddleOCR): native lib missing in 0.1.0, so the
     *  bundled ML Kit OCR engine is always used. */
    const val NATIVE_OCR: Boolean = false
    /** Bergamot / MNN LLM translators: native libs missing in 0.1.0. */
    const val NATIVE_TRANSLATION: Boolean = false
    /** Launch-time "language pack updates available" prompt. Off in 0.1.0:
     *  the upstream catalog marks installed packs stale without blocking use. */
    const val PACK_UPGRADE_PROMPTS: Boolean = false
    /** 0.2.0: open directly on the home screen; no mandatory onboarding.
     *  Permissions and models are requested on demand. */
    const val SKIP_ONBOARDING: Boolean = true
    /** Smart in-place overlay: sample the game's background and text colors
     *  for each OCR block instead of painting flat black boxes. */
    const val SMART_OVERLAY_COLORS: Boolean = true
}
