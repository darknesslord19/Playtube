package com.play.tube.tv

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.view.View
import com.play.tube.util.Themes

/**
 * Android TV: there is no touch, so the focused item (moved with the remote's
 * arrows) gets a clear accent ring and grows slightly. Phones are untouched.
 */
object TvSupport {

    private var cached: Boolean? = null

    /**
     * Many Android TV boxes don't report "television" mode, so also look at the
     * leanback / TV features and at the missing touchscreen.
     */
    fun isTv(context: Context): Boolean = cached ?: run {
        val app = context.applicationContext
        val pm = app.packageManager
        ((app.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType ==
            Configuration.UI_MODE_TYPE_TELEVISION) ||
            pm.hasSystemFeature("android.software.leanback") ||
            pm.hasSystemFeature("android.hardware.type.television") ||
            !pm.hasSystemFeature("android.hardware.touchscreen")
    }.also { cached = it }

    /** TV mode: detected automatically, or switched on by hand in Settings. */
    fun linkEnabled(context: Context): Boolean =
        context.getSharedPreferences("tv_link_server", Context.MODE_PRIVATE).getBoolean("enabled", isTv(context))

    fun setLinkEnabled(context: Context, on: Boolean) =
        context.getSharedPreferences("tv_link_server", Context.MODE_PRIVATE).edit().putBoolean("enabled", on).apply()

    fun attach(activity: Activity) {
        if (!isTv(activity)) return
        val root = activity.window?.decorView ?: return
        val d = activity.resources.displayMetrics.density
        val accent = runCatching { Themes.accentColor(activity) }.getOrDefault(0xFFE02424.toInt())
        // TV picture edges are often cut off (overscan): keep content inside the safe area.
        // Players stay edge to edge (full screen video).
        val fullScreen = activity is com.play.tube.ui.player.PlayerActivity ||
            activity is com.play.tube.ui.shorts.ShortsActivity ||
            activity.javaClass.simpleName.contains("NowPlaying")
        if (!fullScreen) activity.findViewById<android.view.ViewGroup>(android.R.id.content)?.let { c ->
            c.setPadding((32 * d).toInt(), (18 * d).toInt(), (32 * d).toInt(), (18 * d).toInt())
        }
        root.viewTreeObserver.addOnGlobalFocusChangeListener { old, new ->
            old?.let { unmark(it) }
            new?.let { mark(it, accent, d) }
        }
    }

    /** Makes the views of a TV-hostile layout reachable with the remote. */
    fun makeFocusable(vararg views: View) = views.forEach { it.isFocusable = true; it.isFocusableInTouchMode = false }

    private fun mark(v: View, accent: Int, d: Float) {
        // Skip scrolling containers and whole-screen layouts; mark the actual item.
        if (v.width == 0 || v is androidx.recyclerview.widget.RecyclerView || v is android.widget.ScrollView ||
            v is androidx.core.widget.NestedScrollView ||
            v is androidx.media3.ui.PlayerView || v.parent is androidx.media3.ui.PlayerView ||
            (v.width >= v.rootView.width * 0.8f && v.height >= v.rootView.height * 0.5f)) return
        if (v.getTag(TAG) == null) v.setTag(TAG, Holder(v.foreground))
        v.foreground = GradientDrawable().apply {
            cornerRadius = 14 * d
            setStroke((3 * d).toInt(), accent)
            setColor((accent and 0x00FFFFFF) or 0x14000000)
        }

    }

    private fun unmark(v: View) {
        (v.getTag(TAG) as? Holder)?.let { v.foreground = it.fg; v.setTag(TAG, null) }

    }

    private class Holder(val fg: android.graphics.drawable.Drawable?)
    private val TAG = com.play.tube.R.id.tv_focus_tag
}
