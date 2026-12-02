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

    fun isTv(context: Context): Boolean =
        (context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType ==
            Configuration.UI_MODE_TYPE_TELEVISION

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

    private fun mark(v: View, accent: Int, d: Float) {
        if (v.width == 0 || v.width > v.rootView.width * 0.95f) return // skip whole-screen containers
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
