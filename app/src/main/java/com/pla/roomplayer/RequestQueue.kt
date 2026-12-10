package com.pla.roomplayer

import org.json.JSONObject

enum class RequestStatus(val label: String) {
    SEARCHING("Mencari lagu"),
    WAITING("Menunggu"),
    PLAYING("Diputar"),
    DONE("Selesai"),
    SKIPPED("Dilewati"),
    NOT_FOUND("Lagu tidak ditemukan"),
    REJECTED_FULL("Ditolak: antrean pengguna penuh")
}

/** One queued song request from a TikTok viewer. */
data class RoomRequest(
    val id: Long,
    /** Requester name as read from the comment; "Tidak diketahui" when unreadable. */
    val username: String,
    val query: String,
    val song: Song?,
    val status: RequestStatus,
    val createdAtMs: Long,
    val note: String = ""
) {
    /** One complete TalkBack announcement for the whole row. */
    fun announcement(): String {
        val songPart = song?.let { "Lagu: ${it.title}, oleh ${it.channel}." } ?: ""
        return "Request dari $username: $query. $songPart Status: ${status.label}."
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("username", username)
        put("query", query)
        put("song", song?.toJson())
        put("status", status.name)
        put("createdAtMs", createdAtMs)
        put("note", note)
    }

    companion object {
        fun fromJson(o: JSONObject): RoomRequest = RoomRequest(
            id = o.optLong("id"),
            username = o.optString("username", "Tidak diketahui"),
            query = o.optString("query"),
            song = o.optJSONObject("song")?.let { Song.fromJson(it) },
            status = try {
                RequestStatus.valueOf(o.optString("status", "WAITING"))
            } catch (e: Exception) {
                RequestStatus.WAITING
            },
            createdAtMs = o.optLong("createdAtMs"),
            note = o.optString("note", "")
        )
    }
}

sealed class EnqueueResult {
    data class Accepted(val request: RoomRequest) : EnqueueResult()
    data class RejectedFull(val request: RoomRequest) : EnqueueResult()
}

/**
 * Pure FIFO request queue with a per-user waiting limit (host picks
 * 1 / 2 / 5). The limit counts only requests still WAITING for that
 * user (the one playing and finished ones no longer block them).
 * Rejected requests are kept in the list with status
 * [RequestStatus.REJECTED_FULL] so the host can see them in the log —
 * they are never played.
 */
class RequestQueue {
    private val items = mutableListOf<RoomRequest>()
    private var nextId = 1L

    fun all(): List<RoomRequest> = items.toList()

    /** Requests that still matter for the host screen, newest state first-hand in FIFO order. */
    fun waiting(): List<RoomRequest> = items.filter { it.status == RequestStatus.WAITING }

    fun playing(): RoomRequest? = items.firstOrNull { it.status == RequestStatus.PLAYING }

    fun waitingCountFor(username: String): Int =
        items.count { it.status == RequestStatus.WAITING && sameUser(it.username, username) }

    /**
     * Add a request that is still being searched. The per-user limit is
     * checked against WAITING requests; a full user gets
     * [EnqueueResult.RejectedFull] and the entry is logged as rejected.
     */
    @Synchronized
    fun enqueue(username: String, query: String, perUserLimit: Int, nowMs: Long): EnqueueResult {
        val req = RoomRequest(
            id = nextId++,
            username = username,
            query = query,
            song = null,
            status = RequestStatus.SEARCHING,
            createdAtMs = nowMs
        )
        return if (waitingCountFor(username) >= perUserLimit) {
            val rejected = req.copy(
                status = RequestStatus.REJECTED_FULL,
                note = "Antrean menunggu pengguna ini sudah mencapai batas $perUserLimit."
            )
            items.add(rejected)
            EnqueueResult.RejectedFull(rejected)
        } else {
            items.add(req)
            EnqueueResult.Accepted(req)
        }
    }

    /** Attach the found song (or null + note when the search found nothing). */
    @Synchronized
    fun resolve(id: Long, song: Song?, note: String = ""): RoomRequest? {
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return null
        val updated = if (song != null) {
            items[idx].copy(song = song, status = RequestStatus.WAITING, note = note)
        } else {
            items[idx].copy(song = null, status = RequestStatus.NOT_FOUND, note = note)
        }
        items[idx] = updated
        return updated
    }

    /** First WAITING request in FIFO order. */
    fun nextWaiting(): RoomRequest? = items.firstOrNull { it.status == RequestStatus.WAITING && it.song != null }

    @Synchronized
    fun markPlaying(id: Long): RoomRequest? = update(id) { it.copy(status = RequestStatus.PLAYING) }

    @Synchronized
    fun markDone(id: Long): RoomRequest? = update(id) { it.copy(status = RequestStatus.DONE) }

    /** Skip whatever is playing (or a specific waiting request). */
    @Synchronized
    fun skip(id: Long): RoomRequest? = update(id) { it.copy(status = RequestStatus.SKIPPED) }

    @Synchronized
    fun remove(id: Long): Boolean = items.removeAll { it.id == id }

    /** Remove every request that is not currently playing. */
    @Synchronized
    fun clearExceptPlaying() {
        items.removeAll { it.status != RequestStatus.PLAYING }
    }

    /** Drop finished/rejected history, keep waiting + playing. */
    @Synchronized
    fun clearFinished() {
        items.removeAll {
            it.status == RequestStatus.DONE || it.status == RequestStatus.SKIPPED ||
                it.status == RequestStatus.NOT_FOUND || it.status == RequestStatus.REJECTED_FULL
        }
    }

    @Synchronized
    fun replaceAll(newItems: List<RoomRequest>) {
        items.clear()
        items.addAll(newItems)
        nextId = (items.maxOfOrNull { it.id } ?: 0L) + 1
    }

    private fun update(id: Long, change: (RoomRequest) -> RoomRequest): RoomRequest? {
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return null
        val updated = change(items[idx])
        items[idx] = updated
        return updated
    }

    private fun sameUser(a: String, b: String): Boolean =
        a.trim().lowercase() == b.trim().lowercase()
}
