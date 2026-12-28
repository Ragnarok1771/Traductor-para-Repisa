package com.yumikata.app

/**
 * LRU cache of past translations keyed by the `(text, source, target)`
 * triple so cross-pair stale reads are impossible by construction. A
 * cached JA→EN gloss can never be served for a JA→ES lookup.
 *
 * The ROUTING IDENTITY — the preferred backend's id plus the short-text
 * routing policy knobs, built by [routingIdentity] — is tracked separately
 * via [reconcilePreferredBackend]. Any identity change clears the cache so
 * translations produced under the old routing (a different preferred
 * backend, or shorts served offline under a policy the user has since
 * flipped) aren't shadowed into the new one. Pair changes are NOT handled
 * here — the key does that job.
 *
 * Those consumers run on different dispatchers (the service on Main, the tools on Default), so every
 * method is synchronized on the instance; [reconcilePreferredBackend] is one atomic step, and [get]
 * too, since the access-ordered LRU moves an entry on every read.
 *
 * [configGeneration] counts every clear, of either kind; whoever makes a result reads it before the
 * request goes out (the waterfall at its lookup, after its own reconcile)
 * and the write goes through [setIfConfigUnchanged] with that value, so such a result is shown but
 * never cached. The identity's clear counts in both directions: a cooldown entered during a call
 * moves the identity to the fallback whose result is in flight, which would have been right to cache,
 * but a cooldown ending during a call moves it to the recovered backend, under whose identity the
 * fallback's result would then sit until evicted, serving where the recovered backend should (Codex
 * adversarial review, 2026-10-21). One rule for both costs one uncached batch per transition; telling
 * them apart would need each result's backend at the write.
 */
class TranslationCache(private val capacity: Int = 3_000) {

    companion object {
        /** The process's one cache. */
        val shared = TranslationCache()

        private const val FORMAT = 1
        /** Traducciones nuevas tras las que se guarda sin esperar a que se detenga la sesión. */
        private const val SAVE_EVERY = 40
        private const val MAX_TEXT = 4_000
    }

    data class Key(val text: String, val source: String, val target: String)

