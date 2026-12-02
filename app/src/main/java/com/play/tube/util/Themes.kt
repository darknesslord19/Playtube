package com.play.tube.util

import android.app.Activity
import android.content.Context
import android.util.TypedValue
import androidx.appcompat.app.AppCompatDelegate
import com.play.tube.R
import java.util.Collections
import java.util.WeakHashMap

/**
 * Theme plumbing: night mode (auto / light / dark) plus the pitch-black
 * variant and the user-selectable accent color. [apply] must be called on
 * every activity before super.onCreate / setContentView; the night mode is
 * set once per process from the Application.
 */
object Themes {

    /**
     * Theme + accent signature each activity applied in onCreate. Kept per
     * activity (weak) so back-stack screens can detect a change on resume
     * WITHOUT the global dirty flag re-recreating the already-refreshed
     * foreground activity a second (or third) time.
     */
    private val appliedStamps: MutableMap<Activity, String> =
        Collections.synchronizedMap(WeakHashMap<Activity, String>())

    private fun stampOf(): String = "${AppPrefs.theme}|${AppPrefs.accent}"

    fun nightModeOf(theme: String): Int = when (theme) {
        AppPrefs.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
        AppPrefs.THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
        AppPrefs.THEME_PITCH_BLACK -> AppCompatDelegate.MODE_NIGHT_YES
        else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    }

    /** Legacy accent names (older versions) mapped to colors. */
    private val LEGACY = mapOf(
        "red" to "#E02424", "blue" to "#42A5F5", "purple" to "#AB47BC", "green" to "#1DB954",
        "orange" to "#FFA726", "pink" to "#EC407A", "teal" to "#26C6DA"
    )

    /** The current accent as a color int — exact, including custom colors. */
    fun accentInt(accent: String = AppPrefs.accent): Int =
        parseHex(LEGACY[accent] ?: accent) ?: 0xFFE02424.toInt()

    fun parseHex(hex: String): Int? = runCatching {
        if (!hex.matches(Regex("#[0-9A-Fa-f]{6}"))) null
        else (0xFF000000 or hex.substring(1).toLong(16)).toInt()
    }.getOrNull()

    fun hexOf(color: Int): String = String.format("#%06X", color and 0xFFFFFF)

    /** Nearest generated overlay for any color (XML views use the overlay; code uses [accentInt]). */
    private fun nearestOverlay(color: Int): Int {
        val r = (color shr 16) and 255; val g = (color shr 8) and 255; val b = color and 255
        var best = 0; var bestD = Long.MAX_VALUE
        AccentPalette.COLORS.forEachIndexed { i, c ->
            val dr = r - ((c shr 16) and 255); val dg = g - ((c shr 8) and 255); val db = b - (c and 255)
            val rm = (r + ((c shr 16) and 255)) / 2
            val d = ((512 + rm) * dr * dr shr 8) + 4L * dg * dg + ((767 - rm) * db * db shr 8)
            if (d < bestD) { bestD = d; best = i }
        }
        return AccentPalette.STYLES[best]
    }

    private fun accentOverlayOf(accent: String): Int =
        if (accent.startsWith("#")) nearestOverlay(accentInt(accent)) else when (accent) {
        "blue" -> R.style.ThemeOverlay_PlayTube_Accent_Blue
        "purple" -> R.style.ThemeOverlay_PlayTube_Accent_Purple
        "green" -> R.style.ThemeOverlay_PlayTube_Accent_Green
        "orange" -> R.style.ThemeOverlay_PlayTube_Accent_Orange
        "pink" -> R.style.ThemeOverlay_PlayTube_Accent_Pink
        "teal" -> R.style.ThemeOverlay_PlayTube_Accent_Teal
        else -> R.style.ThemeOverlay_PlayTube_Accent
    }

    /** Applies the stored night mode. Call once from Application.onCreate. */
    fun applyDefaultNightMode() {
        AppCompatDelegate.setDefaultNightMode(nightModeOf(AppPrefs.theme))
    }

    /** Applies pitch-black + accent to one activity. Call before setContentView. */
    fun apply(activity: Activity) {
        if (AppPrefs.theme == AppPrefs.THEME_PITCH_BLACK) {
            activity.setTheme(R.style.Theme_PlayTube_PitchBlack)
        }
        activity.theme.applyStyle(accentOverlayOf(AppPrefs.accent), true)
        appliedStamps[activity] = stampOf()
    }

    /**
     * Persists a new theme and refreshes everything exactly once:
     * a real night-mode change lets AppCompatDelegate recreate all activities
     * by itself; same-mode switches (dark <-> pitch_black) recreate just the
     * calling activity. Others catch up via [recreateIfNeeded] on resume.
     */
    fun setTheme(theme: String, activity: Activity? = null) {
        AppPrefs.theme = theme
        val newMode = nightModeOf(theme)
        val modeChanged = AppCompatDelegate.getDefaultNightMode() != newMode
        AppCompatDelegate.setDefaultNightMode(newMode)
        if (!modeChanged) {
            activity?.recreate()
        }
    }

    /** Persists a new accent and refreshes the visible activity immediately. */
    fun setAccent(accent: String, activity: Activity? = null) {
        AppPrefs.accent = accent
        activity?.recreate()
    }

    /** Activities call this in onResume; returns true when recreating. */
    fun recreateIfNeeded(activity: Activity): Boolean {
        if (appliedStamps[activity] == stampOf()) return false
        activity.recreate()
        return true
    }

    /** Resolves a theme attribute to a color (for programmatic views). */
    fun color(context: Context, attrResId: Int): Int {
        val tv = TypedValue()
        context.theme.resolveAttribute(attrResId, tv, true)
        return tv.data
    }

    fun accentColor(context: Context): Int =
        if (AppPrefs.accent.startsWith("#")) accentInt() else color(context, R.attr.accent)
    fun elevatedColor(context: Context): Int = color(context, R.attr.elevatedBg)

    /** Text colors follow the day/night palette directly. */
    fun onSurfaceColor(context: Context): Int = context.getColor(R.color.on_surface)
    fun onSurfaceVariantColor(context: Context): Int = context.getColor(R.color.on_surface_variant)
}
