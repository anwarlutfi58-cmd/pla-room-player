package com.pla.roomplayer

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Host screen, PLA pattern: bottom navigation with two clean pages —
 * Antrean (queue + playback controls + service status) and Pengaturan
 * (room mode, accessibility service, per-user limit, streaming
 * quality, last-read comments log). All announcements are plain text
 * read by the user's own screen reader; there is no TTS in this app.
 */
class MainActivity : AppCompatActivity(), RoomEngine.Listener {

    private enum class Page { QUEUE, SETTINGS }

    private lateinit var pageQueue: View
    private lateinit var pageSettings: View
    private lateinit var serviceStatusText: TextView
    private lateinit var statusText: TextView
    private lateinit var accessibilityStatusText: TextView
    private lateinit var lastCommentsText: TextView
    private lateinit var btnPlayPause: Button
    private lateinit var btnRoomMode: Button
    private lateinit var adapter: RequestAdapter
    private var connection: PlayerConnection? = null
    private var page: Page = Page.QUEUE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        RoomEngine.init(this)

        pageQueue = findViewById(R.id.pageQueue)
        pageSettings = findViewById(R.id.pageSettings)
        serviceStatusText = findViewById(R.id.serviceStatusText)
        statusText = findViewById(R.id.statusText)
        accessibilityStatusText = findViewById(R.id.accessibilityStatusText)
        lastCommentsText = findViewById(R.id.lastCommentsText)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnRoomMode = findViewById(R.id.btnRoomMode)

        adapter = RequestAdapter(emptyList()) { req -> RoomEngine.removeRequest(req.id) }
        val list = findViewById<RecyclerView>(R.id.requestList)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        connection = PlayerConnection(
            this,
            onConnected = { ctrl ->
                RoomEngine.attachController(ctrl)
                refreshPlaybackUi()
            },
            onFailed = { error ->
                statusText.text = "Pemutar belum terhubung: $error. Request tetap dicatat di antrean."
            }
        )

        btnPlayPause.setOnClickListener {
            RoomEngine.togglePlayPause()
            refreshPlaybackUi()
        }
        findViewById<Button>(R.id.btnSkip).setOnClickListener { RoomEngine.skipCurrent() }
        findViewById<Button>(R.id.btnClearQueue).setOnClickListener { RoomEngine.clearQueue() }

        findViewById<Button>(R.id.navQueue).setOnClickListener { showPage(Page.QUEUE) }
        findViewById<Button>(R.id.navSettings).setOnClickListener { showPage(Page.SETTINGS) }

        btnRoomMode.setOnClickListener {
            val next = !RoomStore.roomModeEnabled(this)
            RoomStore.setRoomModeEnabled(this, next)
            statusText.text = if (next) {
                "Mode Room dihidupkan. Buka room TikTok Live, komentar !req dan play req akan masuk antrean."
            } else {
                "Mode Room dimatikan. Komentar TikTok tidak dibaca."
            }
            refreshSettingsUi()
            refreshServiceStatus()
        }
        findViewById<Button>(R.id.btnOpenAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.btnLimit1).setOnClickListener { setLimit(1) }
        findViewById<Button>(R.id.btnLimit2).setOnClickListener { setLimit(2) }
        findViewById<Button>(R.id.btnLimit5).setOnClickListener { setLimit(5) }
        findViewById<Button>(R.id.btnQualityLow).setOnClickListener { setQuality(StreamingQuality.RENDAH) }
        findViewById<Button>(R.id.btnQualityMid).setOnClickListener { setQuality(StreamingQuality.MENENGAH) }
        findViewById<Button>(R.id.btnQualityHigh).setOnClickListener { setQuality(StreamingQuality.TINGGI) }
        findViewById<Button>(R.id.btnClearComments).setOnClickListener {
            RoomStore.clearLastComments(this)
            refreshSettingsUi()
        }

