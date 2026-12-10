package com.pla.roomplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Queue proof: per-user limits 1/2/5, FIFO, skip/remove/clear. */
class RequestQueueTest {

    private fun song(id: String) = Song(id, "Lagu $id", "Channel", 200, "", "https://www.youtube.com/watch?v=$id")

    private fun enqueueResolved(q: RequestQueue, user: String, query: String, limit: Int, now: Long): RoomRequest {
        val result = q.enqueue(user, query, limit, now)
        assertTrue("harus diterima: $result", result is EnqueueResult.Accepted)
        val req = (result as EnqueueResult.Accepted).request
        return q.resolve(req.id, song("v$now"))!!
    }

    @Test
    fun limitOneBlocksSecondWaitingRequest() {
        val q = RequestQueue()
        enqueueResolved(q, "budi", "Lagu Satu", limit = 1, now = 1)
        val second = q.enqueue("budi", "Lagu Dua", perUserLimit = 1, nowMs = 2)
        assertTrue(second is EnqueueResult.RejectedFull)
        // The rejection is recorded in the log with its status:
        val rejected = (second as EnqueueResult.RejectedFull).request
        assertEquals(RequestStatus.REJECTED_FULL, rejected.status)
        assertTrue(q.all().any { it.id == rejected.id })
        // Other users are not affected:
        enqueueResolved(q, "sari", "Lagu Tiga", limit = 1, now = 3)
    }

    @Test
    fun limitTwoAndFiveAreEnforcedPerUser() {
        val q2 = RequestQueue()
        enqueueResolved(q2, "budi", "A", limit = 2, now = 1)
        enqueueResolved(q2, "budi", "B", limit = 2, now = 2)
        assertTrue(q2.enqueue("budi", "C", perUserLimit = 2, nowMs = 3) is EnqueueResult.RejectedFull)

        val q5 = RequestQueue()
        for (i in 1..5) enqueueResolved(q5, "budi", "L$i", limit = 5, now = i.toLong())
        assertTrue(q5.enqueue("budi", "L6", perUserLimit = 5, nowMs = 6) is EnqueueResult.RejectedFull)
        enqueueResolved(q5, "sari", "L6", limit = 5, now = 7)
    }

    @Test
    fun playingRequestNoLongerCountsAgainstLimit() {
        val q = RequestQueue()
        val first = enqueueResolved(q, "budi", "Lagu Satu", limit = 1, now = 1)
        q.markPlaying(first.id)
        // Budi's waiting count is now 0, so a new request is accepted:
        enqueueResolved(q, "budi", "Lagu Dua", limit = 1, now = 2)
    }

    @Test
    fun fifoOrderIsRespected() {
        val q = RequestQueue()
        val a = enqueueResolved(q, "budi", "Pertama", limit = 5, now = 1)
        val b = enqueueResolved(q, "sari", "Kedua", limit = 5, now = 2)
        val c = enqueueResolved(q, "agus", "Ketiga", limit = 5, now = 3)
        assertEquals(a.id, q.nextWaiting()?.id)
        q.markPlaying(a.id)
        q.markDone(a.id)
        assertEquals(b.id, q.nextWaiting()?.id)
        q.skip(b.id)
        assertEquals(c.id, q.nextWaiting()?.id)
    }

    @Test
    fun skipRemoveAndClear() {
        val q = RequestQueue()
        val a = enqueueResolved(q, "budi", "A", limit = 5, now = 1)
        val b = enqueueResolved(q, "sari", "B", limit = 5, now = 2)
        val c = enqueueResolved(q, "agus", "C", limit = 5, now = 3)
        q.markPlaying(a.id)
        assertTrue(q.remove(b.id))
        assertEquals(listOf(a.id, c.id), q.all().map { it.id })
        q.clearExceptPlaying()
        assertEquals(listOf(a.id), q.all().map { it.id })
        assertEquals(a.id, q.playing()?.id)
        q.markDone(a.id)
        q.clearFinished()
        assertTrue(q.all().isEmpty())
        assertNull(q.nextWaiting())
    }

    @Test
    fun unresolvedSearchBecomesNotFoundAndNeverPlays() {
        val q = RequestQueue()
        val result = q.enqueue("budi", "Lagu Gaib", perUserLimit = 1, nowMs = 1)
        val req = (result as EnqueueResult.Accepted).request
        val resolved = q.resolve(req.id, null, "Tidak ditemukan")
        assertEquals(RequestStatus.NOT_FOUND, resolved?.status)
        assertNull(q.nextWaiting())
    }

    @Test
    fun announcementIsOneCompleteUnit() {
        val q = RequestQueue()
        val req = enqueueResolved(q, "budi", "Separuh Aku", limit = 1, now = 1)
        val text = req.announcement()
        assertTrue(text.contains("budi"))
        assertTrue(text.contains("Separuh Aku"))
        assertTrue(text.contains(RequestStatus.WAITING.label))
    }
}
