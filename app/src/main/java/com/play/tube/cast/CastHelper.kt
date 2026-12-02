package com.play.tube.cast

import android.app.Activity
import android.net.Uri
import android.widget.Toast
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.common.images.WebImage
import com.play.tube.playback.PlaybackCenter
import com.play.tube.playback.effectiveHeight

/**
 * "TV'de oynat": sends the current video to a Chromecast / Google TV.
 * Everything is wrapped in try/catch — on phones without Google Play
 * services the feature just reports that it is unavailable.
 */
object CastHelper {

    private var listenerAdded = false
    private var pendingLoad = false

    private fun context(activity: Activity): CastContext? =
        try { CastContext.getSharedInstance(activity.applicationContext) } catch (_: Throwable) { null }

    /** Opens the device chooser, or sends the video at once when already connected. */
    fun castCurrent(activity: Activity) {
        val cc = context(activity)
        if (cc == null) {
            Toast.makeText(activity, "TV'ye yansıtma bu cihazda kullanılamıyor (Google Play Hizmetleri gerekli)", Toast.LENGTH_LONG).show()
            return
        }
        try {
            if (!listenerAdded) {
                cc.sessionManager.addSessionManagerListener(listener(activity.applicationContext), CastSession::class.java)
                listenerAdded = true
            }
            val session = cc.sessionManager.currentCastSession
            if (session != null && session.isConnected) {
                load(activity.applicationContext, session)
                return
            }
            pendingLoad = true
            // Hidden route button: its click shows the system device chooser.
            val button = MediaRouteButton(activity)
            CastButtonFactory.setUpMediaRouteButton(activity.applicationContext, button)
            val root = activity.window.decorView as android.view.ViewGroup
            button.alpha = 0f
            root.addView(button, android.view.ViewGroup.LayoutParams(1, 1))
            button.post {
                val shown = button.performClick()
                if (!shown) Toast.makeText(activity, "Ağda TV bulunamadı. TV ile aynı Wi-Fi'de olun.", Toast.LENGTH_LONG).show()
                button.postDelayed({ root.removeView(button) }, 500)
            }
        } catch (t: Throwable) {
            Toast.makeText(activity, "TV'ye yansıtılamadı: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun listener(app: android.content.Context) = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(s: CastSession, id: String) { if (pendingLoad) load(app, s) }
        override fun onSessionResumed(s: CastSession, was: Boolean) { if (pendingLoad) load(app, s) }
        override fun onSessionStarting(s: CastSession) {}
        override fun onSessionStartFailed(s: CastSession, e: Int) { pendingLoad = false }
        override fun onSessionEnding(s: CastSession) {}
        override fun onSessionEnded(s: CastSession, e: Int) {}
        override fun onSessionResuming(s: CastSession, id: String) {}
        override fun onSessionResumeFailed(s: CastSession, e: Int) {}
        override fun onSessionSuspended(s: CastSession, r: Int) {}
    }

    private fun load(app: android.content.Context, session: CastSession) {
        pendingLoad = false
        try {
            val entry = PlaybackCenter.currentEntry
            val catalog = PlaybackCenter.catalog
            // TVs need one file with picture and sound together (YouTube offers these up to 360p/720p).
            val stream = catalog?.muxed?.maxByOrNull { it.effectiveHeight() }
            if (entry == null || stream == null) {
                Toast.makeText(app, "Bu video TV'ye gönderilemiyor", Toast.LENGTH_LONG).show()
                return
            }
            val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
                putString(MediaMetadata.KEY_TITLE, entry.title)
                putString(MediaMetadata.KEY_SUBTITLE, entry.uploader)
                if (entry.thumbnailUrl.isNotBlank()) addImage(WebImage(Uri.parse(entry.thumbnailUrl)))
            }
            val info = MediaInfo.Builder(stream.content)
                .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                .setContentType("video/mp4")
                .setMetadata(meta)
                .build()
            val position = runCatching { PlaybackCenter.player.currentPosition }.getOrDefault(0L)
            session.remoteMediaClient?.load(
                MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(true).setCurrentTime(position).build()
            )
            runCatching { PlaybackCenter.player.pause() }
            Toast.makeText(app, "TV'de oynatılıyor: ${session.castDevice?.friendlyName ?: "TV"}", Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
            Toast.makeText(app, "TV'ye gönderilemedi: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }
}
