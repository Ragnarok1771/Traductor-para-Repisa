package com.yumikata.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [TranslationCache]. Pure JVM; no Android framework.
 *
 * Guards the two load-bearing properties that `CaptureService` relies on:
 *  - pair-keying (same text under a different language pair misses), and
 *  - backend-toggle invalidation (adding or removing a DeepL key clears
 *    cached entries that were produced under the previous preference).
 *
 * Both are behaviors the user-facing translation pipeline depends on; a
 * silent regression would serve stale results and be hard to spot.
 */
class TranslationCacheTest {

    private fun key(text: String, source: String = "ja", target: String = "en") =
        TranslationCache.Key(text, source, target)

    // ── Core cache semantics ─────────────────────────────────────────────

    @Test fun `get returns null for an uncached key`() {
        val cache = TranslationCache()
        assertNull(cache[key("hello")])
    }

    @Test fun `put then get returns the stored entry`() {
        val cache = TranslationCache()
        cache[key("hello")] = "こんにちは" to null
        assertEquals("こんにちは" to null, cache[key("hello")])
    }

    @Test fun `contains reflects put and remains false for unrelated keys`() {
        val cache = TranslationCache()
        cache[key("hello")] = "こんにちは" to null
        assertTrue(key("hello") in cache)
        assertFalse(key("goodbye") in cache)
    }

    // ── Pair keying ──────────────────────────────────────────────────────

    @Test fun `same text under different target is a miss`() {
        val cache = TranslationCache()
        cache[key("hello", target = "en")] = "hello_en" to null
        assertNull(cache[key("hello", target = "es")])
    }

    @Test fun `same text under different source is a miss`() {
        val cache = TranslationCache()
        cache[key("ABC", source = "ja")] = "ja_abc" to null
        assertNull(cache[key("ABC", source = "zh")])
    }

    @Test fun `both pair entries coexist independently`() {
        val cache = TranslationCache()
        cache[key("hello", target = "en")] = "english" to null
        cache[key("hello", target = "es")] = "hola" to null
        assertEquals("english" to null, cache[key("hello", target = "en")])
        assertEquals("hola" to null, cache[key("hello", target = "es")])
    }

    // ── LRU bound ─────────────────────────────────────────────────────────

    @Test fun `LRU evicts oldest entry beyond capacity`() {
        val cache = TranslationCache(capacity = 3)
        cache[key("a")] = "A" to null
        cache[key("b")] = "B" to null
        cache[key("c")] = "C" to null
        cache[key("d")] = "D" to null  // evicts "a"
        assertNull(cache[key("a")])
        assertEquals("B" to null, cache[key("b")])
        assertEquals("C" to null, cache[key("c")])
        assertEquals("D" to null, cache[key("d")])
    }

    // ── Backend-toggle invalidation ──────────────────────────────────────

    @Test fun `reconcilePreferredBackend is a no-op on first call`() {
        val cache = TranslationCache()
        cache[key("hello")] = "hello_en" to null
        cache.reconcilePreferredBackend("lingva")
        // First call: no prior preference to compare against.
        assertEquals("hello_en" to null, cache[key("hello")])
    }

    @Test fun `reconcilePreferredBackend is a no-op when unchanged`() {
        val cache = TranslationCache()
        cache.reconcilePreferredBackend("lingva")
        cache[key("hello")] = "hello_en" to null
        cache.reconcilePreferredBackend("lingva")
        assertEquals("hello_en" to null, cache[key("hello")])
    }

    @Test fun `reconcilePreferredBackend clears cache on transition`() {
        val cache = TranslationCache()
        cache.reconcilePreferredBackend("lingva")
        cache[key("hello")] = "lingva_hello" to null
        cache.reconcilePreferredBackend("deepl")
        assertNull(cache[key("hello")])
    }

    @Test fun `reconcilePreferredBackend clears again on toggle back`() {
        val cache = TranslationCache()
        cache.reconcilePreferredBackend("lingva")
        cache[key("hello")] = "lingva_hello" to null
        cache.reconcilePreferredBackend("deepl")  // clears
        cache[key("hello")] = "deepl_hello" to null
        cache.reconcilePreferredBackend("lingva")  // clears again
        assertNull(cache[key("hello")])
    }

    // ── The process's one cache ─────────────────────────────────────────

