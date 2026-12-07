package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.ui.lite.NexoDubCatalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class NexoDubCatalogTest {
    @Test fun packagedCatalogUsesExactMovieOrEpisodeIdentity() {
        val asset = File("src/main/assets/nexo-dub-catalog.json")
        val catalog = NexoDubCatalog { asset.readText() }
        assertTrue(catalog.find(354912)?.languages?.contains("LAT") == true) // Coco
        assertTrue(catalog.find(312359, 1, 1)?.languages?.contains("LAT") == true) // Beerus
        assertTrue(catalog.find(93405, 1, 1)?.languages?.contains("LAT") == true) // Squid Game
        assertTrue(catalog.find(87108, 1, 5)?.languages?.contains("LAT") == true) // Chernobyl
        assertNull(catalog.find(312359))
        assertNull(catalog.find(312359, 1, 99))
        assertNull(catalog.find(62715, 1, 1)) // The original Dragon Ball Super
        assertNull(catalog.find(354912, 1, 1))
    }

    @Test fun sharesOneReadAcrossConcurrentLookupsIncludingMisses() {
        val reads = AtomicInteger()
        val catalog = NexoDubCatalog { reads.incrementAndGet(); """{"version":1,"entries":[]}""" }
        val executor = Executors.newFixedThreadPool(4)
        try {
            val results = executor.invokeAll((1..8).map { id -> Callable { catalog.find(id) } })
            assertTrue(results.all { it.get() == null })
            assertEquals(1, reads.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun missingOrInvalidAssetDoesNotRetryDuringPlayback() {
        val reads = AtomicInteger()
        val catalog = NexoDubCatalog { reads.incrementAndGet(); throw IOException("Missing") }
        repeat(2) { assertNull(catalog.find(1)) }
        assertEquals(1, reads.get())
        assertNull(NexoDubCatalog { "invalid json" }.find(1))
    }

    @Test fun onlyUnambiguousLatEvidenceEnablesTheDocumentedWindow() = runBlocking {
        val episode = """{"tmdbId":1,"season":0,"episode":1,"languages":["LAT"],"source":"fixture","reviewedOn":"2026-12-06"}"""
        val korean = """{"tmdbId":2,"languages":["KOR"],"source":"fixture","reviewedOn":"2026-12-06"}"""
        val catalog = NexoDubCatalog { """{"version":1,"entries":[$episode,$episode,$korean]}""" }
        assertNull(catalog.find(1, 0, 1))
        assertEquals(setOf("KOR"), catalog.find(2)?.languages)
        assertFalse(catalog.hasLat(2, null, null))
        assertFalse(catalog.hasLat(2, 1, null))
    }
}
