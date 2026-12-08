package com.civinb.danmuji

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.SystemClock
import android.util.Log
import com.civinb.danmuji.data.bili.BiliClient
import com.civinb.danmuji.overlay.emote.EmoteImageCache
import com.civinb.danmuji.settings.FilterRepository
import com.civinb.danmuji.settings.SettingsRepository
import com.civinb.danmuji.update.UpdateManager
import com.civinb.danmuji.util.DebugLog
import com.civinb.danmuji.util.LanguageManager
import com.civinb.danmuji.util.NetworkMonitor
import com.civinb.danmuji.video.MediaRemote
import com.civinb.danmuji.video.MediaSessionReader
import com.civinb.danmuji.video.VideoSync
import com.civinb.danmuji.util.tr
import java.io.File

class DanmuApp : Application() {

    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var filterRepository: FilterRepository
        private set
    lateinit var bili: BiliClient
        private set
    lateinit var network: NetworkMonitor
        private set
    lateinit var videoSync: VideoSync
        private set
    lateinit var updates: UpdateManager
        private set
    lateinit var mediaRemote: MediaRemote
        private set
    lateinit var emoteImages: EmoteImageCache
        private set

    override fun onCreate() {
        super.onCreate()
        LanguageManager.apply(this)
        DebugLog.sink = { tag, msg -> Log.d("Danmuji/$tag", msg) }
        settingsRepository = SettingsRepository(this)
        filterRepository = FilterRepository(this)
        bili = BiliClient(this)
        emoteImages = EmoteImageCache(bili.http.client, File(cacheDir, "emotes"))
        network = NetworkMonitor(this)
        val sessionReader = MediaSessionReader(this)
        videoSync = VideoSync(reader = { sessionReader.read() }, now = { SystemClock.elapsedRealtime() })
        mediaRemote = MediaRemote(sessionReader)
        updates = UpdateManager(this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_OVERLAY,
            tr("悬浮弹幕", "Floating danmaku"),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = tr("悬浮弹幕运行状态与快捷操作", "Floating danmaku status and quick actions")
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_OVERLAY = "overlay"
    }
}
