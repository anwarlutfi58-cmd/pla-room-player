package com.pla.roomplayer

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Invidious layer (public instances, JSON GET API, no key):
 *  - Search: GET /api/v1/search?q=...&type=video
 *  - Audio stream: GET /api/v1/videos/{id} -> adaptiveFormats (audio
 *    only), format chosen by the user's Streaming Quality, URL carried
 *    through the instance's own proxy (googlevideo URLs are bound to
 *    the IP that created them).
 *
 * Instance list is DYNAMIC (learned from PLA Player, where 3 of 4
 * hardcoded instances proved dead): fetched from
 * https://api.invidious.io/instances.json (https + api=true only),
 * cached 30 minutes; hardcoded list is only the last resort.
 */
object InvidiousFallback {
    private const val INSTANCES_API = "https://api.invidious.io/instances.json"
    private const val CACHE_MS = 30 * 60 * 1000L

    private val hardcoded = listOf(
        "https://yt.chocolatemoo53.com",
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://invidious.f5.si"
    )

    @Volatile private var cachedInstances: List<String> = emptyList()
    @Volatile private var cachedAtMs: Long = 0

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    fun instances(): List<String> {
        val now = System.currentTimeMillis()
        val cached = cachedInstances
        if (cached.isNotEmpty() && now - cachedAtMs < CACHE_MS) {
            return (cached + hardcoded).distinct()
        }
        return try {
            val dynamic = fetchDynamicInstances()
            if (dynamic.isNotEmpty()) {
                cachedInstances = dynamic
                cachedAtMs = now
                (dynamic + hardcoded).distinct()
            } else {
                hardcoded
            }
        } catch (e: Exception) {
            hardcoded
        }
    }

    private fun fetchDynamicInstances(): List<String> {
        val req = Request.Builder().url(INSTANCES_API)
            .header("User-Agent", "PLA Room Player")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code} dari $INSTANCES_API")
            val body = resp.body?.string() ?: throw IllegalStateException("Balasan kosong dari $INSTANCES_API")
            val arr = JSONArray(body)
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val entry = arr.optJSONArray(i) ?: continue
                val info = entry.optJSONObject(1) ?: continue
                if (info.optString("type") != "https") continue
                if (!info.optBoolean("api", false)) continue
                val uri = info.optString("uri").trimEnd('/')
                if (uri.isNotBlank()) out.add(uri)
            }
            return out
        }
    }

    private fun getJson(url: String): JSONObject {
        val req = Request.Builder().url(url)
            .header("User-Agent", "PLA Room Player")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code} dari $url")
            val body = resp.body?.string() ?: throw IllegalStateException("Balasan kosong dari $url")
            return JSONObject(body)
        }
    }

    private fun getJsonArray(url: String): JSONArray {
        val req = Request.Builder().url(url)
            .header("User-Agent", "PLA Room Player")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code} dari $url")
            val body = resp.body?.string() ?: throw IllegalStateException("Balasan kosong dari $url")
            return JSONArray(body)
        }
    }

    fun search(query: String): List<Song> {
        var lastError: Exception? = null
        for (base in instances()) {
            try {
                val url = "$base/api/v1/search?q=${java.net.URLEncoder.encode(query, "UTF-8")}&type=video"
                val arr = getJsonArray(url)
                val out = mutableListOf<Song>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    if (o.optString("type") != "video") continue
                    val id = o.optString("videoId")
                    if (id.isBlank()) continue
                    val thumbs = o.optJSONArray("videoThumbnails")
                    var thumb = ""
                    if (thumbs != null && thumbs.length() > 0) thumb = thumbs.getJSONObject(0).optString("url")
                    if (thumb.startsWith("/")) thumb = base + thumb
                    out.add(
                        Song(
                            id = id,
                            title = o.optString("title", "(tanpa judul)"),
                            channel = o.optString("author", ""),
                            durationSeconds = o.optLong("lengthSeconds", 0),
                            thumbnailUrl = thumb,
                            pageUrl = "https://www.youtube.com/watch?v=$id"
                        )
                    )
                }
                if (out.isNotEmpty()) return out
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException("Pencarian Invidious gagal: ${lastError?.message}")
    }

    /** Streaming URL: format chosen by the user's Streaming Quality. */
    fun resolveAudioUrl(videoId: String, quality: StreamingQuality): String {
        var lastError: Exception? = null
        for (base in instances()) {
            try {
                val json = getJson("$base/api/v1/videos/$videoId?fields=adaptiveFormats")
                val formats = json.optJSONArray("adaptiveFormats") ?: continue
                data class Fmt(val url: String, val bitrate: Long)
                val all = mutableListOf<Fmt>()
                for (i in 0 until formats.length()) {
                    val f = formats.getJSONObject(i)
                    if (!f.optString("type").startsWith("audio")) continue
                    val u = f.optString("url")
                    if (u.isNotBlank()) all.add(Fmt(u, f.optLong("bitrate", 0)))
                }
                val picked = AudioQualityPolicy.pick(all, quality, { it.bitrate }, { true })
                if (picked != null) {
                    val u = java.net.URL(picked.url)
                    return java.net.URL("https", java.net.URL(base).host, u.path + "?" + u.query).toString()
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException("Aliran audio Invidious tidak ditemukan: ${lastError?.message}")
    }
}
