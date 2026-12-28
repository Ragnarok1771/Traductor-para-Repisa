package com.yumikata.app.translation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.Prefs
import com.yumikata.app.TranslationCache
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import java.io.IOException
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

/**
 * [GroupTranslator] as the surfaces outside the capture service hold it (the
 * camera tool, the import tool, select-to-translate): over the process's one
 * cache, so a translation made on one surface serves another; taking its
 * cache hits at the lookup, so another surface's clear between the lookup
 * and the return cannot blank them; and reporting each batch's degradation
 * to its sink, None on the same-language bypass.
 */
@RunWith(RobolectricTestRunner::class)
class GroupTranslatorTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    /** A waterfall backend that clears the shared cache while it translates:
     *  what another surface's settings change does mid-batch. */
    private class ClearingBackend(private val response: String) : TranslationBackend {
        override val id: BackendId = "clearing"
        override val priority: Int = 10
        override val displayName: String = "Clearing"
        override val requiresInternet: Boolean = true
        override val isDegradedFallback: Boolean = false
        val translateCalls = AtomicInteger(0)
        override fun isUsable(source: String, target: String): Boolean = true
        override suspend fun translate(text: String, source: String, target: String): String {
            translateCalls.incrementAndGet()
            TranslationCache.shared.clear()
            return response
        }
        override fun close() = Unit
    }

    /** A waterfall backend with a cooldown of its own, as an online service
     *  has, and a hook run as it translates: what the service's own failure,
     *  or another backend's cooldown ending, does mid-batch. */
    private class CoolingBackend(
        override val id: BackendId,
        override val priority: Int,
        private val response: String,
        private val onTranslate: () -> Unit = {},
    ) : TranslationBackend, Cooldownable {
        val cooldown = CooldownState(null, id)
        override val displayName: String = id
        override val requiresInternet: Boolean = true
        override val isDegradedFallback: Boolean = false
        val translateCalls = AtomicInteger(0)
        override fun isUsable(source: String, target: String): Boolean = true
        override suspend fun translate(text: String, source: String, target: String): String {
            translateCalls.incrementAndGet()
            onTranslate()
            return response
        }
        override fun close() = Unit
        override fun unavailableUntil(): Long? = cooldown.unavailableUntil()
        override fun unavailableDescription(): String? = cooldown.unavailableDescription()
        override fun unavailableCause(): CooldownCause? = cooldown.unavailableCause()
        override fun recordSuccess(attemptStartedAtMs: Long) = cooldown.recordSuccess(attemptStartedAtMs)
        override fun onConnectivityRestored(): Boolean = cooldown.onConnectivityRestored()
        override fun resetCooldown() = cooldown.resetCooldown()
    }

    private val waterfall = FakeOnlineBackend(id = "fake", priority = 10, displayName = "Fake", response = "waterfall")

    @Before fun setUp() {
        ctx.getSharedPreferences("yumikata_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs(ctx).setTarget("en")
        TranslationCache.shared.resetForTest()
    }

    @After fun tearDown() {
        TranslationCache.shared.resetForTest()
        TranslationBackendRegistry.close()
        ctx.getSharedPreferences("yumikata_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun pairs(list: List<GroupTranslation?>) = list.map { it?.text to it?.backendDisplayName }

    @Test fun `un glosario nuevo corrige lo guardado en otra sesion sin volver a preguntar al motor`() = runBlocking {
        val engine = FakeOnlineBackend(id = "fake", priority = 10, displayName = "Fake", response = "Dale el Staff al rey")
        TranslationBackendRegistry.init(listOf(engine))
        Prefs(ctx).setTarget("es")
        GroupTranslator.openStored(ctx)
        val text = "Give the Staff to the king right now"
        assertEquals("Dale el Staff al rey", GroupTranslator(ctx, TranslationCache.shared).translateGroupsSeparately(listOf(text)).single().text)
        TranslationCache.shared.save()
        TranslationCache.shared.resetForTest()

        Prefs(ctx).textGlossary = "Staff=Cayado"
        GroupTranslator.openStored(ctx)
        val next = GroupTranslator(ctx, TranslationCache.shared)
        assertEquals("Dale el Cayado al rey", next.cachedTranslations(listOf(text)).single()?.text)
        assertEquals("Dale el Cayado al rey", next.translateGroupsSeparately(listOf(text)).single().text)
        assertEquals(1, engine.translateCalls.get())

        Prefs(ctx).keepTranslations = false
        GroupTranslator.openStored(ctx)
        assertEquals(0L, GroupTranslator.storedBytes(ctx))
    }

    @Test fun `two surfaces over the shared cache serve each other's translations`() = runBlocking {
        TranslationBackendRegistry.init(listOf(waterfall))
        val camera = GroupTranslator(ctx, TranslationCache.shared)
        val import = GroupTranslator(ctx, TranslationCache.shared)

        assertEquals(listOf("waterfall" to "Fake"), pairs(camera.translateGroupsSeparately(listOf("一"))))
        assertEquals(1, waterfall.translateCalls.get())
        assertEquals(listOf("waterfall" to "Fake"), pairs(import.translateGroupsSeparately(listOf("一"))))
        assertEquals("the other surface's call is a cache hit", 1, waterfall.translateCalls.get())
        assertEquals(
            "and shows at once, before any wait",
            listOf("waterfall" to "Fake"), pairs(import.cachedTranslations(listOf("一"))),
        )
    }

    @Test fun `a hit taken at the lookup survives a clear made while the misses translate`() = runBlocking {
        val clearing = ClearingBackend("fresh")
        TranslationBackendRegistry.init(listOf(clearing))
        val translator = GroupTranslator(ctx, TranslationCache.shared)
        // Seeded as another surface's earlier translation would be.
        TranslationCache.shared[TranslationCache.Key("一", "ja", "en")] = "seeded" to "Seeded"

        // "一" is a hit; "二" goes to the waterfall, which clears the cache
        // on the way. The hit must come back as the hit, not as a blank.
        val result = pairs(translator.translateGroupsSeparately(listOf("一", "二")))
        assertEquals(listOf("seeded" to "Seeded", "fresh" to "Clearing"), result)
        assertEquals("only the miss went to the waterfall", 1, clearing.translateCalls.get())
        // And the miss's result, made under the configuration the clear
        // ended, was shown but not cached: it translates again.
        translator.translateGroupsSeparately(listOf("二"))
        assertEquals("not cached after the clear", 2, clearing.translateCalls.get())
    }

    // The routing identity moves while a call is out, in either direction
    // (a cooldown entered, a cooldown ended): the result in flight is shown
    // and not cached, and the next call goes to the backend now preferred.

    @Test fun `a fallback's result made while the preferred backend cooled down is not cached once that cooldown ends mid-call`() = runBlocking {
        val cloud = CoolingBackend("cloud", priority = 10, response = "cloud")
        // The fallback's call outlives the cloud's cooldown.
        val fallback = CoolingBackend("fallback", priority = 20, response = "fallback") { cloud.cooldown.resetCooldown() }
        cloud.cooldown.recordRetryAfterFailure("60", "Rate limited")
        TranslationBackendRegistry.init(listOf(cloud, fallback))
        val translator = GroupTranslator(ctx, TranslationCache.shared)

        assertEquals(listOf("fallback" to "fallback"), pairs(translator.translateGroupsSeparately(listOf("一"))))
        assertEquals(0, cloud.translateCalls.get())
        assertNull("not cached under the recovered cloud's identity", TranslationCache.shared[TranslationCache.Key("一", "ja", "en")])

        assertEquals("the next call asks the cloud", listOf("cloud" to "cloud"), pairs(translator.translateGroupsSeparately(listOf("一"))))
        assertEquals(1, cloud.translateCalls.get())
        assertEquals(1, fallback.translateCalls.get())
    }

    @Test fun `a fallback's result made as the preferred backend entered a cooldown is not cached, and the next call translates once more`() = runBlocking {
        // The cloud records its cooldown as it fails, as a real backend does.
        lateinit var cloud: CoolingBackend
        cloud = CoolingBackend("cloud", priority = 10, response = "cloud") {
            cloud.cooldown.recordRetryAfterFailure("60", "Rate limited")
            throw IOException("rate limited")
        }
        val fallback = CoolingBackend("fallback", priority = 20, response = "fallback")
        TranslationBackendRegistry.init(listOf(cloud, fallback))
        val translator = GroupTranslator(ctx, TranslationCache.shared)

        assertEquals(listOf("fallback" to "fallback"), pairs(translator.translateGroupsSeparately(listOf("一"))))
        assertNull("the one uncached batch per transition", TranslationCache.shared[TranslationCache.Key("一", "ja", "en")])

        assertEquals(listOf("fallback" to "fallback"), pairs(translator.translateGroupsSeparately(listOf("一"))))
        assertEquals("translated again, and cached now", 2, fallback.translateCalls.get())
        assertEquals("fallback" to "fallback", TranslationCache.shared[TranslationCache.Key("一", "ja", "en")])
        translator.translateGroupsSeparately(listOf("一"))
        assertEquals(2, fallback.translateCalls.get())
    }

    // A reader's request goes out before the consumer's call: a settings
    // clear between the two (the cloud's switch flipped while a capture
    // reads) ended the configuration the reader's texts were made under, so
    // the consumer shows them and caches none, whatever the generation is by
    // the time it calls.

    @Test fun `the settings hooks reach the shared cache with no service running`() = runBlocking {
        TranslationBackendRegistry.init(listOf(waterfall))
        val camera = GroupTranslator(ctx, TranslationCache.shared)
        camera.translateGroupsSeparately(listOf("一"))
        assertEquals(1, waterfall.translateCalls.get())

        // A configuration change under the same backend id (model, key, URL).
        GroupTranslator.clearShared()
        camera.translateGroupsSeparately(listOf("一"))
        assertEquals("the old configuration's translation is gone", 2, waterfall.translateCalls.get())

        // A routing change: the preferred backend differs from the one the
        // cache's identity was reconciled under. The first paint reads the
        // cache without reconciling, so without the hook it would show the
        // old backend's entry; with it the entry is gone.
        TranslationBackendRegistry.close()
        val other = FakeOnlineBackend(id = "other", priority = 5, displayName = "Other", response = "other")
        TranslationBackendRegistry.init(listOf(other))
        assertEquals(listOf("waterfall" to "Fake"), pairs(camera.cachedTranslations(listOf("一"))))
        GroupTranslator.reconcileShared(ctx)
        assertEquals(listOf<Pair<String?, String?>>(null to null), pairs(camera.cachedTranslations(listOf("一"))))
        assertEquals(listOf("other" to "Other"), pairs(camera.translateGroupsSeparately(listOf("一"))))
    }

    @Test fun `a translator with no sink translates like one with a sink`() = runBlocking {
        TranslationBackendRegistry.init(listOf(waterfall))
        val silent = GroupTranslator(ctx, TranslationCache.shared)
        assertEquals(listOf("waterfall" to "Fake", "waterfall" to "Fake"), pairs(silent.translateGroupsSeparately(listOf("一", "二"))))
    }
}
