package com.lagradost.cloudstream3.ui.lite

import com.lagradost.cloudstream3.CloudStreamApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException

internal class NexoDubCatalog(read: () -> String) {
    @Serializable
    data class Entry(
        val tmdbId: Int,
        val season: Int? = null,
        val episode: Int? = null,
        val languages: Set<String>,
        val source: String,
        val reviewedOn: String,
    )

    @Serializable
    private data class Document(val version: Int, val entries: List<Entry>)

    private data class Key(val tmdbId: Int, val season: Int?, val episode: Int?)

    private val index = lazy {
        val entries = try {
            Json.decodeFromString<Document>(read()).takeIf { it.version == 1 }?.entries.orEmpty()
        } catch (_: IOException) {
            emptyList()
        } catch (_: SerializationException) {
            emptyList()
        }
        entries.groupBy { Key(it.tmdbId, it.season, it.episode) }
            .mapValues { (_, matches) -> matches.singleOrNull() }
    }

    fun find(tmdbId: Int, season: Int? = null, episode: Int? = null): Entry? {
        if (tmdbId <= 0 || (season == null) != (episode == null)) return null
        if (season != null && (season < 0 || episode == null || episode <= 0)) return null
        return index.value[Key(tmdbId, season, episode)]
    }

    suspend fun hasLat(tmdbId: Int, season: Int?, episode: Int?): Boolean {
        val entry = if (index.isInitialized()) find(tmdbId, season, episode)
        else withContext(Dispatchers.IO) { find(tmdbId, season, episode) }
        return entry?.languages?.contains("LAT") == true
    }

    companion object {
        val bundled = NexoDubCatalog {
            val assets = CloudStreamApp.context?.assets ?: throw IOException("Missing application assets")
            assets.open("nexo-dub-catalog.json").bufferedReader().use { it.readText() }
        }
    }
}
