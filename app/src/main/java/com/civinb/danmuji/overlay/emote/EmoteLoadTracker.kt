package com.civinb.danmuji.overlay.emote

/**
 * Decides when an emote image load may start: at most one load per URL at a time,
 * and after a failure no new attempt until [retryAfterMs] has passed.
 * Not thread-safe; [EmoteImageCache] only touches it on the main thread.
 */
class EmoteLoadTracker(private val retryAfterMs: Long = 60_000) {

    private val inFlight = HashSet<String>()
    private val failedAt = HashMap<String, Long>()

    /** Returns true if a load for [url] should start now, and marks it as in flight. */
    fun tryStart(url: String, nowMs: Long): Boolean {
        if (url in inFlight) return false
        val failed = failedAt[url]
        if (failed != null && nowMs - failed < retryAfterMs) return false
        failedAt.remove(url)
        inFlight += url
        return true
    }

    fun onLoaded(url: String) {
        inFlight -= url
        failedAt.remove(url)
    }

    fun onFailed(url: String, nowMs: Long) {
        inFlight -= url
        failedAt[url] = nowMs
    }
}
