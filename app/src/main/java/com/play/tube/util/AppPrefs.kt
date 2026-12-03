package com.play.tube.util

import android.content.Context
import android.content.SharedPreferences

object AppPrefs {

    private const val PREFS_NAME = "playtube_prefs"
    private const val KEY_COUNTRY = "country"
    private const val KEY_THEME = "theme"
    private const val KEY_ACCENT = "accent"
    private const val KEY_VIDEO_AUTOPLAY_NEXT = "video_autoplay_next"
    private const val KEY_SMART_STREAMING = "smart_streaming"
    private const val KEY_MUSIC_AUDIO_QUALITY = "music_audio_quality"
    private const val KEY_MUSIC_AUTOPLAY_NEXT = "music_autoplay_next"
    private const val KEY_ANIMATIONS = "animations"
    private const val KEY_SEEK_STEP_SEC = "seek_step_sec"
    private const val KEY_WIFI_ONLY_DOWNLOADS = "wifi_only_downloads"
    private const val KEY_SKIP_SILENCE = "skip_silence"

    // Default video quality: separate values for Wi-Fi and mobile data.
    private const val KEY_DEFAULT_VIDEO_HEIGHT_WIFI = "default_video_height_wifi"
    private const val KEY_DEFAULT_VIDEO_HEIGHT_DATA = "default_video_height_data"
    // Legacy single-quality key (pre 1.1.0) used for the one-time migration.
    private const val KEY_DEFAULT_VIDEO_HEIGHT_LEGACY = "default_video_height"

    // Fullscreen video scale mode: fit / crop / stretch.
    private const val KEY_FULLSCREEN_SCALE = "fullscreen_scale"

    const val DEFAULT_COUNTRY = "TR"

    const val THEME_AUTO = "auto"
    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"
    const val THEME_PITCH_BLACK = "pitch_black"

    const val AUDIO_QUALITY_HIGH = "high"
    const val AUDIO_QUALITY_MEDIUM = "medium"
    const val AUDIO_QUALITY_LOW = "low"

