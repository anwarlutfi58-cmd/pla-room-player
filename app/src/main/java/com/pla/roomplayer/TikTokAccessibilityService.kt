package com.pla.roomplayer

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Reads TikTok Live comments AS THEY APPEAR ON SCREEN and hands the
 * raw texts to [RoomEngine]. Deliberately narrow:
 *  - only runs its reading while Mode Room is ON in the app;
 *  - only looks at the two TikTok packages;
 *  - never writes, taps or replies to anything in TikTok — it only
 *    reads text nodes.
 *
 * TikTok's comment rows change layout between versions, so instead of
 * hunting for one exact view id, every visible text in the window is
 * offered to the tolerant [RequestParser] (which ignores everything
 * that is not a `!req` / `play req` request). Screen re-reads of the
 * same comment are filtered by the engine's duplicate guard.
 */
class TikTokAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastScanMs = 0L
    private var pendingScan: Runnable? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        RoomEngine.init(applicationContext)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in TIKTOK_PACKAGES) return
        if (!RoomStore.roomModeEnabled(applicationContext)) return

        // Fast path: texts carried by the event itself.
        event.text?.forEach { chunk ->
            val text = chunk?.toString().orEmpty()
            if (text.isNotBlank()) RoomEngine.onRawText(applicationContext, text)
        }

        // Slow path (throttled): walk the window tree for comment rows
        // whose text the event did not carry.
        val now = System.currentTimeMillis()
        if (now - lastScanMs < SCAN_INTERVAL_MS) {
            if (pendingScan == null) {
                pendingScan = Runnable {
                    pendingScan = null
                    scanWindow()
                }
                handler.postDelayed(pendingScan!!, SCAN_INTERVAL_MS)
            }
            return
        }
        lastScanMs = now
        scanWindow()
    }

    private fun scanWindow() {
        if (!RoomStore.roomModeEnabled(applicationContext)) return
        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        } ?: return
        if (root.packageName?.toString() !in TIKTOK_PACKAGES) {
            root.recycle()
            return
        }
        val texts = mutableListOf<String>()
        collectTexts(root, texts, 0)
        root.recycle()
        texts.forEach { RoomEngine.onRawText(applicationContext, it) }
    }

    private fun collectTexts(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > MAX_DEPTH) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        for (i in 0 until node.childCount) {
            val child = try {
                node.getChild(i)
            } catch (e: Exception) {
                null
            }
            collectTexts(child, out, depth + 1)
            child?.recycle()
        }
    }

    override fun onInterrupt() {
        // Nothing to interrupt: reading only, no feedback is produced.
    }

    companion object {
        val TIKTOK_PACKAGES = setOf(
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill"
        )
        private const val SCAN_INTERVAL_MS = 900L
        private const val MAX_DEPTH = 40
    }
}
