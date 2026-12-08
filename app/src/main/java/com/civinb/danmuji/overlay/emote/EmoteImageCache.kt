package com.civinb.danmuji.overlay.emote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.LruCache
import com.civinb.danmuji.data.bili.BiliHttp
import com.civinb.danmuji.data.bili.await
import com.civinb.danmuji.util.DebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * App-wide cache for yellow-face emote images: decoded bitmaps in a memory LRU,
 * original files in [dir] so they survive app restarts.
 *
 * Main thread only. Downloads, disk IO and decoding run on Dispatchers.IO; the memory cache,
 * the [EmoteLoadTracker] and the listeners are only touched on the main thread, so no locking.
 */
class EmoteImageCache(
    private val client: OkHttpClient,
    private val dir: File,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {

    private val memory = object : LruCache<String, Bitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val tracker = EmoteLoadTracker()
    private val listeners = ArrayList<(String) -> Unit>()
    // Plain Main, NOT Main.immediate: getOrLoad() runs inside onBindViewHolder, and with an immediate
    // dispatcher a fast IO completion can resume load() synchronously there, calling notifyItemChanged()
    // while RecyclerView is computing a layout (IllegalStateException). Main always posts.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Returns the bitmap if it is in memory; otherwise returns null and starts loading it (if allowed). */
    fun getOrLoad(url: String): Bitmap? {
        memory.get(url)?.let { return it }
        if (tracker.tryStart(url, now())) scope.launch { load(url) }
        return null
    }

    /** [l] is called on the main thread with the URL whenever an image becomes available in memory. */
    fun addListener(l: (String) -> Unit) {
        listeners += l
    }

    fun removeListener(l: (String) -> Unit) {
        listeners -= l
    }

    private suspend fun load(url: String) {
        val bitmap = try {
            withContext(Dispatchers.IO) { readDisk(url) ?: download(url) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // At most one attempt per URL per retry interval, so this cannot flood the log.
            DebugLog.log(TAG, "load failed: $url ($e)")
            null
        }
        if (bitmap == null) {
            tracker.onFailed(url, now())
            return
        }
        memory.put(url, bitmap)
        tracker.onLoaded(url)
        for (l in listeners.toList()) l(url)
    }

    private fun fileFor(url: String) = File(dir, sha1Hex(url))

    private fun readDisk(url: String): Bitmap? {
        val file = fileFor(url)
        if (!file.isFile) return null
        val bitmap = decode(file.readBytes())
        if (bitmap == null) file.delete() // corrupt file: drop it and download again
        return bitmap
    }

    /** Downloads and decodes; every failure throws with a reason so [load] can log it. */
    private suspend fun download(url: String): Bitmap {
        val request = Request.Builder().url(url).header("User-Agent", BiliHttp.USER_AGENT).get().build()
        val bytes = client.newCall(request).await().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("empty body")
            if (body.contentLength() > MAX_DOWNLOAD_BYTES) throw IOException("too large: ${body.contentLength()} bytes")
            body.byteStream().use { readCapped(it) } ?: throw IOException("too large: > $MAX_DOWNLOAD_BYTES bytes")
        }
        val bitmap = decode(bytes) ?: throw IOException("cannot decode image (${bytes.size} bytes)")
        writeDisk(url, bytes)
        return bitmap
    }

    /** Reads the whole stream, or returns null once it exceeds [MAX_DOWNLOAD_BYTES]. */
    private fun readCapped(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_DOWNLOAD_BYTES) return null
        }
        return out.toByteArray()
    }

    /** Writes via a temp file + rename so a crash never leaves a half-written image behind. */
    private fun writeDisk(url: String, bytes: ByteArray) {
        try {
            dir.mkdirs()
            val target = fileFor(url)
            val tmp = File(dir, target.name + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) tmp.delete()
        } catch (_: IOException) {
            // Disk cache is best effort; the bitmap is still in memory.
        }
    }

    /** Decodes with a power-of-two sample size so the longest side is at most [MAX_SIDE_PX]. */
    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        var sample = 1
        while (longest / sample > MAX_SIDE_PX) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun sha1Hex(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val TAG = "Emote"
        const val MEMORY_BYTES = 8 * 1024 * 1024
        const val MAX_DOWNLOAD_BYTES = 1024 * 1024
        const val MAX_SIDE_PX = 128
    }
}
