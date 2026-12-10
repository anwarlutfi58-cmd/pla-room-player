package com.pla.roomplayer

import android.content.Context
import org.json.JSONArray

/** Persists host settings, the request queue and the last-read comments log. */
object RoomStore {
    private const val PREFS = "pla_room_player"
    private const val KEY_ROOM_MODE = "room_mode"
    private const val KEY_LIMIT = "per_user_limit"
    private const val KEY_QUALITY = "streaming_quality"
    private const val KEY_QUEUE = "queue"
    private const val KEY_LAST_COMMENTS = "last_comments"
    private const val MAX_LAST_COMMENTS = 20

    val LIMIT_CHOICES = listOf(1, 2, 5)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun roomModeEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ROOM_MODE, false)

    fun setRoomModeEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_ROOM_MODE, enabled).apply()
    }

    /** Requests allowed per user while waiting: 1, 2 or 5 (default 1). */
    fun perUserLimit(ctx: Context): Int {
        val v = prefs(ctx).getInt(KEY_LIMIT, 1)
        return if (v in LIMIT_CHOICES) v else 1
    }

    fun setPerUserLimit(ctx: Context, limit: Int) {
        if (limit in LIMIT_CHOICES) prefs(ctx).edit().putInt(KEY_LIMIT, limit).apply()
    }

    fun streamingQuality(ctx: Context): StreamingQuality =
        StreamingQuality.fromName(prefs(ctx).getString(KEY_QUALITY, null))

    fun setStreamingQuality(ctx: Context, quality: StreamingQuality) {
        prefs(ctx).edit().putString(KEY_QUALITY, quality.name).apply()
    }

    fun saveQueue(ctx: Context, queue: RequestQueue) {
        val arr = JSONArray()
        queue.all().forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString(KEY_QUEUE, arr.toString()).apply()
    }

    fun loadQueue(ctx: Context): RequestQueue {
        val queue = RequestQueue()
        val raw = prefs(ctx).getString(KEY_QUEUE, "[]") ?: "[]"
        try {
            val arr = JSONArray(raw)
            val items = mutableListOf<RoomRequest>()
            for (i in 0 until arr.length()) {
                val req = RoomRequest.fromJson(arr.getJSONObject(i))
                // A request that was playing/searching when the app died
                // cannot resume mid-flight: park it honestly.
                items.add(
                    when {
                        req.status == RequestStatus.PLAYING && req.song != null ->
                            req.copy(status = RequestStatus.WAITING)
                        req.status == RequestStatus.PLAYING || req.status == RequestStatus.SEARCHING ->
                            req.copy(
                                status = RequestStatus.NOT_FOUND,
                                note = "Aplikasi ditutup sebelum request ini selesai diproses."
                            )
                        else -> req
                    }
                )
            }
            queue.replaceAll(items)
        } catch (e: Exception) {
            // Corrupt saved queue: start empty rather than crash.
        }
        return queue
    }

    /** "Komentar Terakhir Terbaca" log (newest first) for the phone test. */
    fun lastComments(ctx: Context): List<String> {
        val raw = prefs(ctx).getString(KEY_LAST_COMMENTS, "[]") ?: "[]"
        val arr = try {
            JSONArray(raw)
        } catch (e: Exception) {
            return emptyList()
        }
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) out.add(arr.optString(i))
        return out
    }

    fun addLastComment(ctx: Context, text: String) {
        val current = lastComments(ctx).toMutableList()
        val cleaned = text.replace('\n', ' ').trim()
        if (cleaned.isEmpty()) return
        current.remove(cleaned)
        current.add(0, cleaned)
        val arr = JSONArray()
        current.take(MAX_LAST_COMMENTS).forEach { arr.put(it) }
        prefs(ctx).edit().putString(KEY_LAST_COMMENTS, arr.toString()).apply()
    }

    fun clearLastComments(ctx: Context) {
        prefs(ctx).edit().putString(KEY_LAST_COMMENTS, "[]").apply()
    }
}
