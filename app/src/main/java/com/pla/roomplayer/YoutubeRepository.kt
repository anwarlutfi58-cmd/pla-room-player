package com.pla.roomplayer

import android.util.Log
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * Layered YouTube search + audio-stream resolution for request songs.
 * No official API key. Chain (empty from one source = move on, never a
 * silent "no results"):
 *   1. NewPipeExtractor (search + audio streams)
 *   2. Invidious public instances (dynamic list)
 * When every source fails, [SearchFailedException] is thrown with a
 * short per-source detail so the queue can record an honest reason.
 *
 * All calls are blocking and must run on a background thread.
 */
object YoutubeRepository {
    private const val TAG = "PLA-Room-Search"
    @Volatile private var initialized = false
    private val streamCache = mutableMapOf<String, String>()

    /** Streaming quality chosen by the host in Settings. */
    @Volatile
    var streamingQuality: StreamingQuality = StreamingQuality.MENENGAH

    @Synchronized
    private fun ensureInit() {
        if (!initialized) {
            NewPipe.init(DownloaderImpl(), Localization.DEFAULT, ContentCountry("US"))
            initialized = true
        }
    }

    /** Top songs for a request query; the queue plays the first result. */
    fun search(query: String): List<Song> {
        val (source, results) = SearchChain.firstNonEmpty(
            listOf(
                "NewPipe" to { searchViaExtractor(query) },
                "Invidious" to { InvidiousFallback.search(query) }
            )
        )
        Log.i(TAG, "search '$query' OK via $source: ${results.size} hasil, pertama='${results.firstOrNull()?.title}'")
        return results
    }

    private fun searchViaExtractor(query: String): List<Song> {
        ensureInit()
        val service = NewPipe.getService(ServiceList.YouTube.serviceId)
        val handler = service.searchQHFactory.fromQuery(
            query,
            listOf(YoutubeSearchQueryHandlerFactory.VIDEOS),
            ""
        )
        val extractor = service.getSearchExtractor(handler)
        extractor.fetchPage()
        return extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .map { item ->
                Song(
                    id = videoIdOf(item.url),
                    title = item.name ?: "(tanpa judul)",
                    channel = item.uploaderName ?: "",
                    durationSeconds = item.duration,
                    thumbnailUrl = item.thumbnails.maxByOrNull { it.height }?.url ?: "",
                    pageUrl = item.url
                )
            }
    }

    private fun cacheKey(song: Song): String = "${song.id}|${streamingQuality.name}"

    /** Direct audio-only stream URL at the host's streaming quality. */
    fun resolveAudioUrl(song: Song): String {
        streamCache[cacheKey(song)]?.let { return it }
        val quality = streamingQuality
        val (source, url) = SearchChain.firstSuccess(
            listOf(
                "NewPipe" to { resolveViaExtractor(song, quality) },
                "Invidious" to { InvidiousFallback.resolveAudioUrl(song.id, quality) }
            )
        )
        Log.i(TAG, "audio '${song.title}' OK via $source (kualitas $quality)")
        streamCache[cacheKey(song)] = url
        return url
    }

    private fun resolveViaExtractor(song: Song, quality: StreamingQuality): String {
        ensureInit()
        val service = NewPipe.getService(ServiceList.YouTube.serviceId)
        val extractor = service.getStreamExtractor(song.pageUrl)
        extractor.fetchPage()
        val streams = extractor.audioStreams.filter { !it.content.isNullOrBlank() }
        val best = AudioQualityPolicy.pick(streams, quality, { it.bitrate.toLong() }, { true })
            ?: throw IllegalStateException("Aliran audio tidak ditemukan untuk lagu ini.")
        return best.content
    }

    fun clearCachedStream(song: Song) {
        streamCache.keys.removeAll { it.startsWith("${song.id}|") }
    }

    private fun videoIdOf(url: String): String {
        val match = Regex("[?&]v=([A-Za-z0-9_-]{6,})").find(url)
        return match?.groupValues?.get(1) ?: url
    }
}