    /** Value is the translated text and the display name of the backend that
     *  produced it (used to render "Translated by …" on cache hits). Degraded
     *  ML Kit fallback results are never written here — the caller's write
     *  gate (`outcome.note == null && outcome.displacedLlmId == null`) keeps
     *  this slot to online/on-device-LLM wins so an online backend can
     *  reclaim the slot when it recovers. */
    private val lru = object : LinkedHashMap<Key, Pair<String, String?>>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Pair<String, String?>>?): Boolean =
            size > capacity
    }

    private var lastPreferredBackend: String? = null

    // ── En disco ─────────────────────────────────────────────────────────

    private var store: java.io.File? = null
    private var version = ""
    private var unsaved = 0
    private val writing = Any()

    /**
     * Guarda en [file] lo que se traduzca y recupera lo que hubiera. Solo vale si es de esta [version] de la app, que trae sus motores.
     * Lo guardado es lo que contestó el motor, antes del glosario: un glosario nuevo se aplica también sobre ello.
     */
    fun attach(file: java.io.File, version: String) = synchronized(writing) {
        val loaded = LinkedHashMap<Key, Pair<String, String?>>()
        var identity: String? = null
        if (file.exists()) try {
            java.io.DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() == FORMAT && input.readUTF() == version) {
                    identity = input.readUTF()
                    repeat(input.readInt()) {
                        val key = Key(input.readUTF(), input.readUTF(), input.readUTF())
                        loaded[key] = input.readUTF() to input.readUTF().ifEmpty { null }
                    }
                }
            }
        } catch (e: java.io.IOException) {
            loaded.clear() // a medio escribir: se empieza de nuevo
        }
        synchronized(this) {
            store = file
            this.version = version
            if (identity != null && (lastPreferredBackend ?: identity) == identity) {
                lastPreferredBackend = identity
                for ((key, value) in loaded) if (key !in lru) lru[key] = value
            }
        }
    }

    /** Deja de guardar y borra lo guardado. */
    fun detach() = synchronized(writing) {
        synchronized(this) { store.also { store = null } }?.delete()
    }

    /** Escribe lo pendiente. Toca el disco: nunca en el hilo principal. */
    fun save(): Unit = synchronized(writing) {
        val file: java.io.File
        val identity: String
        val entries: List<Pair<Key, Pair<String, String?>>>
        synchronized(this) {
            file = store ?: return
            if (unsaved == 0) return
            unsaved = 0
            identity = lastPreferredBackend ?: return
            entries = lru.entries.filter { it.key.text.length + it.value.first.length < MAX_TEXT }.map { it.key to it.value }
        }
        val temp = java.io.File(file.path + ".nuevo")
        try {
            java.io.DataOutputStream(temp.outputStream().buffered()).use { out ->
                out.writeInt(FORMAT)
                out.writeUTF(version)
                out.writeUTF(identity)
                out.writeInt(entries.size)
                for ((key, value) in entries) {
                    for (part in listOf(key.text, key.source, key.target, value.first, value.second.orEmpty())) out.writeUTF(part)
                }
            }
            if (!temp.renameTo(file)) temp.delete()
        } catch (e: java.io.IOException) {
            temp.delete() // sin sitio en el disco: se pierde la caché, no la traducción
            Unit
    }
    }

    private fun wrote() {
        unsaved++
        if (store != null && unsaved % SAVE_EVERY == 0) kotlin.concurrent.thread(name = "cache-guardar") { save() }
    }

    private var generation = 0

    /** The number of clears so far, configuration ([clear]) and identity
     *  ([reconcilePreferredBackend]) alike; see the class doc. */
    val configGeneration: Int
        @Synchronized get() = generation

    @Synchronized
    operator fun get(key: Key): Pair<String, String?>? = lru[key]

    /** [set], unless a clear happened since the caller read
     *  [configGeneration] as [generation]: the value was made under the
     *  configuration or the routing that clear ended. Returns whether it
     *  wrote. */
    @Synchronized
    fun setIfConfigUnchanged(key: Key, value: Pair<String, String?>, generation: Int): Boolean {
        if (generation != this.generation) return false
        lru[key] = value
        wrote()
        return true
    }

    @Synchronized
    operator fun set(key: Key, value: Pair<String, String?>) {
        lru[key] = value
        wrote()
    }

    @Synchronized
    operator fun contains(key: Key): Boolean = key in lru

    @Synchronized
    fun size(): Int = lru.size

    /**
     * Called at the top of each translation waterfall. If [preferredBackend]
     * differs from the last-seen value, the cache is cleared — a backend
     * toggle (adding or removing a DeepL key) shouldn't serve results from
     * the previous backend. No-op on first call and when the preference
     * hasn't changed. The clear counts a generation, as [clear]'s does, so
     * a result in flight across the move is shown but never cached (the
     * class doc).
     */
    @Synchronized
    fun reconcilePreferredBackend(preferredBackend: String) {
        if (lastPreferredBackend != null && lastPreferredBackend != preferredBackend) {
            lru.clear()
            generation++
        }
        lastPreferredBackend = preferredBackend
    }

    /**
     * Force-clear every cached entry. Used by configuration changes that
     * [reconcilePreferredBackend] can't catch — e.g. an LLM backend's model
     * or API key changing while the backend id stays "openai"/"gemini".
     * Without this, cached entries produced by the old config keep getting
     * served after the user explicitly switched to a different model.
     */
    @Synchronized
    fun clear() {
        lru.clear()
        generation++
        store?.delete()
        unsaved = 0
    }

    /** For tests of the [shared] instance: every entry and the routing
     *  identity dropped, so a test starts from the empty cache a fresh
     *  process has. */
    @Synchronized
    fun resetForTest() {
        store = null
        lru.clear()
        lastPreferredBackend = null
        generation++
    }
}