    const val SCALE_FIT = "fit"
    const val SCALE_CROP = "crop"
    const val SCALE_STRETCH = "stretch"

    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        migrateLegacyQuality()
    }

    /**
     * One-time migration: carries the pre-1.1.0 single "default video quality"
     * into the Wi-Fi slot (and a data-friendly value into the data slot) so
     * existing users keep a sensible starting point.
     */
    private fun migrateLegacyQuality() {
        if (!sp.contains(KEY_DEFAULT_VIDEO_HEIGHT_LEGACY)) return
        if (!sp.contains(KEY_DEFAULT_VIDEO_HEIGHT_WIFI) && !sp.contains(KEY_DEFAULT_VIDEO_HEIGHT_DATA)) {
            val legacy = sp.getInt(KEY_DEFAULT_VIDEO_HEIGHT_LEGACY, 720)
            sp.edit()
                .putInt(KEY_DEFAULT_VIDEO_HEIGHT_WIFI, legacy.coerceAtLeast(720))
                .putInt(KEY_DEFAULT_VIDEO_HEIGHT_DATA, legacy.coerceAtMost(480))
                .apply()
        }
        sp.edit().remove(KEY_DEFAULT_VIDEO_HEIGHT_LEGACY).apply()
    }

    var country: String?
        get() = sp.getString(KEY_COUNTRY, null)
        set(value) {
            sp.edit().putString(KEY_COUNTRY, value).apply()
        }

    val countryOrDefault: String
        get() = country ?: DEFAULT_COUNTRY

    /** UI theme: auto / light / dark / pitch_black (default keeps the old always-dark look). */
    var theme: String
        get() = sp.getString(KEY_THEME, THEME_DARK) ?: THEME_DARK
        set(value) {
            sp.edit().putString(KEY_THEME, value).apply()
        }

    /** Accent color key: red / blue / purple / green / orange / pink / teal. */
    /** Colors the user made in Theme > "Kendi renklerim" ("#RRGGBB"). */
    var customAccents: List<String>
        get() = (sp.getString("custom_accents", "") ?: "").split(",").filter { it.startsWith("#") }
        set(value) { sp.edit().putString("custom_accents", value.distinct().joinToString(",")).apply() }

    var accent: String
        get() = sp.getString(KEY_ACCENT, "#E02424") ?: "#E02424"
        set(value) {
            sp.edit().putString(KEY_ACCENT, value).apply()
        }

    // ----- Default video quality (per network type) -----

    /** 0 = auto (best available), otherwise a pixel height like 720. Default: 720p (fast start). */
    var defaultVideoHeightWifi: Int
        get() = sp.getInt(KEY_DEFAULT_VIDEO_HEIGHT_WIFI, 720)
        set(value) {
            sp.edit().putInt(KEY_DEFAULT_VIDEO_HEIGHT_WIFI, value).apply()
        }

    /** Mobile-data default. Lower default: 480p keeps buffered starts smooth on slow radios. */
    var defaultVideoHeightData: Int
        get() = sp.getInt(KEY_DEFAULT_VIDEO_HEIGHT_DATA, 480)
        set(value) {
            sp.edit().putInt(KEY_DEFAULT_VIDEO_HEIGHT_DATA, value).apply()
        }

    /**
     * The default that applies right now: the Wi-Fi pick when the current
     * network is unmetered Wi-Fi, the data pick otherwise.
     */
    fun defaultVideoHeightNow(context: Context): Int =
        if (Net.isOnWifi(context)) defaultVideoHeightWifi else defaultVideoHeightData

    /**
     * Adaptive (DASH) start for "Auto" / default-quality playback: begins with small
     * segments and adapts the quality like the official player. Turn off to always
     * use the plain single-file stream.
     */
    var smartStreaming: Boolean
        get() = sp.getBoolean(KEY_SMART_STREAMING, true)
        set(value) {
            sp.edit().putBoolean(KEY_SMART_STREAMING, value).apply()
        }

    var videoAutoplayNext: Boolean
        get() = sp.getBoolean(KEY_VIDEO_AUTOPLAY_NEXT, true)
        set(value) {
            sp.edit().putBoolean(KEY_VIDEO_AUTOPLAY_NEXT, value).apply()
        }

    /** Music streaming quality: high / medium / low. */
    var musicAudioQuality: String
        get() = sp.getString(KEY_MUSIC_AUDIO_QUALITY, AUDIO_QUALITY_HIGH) ?: AUDIO_QUALITY_HIGH
        set(value) {
            sp.edit().putString(KEY_MUSIC_AUDIO_QUALITY, value).apply()
        }

    var musicAutoplayNext: Boolean
        get() = sp.getBoolean(KEY_MUSIC_AUTOPLAY_NEXT, true)
        set(value) {
            sp.edit().putBoolean(KEY_MUSIC_AUTOPLAY_NEXT, value).apply()
        }

    /** UI animations (tab switches, transitions): on by default. */
    var animations: Boolean
        get() = sp.getBoolean(KEY_ANIMATIONS, true)
        set(value) {
            sp.edit().putBoolean(KEY_ANIMATIONS, value).apply()
        }

    /** Double-tap / skip step in seconds (5, 10, 15 or 30). */
    var seekStepSec: Int
        get() = sp.getInt(KEY_SEEK_STEP_SEC, 10)
        set(value) {
            sp.edit().putInt(KEY_SEEK_STEP_SEC, value).apply()
        }

    /** When on, downloads can only be started on Wi-Fi. */
    var introSeen: Boolean
        get() = sp.getBoolean("intro_seen", false)
        set(value) { sp.edit().putBoolean("intro_seen", value).apply() }

    var wifiOnlyDownloads: Boolean
        get() = sp.getBoolean(KEY_WIFI_ONLY_DOWNLOADS, false)
        set(value) {
            sp.edit().putBoolean(KEY_WIFI_ONLY_DOWNLOADS, value).apply()
        }

    /** SponsorBlock: auto-skip sponsor / self-promo / interaction-reminder segments. */
    var sponsorBlock: Boolean
        get() = sp.getBoolean("sponsor_block", true)
        set(value) {
            sp.edit().putBoolean("sponsor_block", value).apply()
        }

    /** SponsorBlock: also auto-skip intro and outro segments (off by default). */
    var sponsorBlockIntro: Boolean
        get() = sp.getBoolean("sponsor_block_intro", false)
        set(value) {
            sp.edit().putBoolean("sponsor_block_intro", value).apply()
        }

    /** Skip silent parts while playing (video player setting). */
    var skipSilence: Boolean
        get() = sp.getBoolean(KEY_SKIP_SILENCE, false)
        set(value) {
            sp.edit().putBoolean(KEY_SKIP_SILENCE, value).apply()
        }

    /** Fullscreen video scale preference: fit / crop / stretch (default: fit). */
    var fullscreenScale: String
        get() = sp.getString(KEY_FULLSCREEN_SCALE, SCALE_FIT) ?: SCALE_FIT
        set(value) {
            sp.edit().putString(KEY_FULLSCREEN_SCALE, value).apply()
        }
    // ----- Bottom navigation tabs (Home and Menu are always shown) -----

    const val TAB_MUSIC = "music"
    const val TAB_MOVIES = "movies"
    const val TAB_SHORTS = "shorts"
    const val TAB_SUBS = "subs"
    const val TAB_DOWNLOADS = "downloads"

    /** Optional tabs, in the order they appear in the bar and in settings. */
    val OPTIONAL_TABS = listOf(TAB_MUSIC, TAB_MOVIES, TAB_SHORTS, TAB_SUBS, TAB_DOWNLOADS)
    private val DEFAULT_TABS = setOf(TAB_MUSIC, TAB_MOVIES, TAB_SUBS, TAB_DOWNLOADS)

    /** Which optional tabs are switched on. */
    var enabledTabs: Set<String>
        get() = sp.getString("nav_tabs", null)
            ?.split(",")?.filter { it.isNotBlank() }?.toSet()
            ?: DEFAULT_TABS
        set(value) {
            sp.edit().putString("nav_tabs", value.joinToString(",")).apply()
        }

    fun isTabEnabled(tab: String): Boolean = tab in enabledTabs

    fun setTabEnabled(tab: String, enabled: Boolean) {
        enabledTabs = if (enabled) enabledTabs + tab else enabledTabs - tab
    }

    // ----- Movies tab categories -----

    val DEFAULT_MOVIE_CATEGORIES = listOf(
        "Animasyon", "Aksiyon", "Fantastik", "Bilim Kurgu",
        "Korku", "Komedi", "Dram", "Gerilim"
    )

    /** User editable list of movie categories (one search topic each). */
    var movieCategories: List<String>
        get() = sp.getString("movie_categories", null)
            ?.split("\n")?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: DEFAULT_MOVIE_CATEGORIES
        set(value) {
            sp.edit().putString("movie_categories", value.joinToString("\n")).apply()
        }

    /** Shorts: repeat the current short (true, like YouTube) or move on to the next one. */
    var shortsLoop: Boolean
        get() = sp.getBoolean("shorts_loop", true)
        set(value) { sp.edit().putBoolean("shorts_loop", value).apply() }

    // ----- Now Playing look -----

    const val NP_DEFAULT = "default"
    const val NP_DARK = "darkness"
    const val NP_DARK_DECK = "darkness_deck"
    const val NP_DARK_VINYL = "darkness_vinyl"

    /** Plak rengi for "Darknes düzen 2": 0 = automatic (from the song cover). */
    var vinylColor: Int
        get() = sp.getInt("vinyl_color", 0)
        set(value) { sp.edit().putInt("vinyl_color", value).apply() }

    /** Müzik çalma ekranı görünümü: Varsayılan / Darknes düzen / Darknes düzen 1 (pikap). */
    var nowPlayingStyle: String
        get() = sp.getString("now_playing_style", NP_DEFAULT) ?: NP_DEFAULT
        set(value) { sp.edit().putString("now_playing_style", value).apply() }

    // ----- Music tab genres -----

    /** name to search text; an empty search text means "Trend" (the charts shelf). */
    val DEFAULT_MUSIC_GENRES: List<Pair<String, String>> = listOf(
        "Trend" to "",
        "Türkçe Pop" to "türkçe pop şarkılar",
        "Pop" to "pop hits",
        "Rap" to "türkçe rap şarkılar",
        "Rock" to "rock şarkılar",
        "Arabesk" to "arabesk şarkılar",
        "Halk Müziği" to "türk halk müziği",
        "Slow" to "slow şarkılar",
        "Elektronik" to "edm hits",
        "Lofi" to "lofi müzik",
        "Klasik" to "klasik müzik",
        "Enstrümantal" to "enstrümantal müzik"
    )

    /** User editable music genres shown as tiles on the Müzik tab. */
    var musicGenres: List<Pair<String, String>>
        get() = sp.getString("music_genres", null)
            ?.split("\n")?.filter { it.isNotBlank() }
            ?.map { it.substringBefore("\t").trim() to it.substringAfter("\t", "").trim() }
            ?.filter { it.first.isNotEmpty() }
            ?: DEFAULT_MUSIC_GENRES
        set(value) {
            sp.edit().putString("music_genres", value.joinToString("\n") { "${it.first}\t${it.second}" }).apply()
        }

    // ----- Audio language (dubbing) -----

    const val AUDIO_LANG_TR = "tr"
    const val AUDIO_LANG_ORIGINAL = "original"

    /** Preferred audio track: Turkish dub by default, or the original audio. */
    var audioLang: String
        get() = sp.getString("audio_lang", AUDIO_LANG_TR) ?: AUDIO_LANG_TR
        set(value) {
            sp.edit().putString("audio_lang", value).apply()
        }

    val preferTurkishDub: Boolean get() = audioLang == AUDIO_LANG_TR
}
