package com.play.tube

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.play.tube.net.OkHttpDownloader
import com.play.tube.playback.PlaybackCenter
import com.play.tube.util.AppPrefs
import com.play.tube.util.CrashReporter
import com.play.tube.util.Themes
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization

class PlayTubeApp : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()

        // Fork note: the original build refused to start when the APK was not
        // signed with the upstream author's private key (util/SignatureGuard.kt).
        // A fork is necessarily signed with its own key, so that check is not
        // called here anymore. The class is kept only for reference.

        // Local crash reporting first — installed before anything else so a
        // crash during init (prefs, players, extractor) is still logged.
        //
        // This replaces Firebase Crashlytics: google-services.json (which
        // contains the Firebase web API key) used to live in this open-source
        // repo, so GitHub secret scanning flagged the key on every push — an
        // API key in public source can never be kept secret. Crash logs are
        // now written to a "PlayTube" folder on the user's device instead;
        // see util/CrashReporter.kt and Settings → Crash logs.
        CrashReporter.install(this)

        AppPrefs.init(this)
        PlaybackCenter.init(this)
        watchAppVisibility()
        Themes.applyDefaultNightMode()

        CrashReporter.logBreadcrumb(
            "PlayTube ${BuildConfig.VERSION_NAME} started"
        )

        NewPipe.init(
            OkHttpDownloader,
            Localization("en", "US"),
            ContentCountry(AppPrefs.countryOrDefault)
        )
        // Downloads now run through the app's own multi-thread engine
        // (DownloadCenter), so there is no system DownloadManager broadcast
        // to listen for anymore.
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .crossfade(true)
            .build()

    /**
     * Tells the player when no screen of the app is visible, so it can stop
     * downloading the picture of a video that nobody is looking at. A short
     * delay avoids flicker while moving between our own screens.
     */
    private fun watchAppVisibility() {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var started = 0
        val hide = Runnable {
            PlaybackCenter.setAppVisible(false)
            // The app was really left: the next open checks for updates again.
            com.play.tube.util.UpdateChecker.checkedThisOpen = false
        }
        // On a TV, phones running PlayTube can find and control this app over the Wi-Fi.
        if (com.play.tube.tv.TvSupport.linkEnabled(this)) runCatching {
            com.play.tube.link.TvLinkServer.start(this)
            android.widget.Toast.makeText(this, "Telefondan kumanda kodu: " + com.play.tube.link.TvLinkServer.pin(this), android.widget.Toast.LENGTH_LONG).show()
        }
        registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: android.app.Activity) {
                started++
                handler.removeCallbacks(hide)
                PlaybackCenter.setAppVisible(true)
            }

            override fun onActivityStopped(activity: android.app.Activity) {
                started = (started - 1).coerceAtLeast(0)
                if (started == 0) handler.postDelayed(hide, 2000L)
            }

            override fun onActivityCreated(a: android.app.Activity, s: android.os.Bundle?) {
                runCatching { com.play.tube.tv.TvSupport.attach(a) }
            }
            override fun onActivityResumed(a: android.app.Activity) {
                com.play.tube.link.TvLinkServer.setTopActivity(a)
            }
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivitySaveInstanceState(a: android.app.Activity, s: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
    }
}
