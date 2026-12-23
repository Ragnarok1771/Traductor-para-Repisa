package com.yumikata.app.language

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Every download in the shipped catalog comes from an official host over
 * HTTPS: Hugging Face or Mozilla's model bucket, with no redirect layer in
 * between. `scripts/verify_catalog_urls.py` checks that they answer.
 */
@RunWith(RobolectricTestRunner::class)
class LanguagePackCatalogHostTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun everyCatalogUrlIsOnAnOfficialHost() {
        val catalog = LanguagePackCatalogLoader.load(ctx)
        val offenders = catalog.packs.flatMap { (id, entry) ->
            val urls = listOfNotNull(entry.url) + entry.files.orEmpty().map { it.url }
            urls.filterNot { PACKS_URL.matches(it) }.map { "$id: $it" }
        }
        assertTrue(
            "Catalog URLs off the allowed hosts :\n" + offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    private companion object {
        val PACKS_URL = Regex(
            "^https://(huggingface\\.co|storage\\.googleapis\\.com|firefox-settings-attachments\\.cdn\\.mozilla\\.net)/.+$"
        )
    }
}
