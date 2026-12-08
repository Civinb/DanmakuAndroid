package com.civinb.danmuji.overlay.emote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmoteLoadTrackerTest {

    @Test
    fun firstRequestStarts() = assertTrue(EmoteLoadTracker().tryStart("u", 0))

    @Test
    fun inFlightNotRestarted() {
        val t = EmoteLoadTracker()
        t.tryStart("u", 0)
        assertFalse(t.tryStart("u", 10))
    }

    @Test
    fun failureBlocksUntilRetryInterval() {
        val t = EmoteLoadTracker(retryAfterMs = 60_000)
        t.tryStart("u", 0)
        t.onFailed("u", 100)
        assertFalse(t.tryStart("u", 60_099))
        assertTrue(t.tryStart("u", 60_100))
    }

    @Test
    fun loadedAllowsReloadAfterEviction() {
        val t = EmoteLoadTracker()
        t.tryStart("u", 0)
        t.onLoaded("u")
        assertTrue(t.tryStart("u", 1))
    }

    @Test
    fun urlsIndependent() {
        val t = EmoteLoadTracker()
        t.tryStart("a", 0)
        assertTrue(t.tryStart("b", 0))
    }
}