        requestNotificationPermissionIfNeeded()
        RoomEngine.addListener(this)
        refreshAll()
    }

    override fun onResume() {
        super.onResume()
        refreshAll()
    }

    override fun onDestroy() {
        RoomEngine.removeListener(this)
        connection?.release()
        connection = null
        super.onDestroy()
    }

    // ------------------------------------------------ RoomEngine.Listener

    override fun onQueueChanged() {
        runOnUiThread {
            adapter.submit(RoomEngine.queue().all())
            refreshServiceStatus()
            refreshPlaybackUi()
            if (page == Page.SETTINGS) refreshSettingsUi()
        }
    }

    override fun onStatus(message: String) {
        runOnUiThread { statusText.text = message }
    }

    // ------------------------------------------------------------- UI

    private fun showPage(newPage: Page) {
        page = newPage
        pageQueue.visibility = if (newPage == Page.QUEUE) View.VISIBLE else View.GONE
        pageSettings.visibility = if (newPage == Page.SETTINGS) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.navQueue).isSelected = newPage == Page.QUEUE
        findViewById<Button>(R.id.navSettings).isSelected = newPage == Page.SETTINGS
        if (newPage == Page.SETTINGS) refreshSettingsUi()
    }

    private fun setLimit(limit: Int) {
        RoomStore.setPerUserLimit(this, limit)
        statusText.text = "Request per orang diatur ke $limit."
        refreshSettingsUi()
    }

    private fun setQuality(quality: StreamingQuality) {
        RoomStore.setStreamingQuality(this, quality)
        YoutubeRepository.streamingQuality = quality
        statusText.text = "Kualitas streaming diatur ke ${quality.label}."
        refreshSettingsUi()
    }

    private fun refreshAll() {
        adapter.submit(RoomEngine.queue().all())
        refreshServiceStatus()
        refreshSettingsUi()
        refreshPlaybackUi()
        showPage(page)
    }

    private fun refreshServiceStatus() {
        val roomOn = RoomStore.roomModeEnabled(this)
        val serviceOn = isAccessibilityServiceEnabled()
        serviceStatusText.text = buildString {
            append(if (roomOn) "Mode Room: Hidup. " else "Mode Room: Mati. ")
            append(
                if (serviceOn) "Layanan pembaca komentar: Terhubung."
                else "Layanan pembaca komentar: Belum diizinkan. Buka Pengaturan untuk mengizinkannya."
            )
        }
        serviceStatusText.contentDescription = serviceStatusText.text
    }

    private fun refreshSettingsUi() {
        val roomOn = RoomStore.roomModeEnabled(this)
        btnRoomMode.text = if (roomOn) "Mode Room: Hidup (ketuk untuk mematikan)" else "Mode Room: Mati (ketuk untuk menghidupkan)"
        btnRoomMode.contentDescription = btnRoomMode.text
        accessibilityStatusText.text =
            if (isAccessibilityServiceEnabled()) {
                "Layanan pembaca komentar TikTok: Terhubung dan diizinkan."
            } else {
                "Layanan pembaca komentar TikTok: Belum diizinkan. Tekan tombol di bawah, lalu izinkan layanan PLA Room Player."
            }
        val limit = RoomStore.perUserLimit(this)
        markSelected(R.id.btnLimit1, limit == 1, "Request per orang: 1")
        markSelected(R.id.btnLimit2, limit == 2, "Request per orang: 2")
        markSelected(R.id.btnLimit5, limit == 5, "Request per orang: 5")
        val quality = RoomStore.streamingQuality(this)
        markSelected(R.id.btnQualityLow, quality == StreamingQuality.RENDAH, "Kualitas streaming: Rendah")
        markSelected(R.id.btnQualityMid, quality == StreamingQuality.MENENGAH, "Kualitas streaming: Menengah")
        markSelected(R.id.btnQualityHigh, quality == StreamingQuality.TINGGI, "Kualitas streaming: Tinggi")
        val comments = RoomStore.lastComments(this)
        lastCommentsText.text = if (comments.isEmpty()) {
            "Belum ada komentar request yang terbaca."
        } else {
            comments.joinToString("\n")
        }
    }

    private fun markSelected(id: Int, selected: Boolean, label: String) {
        val button = findViewById<Button>(id)
        button.isSelected = selected
        button.text = if (selected) "$label (dipilih)" else label
        button.contentDescription = if (selected) "$label, dipilih" else label
    }

    private fun refreshPlaybackUi() {
        val playing = RoomEngine.isPlaying()
        btnPlayPause.text = if (playing) getString(R.string.pause) else getString(R.string.play)
        btnPlayPause.contentDescription = btnPlayPause.text
    }

    /** True when the user has enabled our accessibility service in Android Settings. */
    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = ComponentName(this, TikTokAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { entry ->
            val cn = ComponentName.unflattenFromString(entry)
            cn != null && cn.packageName == expected.packageName && cn.className == expected.className
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }
}