    @Test fun `shared is one instance, and resetForTest drops entries and the identity`() {
        assertTrue(TranslationCache.shared === TranslationCache.shared)
        val cache = TranslationCache()
        cache[key("hello")] = "こんにちは" to null
        cache.reconcilePreferredBackend("a")
        cache.resetForTest()
        assertNull("entries dropped", cache[key("hello")])
        // The identity is dropped too: the next reconcile is a first call,
        // which never clears.
        cache[key("again")] = "また" to null
        cache.reconcilePreferredBackend("b")
        assertEquals("また" to null, cache[key("again")])
    }

    @Test fun `every clear ends the generation a write was read under, a configuration clear and an identity clear alike`() {
        val cache = TranslationCache()
        val gen = cache.configGeneration
        assertTrue(cache.setIfConfigUnchanged(key("a"), "A" to null, gen))
        assertEquals("A" to null, cache[key("a")])

        // The first reconcile and an unchanged one clear nothing and count nothing.
        cache.reconcilePreferredBackend("x")
        cache.reconcilePreferredBackend("x")
        assertEquals(gen, cache.configGeneration)
        assertEquals("A" to null, cache[key("a")])

        cache.reconcilePreferredBackend("y") // the identity moved: clears the entries
        assertNull(cache[key("a")])
        assertEquals("the identity's clear counts", gen + 1, cache.configGeneration)
        assertFalse("made under the routing the move ended", cache.setIfConfigUnchanged(key("b"), "B" to null, gen))
        assertNull(cache[key("b")])
        assertTrue(cache.setIfConfigUnchanged(key("b"), "B" to null, cache.configGeneration))

        cache.clear()
        assertEquals(gen + 2, cache.configGeneration)
        assertFalse("made under the configuration the clear ended", cache.setIfConfigUnchanged(key("c"), "C" to null, gen + 1))
        assertNull(cache[key("c")])
        assertTrue(cache.setIfConfigUnchanged(key("c"), "C" to null, cache.configGeneration))
    }

    @Test fun `concurrent readers and writers see a consistent cache`() {
        val cache = TranslationCache(capacity = 64)
        val threads = (0 until 4).map { t ->
            Thread {
                repeat(2_000) { i ->
                    val k = key("t$t-${i % 100}")
                    cache[k] = "v" to null
                    cache[k]
                    cache.contains(k)
                    if (i % 500 == 0) cache.reconcilePreferredBackend("id-${i / 500}")
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertTrue(cache.size() <= 64)
    }
}

/** La caché que queda en la consola de una sesión a la siguiente. */
class StoredTranslationsTest {

    @org.junit.Rule @JvmField val dir = org.junit.rules.TemporaryFolder()
    private val file get() = java.io.File(dir.root, "t.cache")
    private fun key(text: String, target: String = "es") = TranslationCache.Key(text, "en", target)

    private fun session(engine: String = "bergamot", version: String = "110", block: TranslationCache.() -> Unit = {}) =
        TranslationCache(capacity = 3).apply { attach(file, version); reconcilePreferredBackend(engine); block(); save() }

    @Test fun `lo traducido vale en la sesion siguiente, por idioma`() {
        session { this[key("Hello")] = "Hola" to "Bergamot"; this[key("こんにちは", "fr")] = "Bonjour" to null }
        val next = session()
        assertEquals("Hola" to "Bergamot", next[key("Hello")])
        assertEquals("Bonjour" to null, next[key("こんにちは", "fr")])
        assertNull(next[key("Hello", "fr")])
    }

    @Test fun `otro motor u otra version empiezan de cero`() {
        session { this[key("Hello")] = "Hola" to null }
        assertNull(session(engine = "mlkit")[key("Hello")])
        session { this[key("Hello")] = "Hola" to null }
        assertNull(session(version = "111")[key("Hello")])
    }

    @Test fun `tiene tope y se van las mas viejas`() {
        session { for (t in listOf("a", "b", "c", "d")) this[key(t)] = t to null }
        val next = session()
        assertEquals(3, next.size())
        assertNull(next[key("a")])
    }

    @Test fun `vaciar y dejar de guardar borran el archivo, y uno roto no estorba`() {
        session { this[key("Hello")] = "Hola" to null }.clear()
        assertFalse(file.exists())
        session { this[key("Hello")] = "Hola" to null }.detach()
        assertFalse(file.exists())
        session { this[key("Hello")] = "Hola" to null }
        file.writeBytes(file.readBytes().copyOf(20))
        assertEquals(0, session().size())
    }
}
