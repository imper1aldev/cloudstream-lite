package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.APIRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoHomeCatalogTest {
    private class Provider : MainAPI() {
        override var name = "NexoStream"
        override val mainPage = mainPageOf("slow" to "First", "fast" to "Second", "error" to "Third")
        val releaseFirst = CompletableDeferred<Unit>()
        var failThird = true

        override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
            if (request.name == "First") releaseFirst.await()
            if (request.name == "Third" && failThird) throw ErrorLoadingException("Fixture failure")
            return newHomePageResponse(request.name, emptyList(), hasNext = false)
        }
    }

    @Test fun publishesReadyAndFailedSectionsWhileAnEarlierSectionIsPending() = runBlocking {
        val provider = Provider()
        val events = Channel<Pair<Int, Resource<HomePageResponse?>>>(3)
        val job = launch { APIRepository(provider).initialHomeSections().collect { events.send(it) } }
        try {
            val early = withTimeout(5_000) { List(2) { events.receive() }.toMap() }
            assertTrue(early[1] is Resource.Success)
            assertTrue(early[2] is Resource.Failure)
            provider.releaseFirst.complete(Unit)
            assertEquals(0, withTimeout(5_000) { events.receive() }.first)
        } finally {
            provider.releaseFirst.complete(Unit)
            job.cancel()
        }
    }

    @Test fun canRetryJustOneSectionWithoutWaitingForTheFirst() = runBlocking {
        val provider = Provider().apply { failThird = false }
        val results = withTimeout(5_000) { APIRepository(provider).initialHomeSections(listOf(2)).toList() }
        assertEquals(listOf(2), results.map { it.first })
        assertTrue(results.single().second is Resource.Success<*>)
    }
}
