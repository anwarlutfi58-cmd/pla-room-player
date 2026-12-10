package com.pla.roomplayer

/** A song request extracted from a TikTok live comment. */
data class ParsedRequest(
    /** Requester's display name when it could be read; null = unknown. */
    val username: String?,
    /** The search words after the trigger. */
    val query: String
)

/**
 * Pure parser for TikTok live comments. ONLY two triggers count —
 * everything else returns null and must be ignored completely:
 *   - comment starting with `!req`, e.g. "!req Separuh Aku"
 *   - comment starting with `play req` (any case), e.g. "play req Separuh Aku"
 *
 * TikTok's UI text is messy, so the parser is tolerant:
 *  - triggers are case-insensitive and allow varied spacing
 *    ("!REQ  lagu", "Play   Req lagu");
 *  - the comment may arrive embedded in a longer UI text blob, one
 *    comment per line — every line is tried;
 *  - a "name: !req ..." / "name !req ..." prefix (username shown right
 *    before the comment in the same text node) is recognised and the
 *    name is taken from it, never invented;
 *  - an empty or too-short query (< [MIN_QUERY_LENGTH] characters)
 *    is rejected.
 */
object RequestParser {
    const val MIN_QUERY_LENGTH = 3

    private val bangReq = Regex("""^!req\b[\s:.\-]*""", RegexOption.IGNORE_CASE)
    private val playReq = Regex("""^play\s+req\b[\s:.\-]*""", RegexOption.IGNORE_CASE)

    /** Parse one raw text (may contain several lines). Null = not a request. */
    fun parse(rawText: String?): ParsedRequest? {
        if (rawText.isNullOrBlank()) return null
        for (line in rawText.split('\n')) {
            parseLine(line.trim())?.let { return it }
        }
        return null
    }

    private fun parseLine(line: String): ParsedRequest? {
        if (line.isEmpty()) return null
        // Direct trigger at the start of the line.
        triggerQuery(line)?.let { q ->
            return if (q.length >= MIN_QUERY_LENGTH) ParsedRequest(null, q) else null
        }
        // "username: !req ..." or "username_like !req ..." inside one node.
        val idx = findEmbeddedTrigger(line)
        if (idx >= 0) {
            val beforeRaw = line.substring(0, idx).trim()
            val rest = line.substring(idx)
            val q = triggerQuery(rest) ?: return null
            if (q.length < MIN_QUERY_LENGTH) return null
            return ParsedRequest(extractUsername(beforeRaw), q)
        }
        return null
    }

    /**
     * A name is only taken when it really looks like one — never
     * invented from ordinary words in front of the trigger:
     *  - "Budi Santoso:" / "agus99:" (text ends with a colon), or
     *  - a single username-like token (contains a digit, '_', '.',
     *    or starts with '@'), e.g. "agus99", "budi_123", "@sari".
     * Anything else (e.g. "mengirim !req ...") yields null, and the
     * caller records the requester as "Tidak diketahui".
     */
    private fun extractUsername(beforeRaw: String): String? {
        if (beforeRaw.isEmpty() || beforeRaw.length > 40) return null
        if (beforeRaw.endsWith(":")) {
            val name = beforeRaw.trimEnd(':').trim()
            return name.takeIf { it.isNotEmpty() && it.length <= 40 }
        }
        val token = beforeRaw.trim()
        val usernameLike = !token.contains(' ') &&
            (token.startsWith("@") || token.any { it.isDigit() || it == '_' || it == '.' }) &&
            token.all { it.isLetterOrDigit() || it in "_.\u0040" }
        return if (usernameLike) token.removePrefix("@") else null
    }

    /** Query after the trigger when [text] starts with a trigger, else null. */
    private fun triggerQuery(text: String): String? {
        val m = bangReq.find(text) ?: playReq.find(text) ?: return null
        return text.substring(m.range.last + 1).trim().ifEmpty { "" }
            .takeIf { it.isNotEmpty() }
            ?: ""
    }

    /** Index where an embedded "!req"/"play req" starts, or -1. */
    private fun findEmbeddedTrigger(line: String): Int {
        val lower = line.lowercase()
        val bang = lower.indexOf("!req")
        val play = Regex("""play\s+req\b""").find(lower)?.range?.first ?: -1
        return when {
            bang >= 0 && play >= 0 -> minOf(bang, play)
            else -> maxOf(bang, play)
        }
    }
}

/**
 * Screen-read duplicate guard. The accessibility layer re-reads the
 * same on-screen comment many times; the same (user, query) pair
 * inside [windowMs] counts as ONE request. Time is injected so the
 * logic is unit-testable.
 */
class RequestDedup(private val windowMs: Long = DEFAULT_WINDOW_MS) {
    private val seen = mutableMapOf<String, Long>()

    /** True when this (username, query) was already accepted within the window. */
    @Synchronized
    fun isDuplicate(username: String?, query: String, nowMs: Long): Boolean {
        prune(nowMs)
        val key = key(username, query)
        val last = seen[key] ?: return false
        return nowMs - last < windowMs
    }

    @Synchronized
    fun record(username: String?, query: String, nowMs: Long) {
        prune(nowMs)
        seen[key(username, query)] = nowMs
    }

    /** Check + record in one step; returns true when the request is NEW. */
    @Synchronized
    fun accept(username: String?, query: String, nowMs: Long): Boolean {
        if (isDuplicate(username, query, nowMs)) return false
        record(username, query, nowMs)
        return true
    }

    private fun prune(nowMs: Long) {
        val it = seen.entries.iterator()
        while (it.hasNext()) {
            if (nowMs - it.next().value >= windowMs) it.remove()
        }
    }

    private fun key(username: String?, query: String): String =
        (username?.trim()?.lowercase() ?: "?") + "|" + query.trim().lowercase().replace(Regex("\\s+"), " ")

    companion object {
        const val DEFAULT_WINDOW_MS = 60_000L
    }
}
