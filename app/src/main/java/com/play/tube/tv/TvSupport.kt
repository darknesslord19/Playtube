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
            (v.width >= v.rootView.width * 0.98f && v.height >= v.rootView.height * 0.6f)) return
        if (v.getTag(TAG) == null) v.setTag(TAG, Holder(v.foreground))
        v.foreground = GradientDrawable().apply {
            cornerRadius = 14 * d
            setStroke((3 * d).toInt(), accent)
            setColor((accent and 0x00FFFFFF) or 0x1F000000)
        }
        v.animate().scaleX(1.04f).scaleY(1.04f).setDuration(120).start()
    }

    private fun unmark(v: View) {
        (v.getTag(TAG) as? Holder)?.let { v.foreground = it.fg; v.setTag(TAG, null) }
        v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
    }

    private class Holder(val fg: android.graphics.drawable.Drawable?)
    private val TAG = com.play.tube.R.id.tv_focus_tag
}
