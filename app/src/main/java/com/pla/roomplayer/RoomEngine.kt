package com.pla.roomplayer

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The room brain: TikTok comment text in -> parsed request -> YouTube
 * search -> FIFO queue -> background playback via MediaController.
 *
 * Comments without a trigger are ignored COMPLETELY (no status change,
 * no reply anywhere — this app never writes anything into TikTok).
 * All state changes are announced to listeners as plain status text;
 * the user's own screen reader (CSR/TalkBack) reads them. No TTS.
 */
object RoomEngine {
    private const val TAG = "PLA-Room"

    interface Listener {
        fun onQueueChanged()
        fun onStatus(message: String)
    }

    private val listeners = CopyOnWriteArraySet<Listener>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val dedup = RequestDedup()

    private var appContext: Context? = null
    private var queue: RequestQueue? = null
    private var controller: MediaController? = null
    private var pendingPlay = false
    private var retriedSongId: String? = null

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) onCurrentFinished()
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            val current = queue?.playing() ?: return
            val song = current.song
            if (song != null && retriedSongId != song.id) {
                retriedSongId = song.id
                YoutubeRepository.clearCachedStream(song)
                status("Aliran lagu terputus, mencoba memuat ulang: ${song.title}")
                playRequest(current, alreadyMarked = true)
            } else {
                status("Gagal memutar lagu request dari ${current.username}, dilewati.")
                queue?.skip(current.id)
                persist()
                notifyQueue()
                playNext()
            }
        }
    }

    fun addListener(l: Listener) = listeners.add(l)
    fun removeListener(l: Listener) = listeners.remove(l)

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        queue = RoomStore.loadQueue(context.applicationContext)
        YoutubeRepository.streamingQuality = RoomStore.streamingQuality(context.applicationContext)
    }

    fun queue(): RequestQueue {
        checkNotNull(queue) { "RoomEngine belum di-init" }
        return queue!!
    }

    fun attachController(ctrl: MediaController) {
        if (controller == ctrl) return
        controller?.removeListener(playerListener)
        controller = ctrl
        ctrl.addListener(playerListener)
        if (pendingPlay) {
            pendingPlay = false
            playNext()
        }
    }

    /** Entry point for the accessibility service: one raw on-screen text. */
    fun onRawText(context: Context, rawText: String) {
        init(context)
        val ctx = appContext ?: return
        if (!RoomStore.roomModeEnabled(ctx)) return
        scope.launch {
            val parsed = RequestParser.parse(rawText) ?: run {
                // Not a request: stay completely silent. Only trigger-like
                // texts are noted in the "last read" log for diagnosis.
                val lower = rawText.lowercase()
                if (lower.contains("!req") || lower.contains("play req")) {
                    RoomStore.addLastComment(ctx, rawText)
                    notifyQueue()
                }
                return@launch
            }
            RoomStore.addLastComment(ctx, rawText)
            val username = parsed.username?.takeIf { it.isNotBlank() } ?: UNKNOWN_USER
            val now = System.currentTimeMillis()
            if (!dedup.accept(username, parsed.query, now)) {
                Log.i(TAG, "Duplikat layar ditahan: $username / ${parsed.query}")
                return@launch
            }
            val limit = RoomStore.perUserLimit(ctx)
            when (val result = queue().enqueue(username, parsed.query, limit, now)) {
                is EnqueueResult.RejectedFull -> {
                    persist()
                    notifyQueue()
                    status("Request dari $username ditolak: antrean menunggu pengguna ini sudah penuh (batas $limit).")
                }
                is EnqueueResult.Accepted -> {
                    persist()
                    notifyQueue()
                    status("Request dari $username: ${parsed.query}. Sedang dicari lagunya.")
                    resolveRequest(ctx, result.request.id, parsed.query)
                }
            }
        }
    }

    private fun resolveRequest(ctx: Context, requestId: Long, query: String) {
        scope.launch {
            val song = try {
                withContext(Dispatchers.IO) { YoutubeRepository.search(query).firstOrNull() }
            } catch (e: Exception) {
                Log.i(TAG, "Pencarian request '$query' gagal: ${e.message}")
                null
            }
            if (song == null) {
                queue().resolve(requestId, null, "Tidak ditemukan dari semua sumber pencarian.")
                persist()
                notifyQueue()
                status("Lagu untuk request \"$query\" tidak ditemukan.")
            } else {
                queue().resolve(requestId, song)
                persist()
                notifyQueue()
                status("Request masuk antrean: ${song.title}, dari ${queue().all().firstOrNull { it.id == requestId }?.username ?: UNKNOWN_USER}.")
                playNext()
            }
            // Keep the store in sync if the host changed quality meanwhile.
            YoutubeRepository.streamingQuality = RoomStore.streamingQuality(ctx)
        }
    }

    /** Start the next waiting request when nothing is playing. */
    fun playNext() {
        val q = queue ?: return
        if (q.playing() != null) return
        val next = q.nextWaiting() ?: return
        playRequest(next, alreadyMarked = false)
    }

    private fun playRequest(request: RoomRequest, alreadyMarked: Boolean) {
        val song = request.song ?: return
        val ctrl = controller
        if (ctrl == null) {
            pendingPlay = true
            status("Menghubungkan ke pemutar, request ${song.title} disiapkan.")
            return
        }
        if (!alreadyMarked) {
            queue().markPlaying(request.id)
            persist()
            notifyQueue()
        }
        status("Memuat lagu: ${song.title}")
        scope.launch {
            try {
                val url = withContext(Dispatchers.IO) { YoutubeRepository.resolveAudioUrl(song) }
                val item = MediaItem.Builder()
                    .setUri(Uri.parse(url))
                    .setMediaId(song.id)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(song.title)
                            .setArtist(song.channel)
                            .setArtworkUri(if (song.thumbnailUrl.isBlank()) null else Uri.parse(song.thumbnailUrl))
                            .build()
                    )
                    .build()
                ctrl.setMediaItem(item)
                ctrl.prepare()
                ctrl.play()
                retriedSongId = null
                status("Diputar: ${song.title}, request dari ${request.username}.")
            } catch (e: Exception) {
                status("Gagal memutar lagu request dari ${request.username}. ${e.message ?: "Periksa koneksi internet."}")
                queue().skip(request.id)
                persist()
                notifyQueue()
                playNext()
            }
        }
    }

    fun togglePlayPause() {
        val ctrl = controller ?: run {
            status("Pemutar belum terhubung, coba lagi sebentar.")
            return
        }
        if (ctrl.isPlaying) ctrl.pause() else {
            if (queue?.playing() == null) playNext() else ctrl.play()
        }
        notifyQueue()
    }

    fun isPlaying(): Boolean = controller?.isPlaying == true

    /** Host control: skip the song that is playing now. */
    fun skipCurrent() {
        val current = queue?.playing()
        if (current == null) {
            status("Tidak ada lagu yang sedang diputar.")
            return
        }
        queue().skip(current.id)
        persist()
        controller?.stop()
        status("Dilewati: ${current.song?.title ?: current.query}")
        notifyQueue()
        playNext()
    }

    fun removeRequest(id: Long) {
        val target = queue().all().firstOrNull { it.id == id } ?: return
        val wasPlaying = target.status == RequestStatus.PLAYING
        queue().remove(id)
        persist()
        if (wasPlaying) {
            controller?.stop()
            status("Request yang sedang diputar dihapus.")
            notifyQueue()
            playNext()
        } else {
            status("Request dihapus: ${target.query}, dari ${target.username}.")
            notifyQueue()
        }
    }

    /** Host control: clear the queue (waiting + finished), keep what is playing. */
    fun clearQueue() {
        queue().clearExceptPlaying()
        // Also drop the finished/rejected log entries of the playing item's peers.
        queue().clearFinished()
        persist()
        status("Antrean dibersihkan.")
        notifyQueue()
    }

    private fun onCurrentFinished() {
        val current = queue?.playing() ?: return
        queue().markDone(current.id)
        persist()
        status("Selesai: ${current.song?.title ?: current.query}.")
        notifyQueue()
        playNext()
    }

    private fun persist() {
        val ctx = appContext ?: return
        queue?.let { RoomStore.saveQueue(ctx, it) }
    }

    private fun notifyQueue() = listeners.forEach { it.onQueueChanged() }
    private fun status(message: String) {
        Log.i(TAG, message)
        listeners.forEach { it.onStatus(message) }
    }

    const val UNKNOWN_USER = "Tidak diketahui"
}
