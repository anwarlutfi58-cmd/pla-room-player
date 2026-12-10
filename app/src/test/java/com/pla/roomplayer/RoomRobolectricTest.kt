package com.pla.roomplayer

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.view.View
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric proof for the parts a pure unit test cannot cover:
 * manifest wiring (media session service with the CORRECT Media3
 * action, accessibility service for TikTok) and the host screen's
 * settings behaviour.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomRobolectricTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun playbackServiceIsDeclaredAsMediaSessionService() {
        val info = context.packageManager.getServiceInfo(
            ComponentName(context, PlaybackService::class.java),
            PackageManager.GET_META_DATA
        )
        assertNotNull(info)
        assertTrue(
            "PlaybackService harus turunan MediaSessionService",
            androidx.media3.session.MediaSessionService::class.java
                .isAssignableFrom(PlaybackService::class.java)
        )
    }

    @Test
    fun accessibilityServiceIsDeclaredForTikTok() {
        val info = context.packageManager.getServiceInfo(
            ComponentName(context, TikTokAccessibilityService::class.java),
            PackageManager.GET_META_DATA
        )
        assertNotNull(info)
        assertTrue(
            "meta-data android.accessibilityservice harus terpasang",
            info.metaData != null && info.metaData.getInt("android.accessibilityservice", 0) != 0
        )
        assertTrue(TikTokAccessibilityService.TIKTOK_PACKAGES.contains("com.zhiliaoapp.musically"))
        assertTrue(TikTokAccessibilityService.TIKTOK_PACKAGES.contains("com.ss.android.ugc.trill"))
    }

    @Test
    fun settingsRoundTrip() {
        RoomStore.setRoomModeEnabled(context, true)
        assertTrue(RoomStore.roomModeEnabled(context))
        RoomStore.setPerUserLimit(context, 5)
        assertEquals(5, RoomStore.perUserLimit(context))
        RoomStore.setPerUserLimit(context, 3) // not a valid choice: ignored
        assertEquals(5, RoomStore.perUserLimit(context))
        RoomStore.setPerUserLimit(context, 2)
        assertEquals(2, RoomStore.perUserLimit(context))
        RoomStore.setStreamingQuality(context, StreamingQuality.TINGGI)
        assertEquals(StreamingQuality.TINGGI, RoomStore.streamingQuality(context))
        RoomStore.setRoomModeEnabled(context, false)
    }

    @Test
    fun queuePersistenceRoundTrip() {
        val queue = RequestQueue()
        val accepted = queue.enqueue("budi", "Separuh Aku", 1, 1000)
        val req = (accepted as EnqueueResult.Accepted).request
        queue.resolve(req.id, Song("abc", "Separuh Aku", "NOAH", 267, "", "https://www.youtube.com/watch?v=abc"))
        RoomStore.saveQueue(context, queue)
        val loaded = RoomStore.loadQueue(context)
        assertEquals(1, loaded.all().size)
        assertEquals("Separuh Aku", loaded.all()[0].song?.title)
        assertEquals(RequestStatus.WAITING, loaded.all()[0].status)
    }

    @Test
    fun mainActivityOpensAndBottomNavSwitchesPages() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val pageSettings = activity.findViewById<View>(R.id.pageSettings)
        val pageQueue = activity.findViewById<View>(R.id.pageQueue)
        assertEquals(View.VISIBLE, pageQueue.visibility)
        activity.findViewById<Button>(R.id.navSettings).performClick()
        assertEquals(View.VISIBLE, pageSettings.visibility)
        assertEquals(View.GONE, pageQueue.visibility)
        activity.findViewById<Button>(R.id.navQueue).performClick()
        assertEquals(View.VISIBLE, pageQueue.visibility)
        controller.pause().stop().destroy()
    }

    @Test
    fun settingsButtonsChangeStoredValues() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<Button>(R.id.navSettings).performClick()
        activity.findViewById<Button>(R.id.btnLimit5).performClick()
        assertEquals(5, RoomStore.perUserLimit(activity))
        activity.findViewById<Button>(R.id.btnQualityLow).performClick()
        assertEquals(StreamingQuality.RENDAH, RoomStore.streamingQuality(activity))
        val wasOn = RoomStore.roomModeEnabled(activity)
        activity.findViewById<Button>(R.id.btnRoomMode).performClick()
        assertEquals(!wasOn, RoomStore.roomModeEnabled(activity))
        controller.pause().stop().destroy()
    }
}
