package com.play.tube.ui.menu

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.play.tube.R
import com.play.tube.data.LocalStore
import com.play.tube.data.RecommendEngine
import com.play.tube.databinding.ActivitySettingsPageBinding
import com.play.tube.download.DownloadCenter
import com.play.tube.playback.PlaybackCenter
import com.play.tube.util.AppPrefs
import com.play.tube.util.CrashReporter
import com.play.tube.util.Themes
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One full settings PAGE per area (general / video / music) — the menu used
 * to cram these into short-lived bottom sheets, now each area gets its own
 * screen with a back arrow, like the official YouTube app's settings.
 */
class SettingsPageActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsPageBinding

    private val pageType: Int by lazy {
        intent.getIntExtra(EXTRA_TYPE, TYPE_GENERAL)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.apply(this)
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsPageBinding.inflate(layoutInflater)
        setContentView(binding.root)
        com.play.tube.ui.common.MiniBar.attach(this)

        binding.title.text = when (pageType) {
            TYPE_VIDEO -> getString(R.string.menu_video_settings)
            TYPE_MUSIC -> getString(R.string.menu_music_settings)
            else -> getString(R.string.menu_settings)
        }
        binding.backButton.setOnClickListener { finish() }

        render()
    }

    override fun onResume() {
        super.onResume()
        // Theme / accent change while a picker dialog was up (or the app was
        // backgrounded): rebuild the page with fresh colors.
        if (Themes.recreateIfNeeded(this)) return
        render()
    }

    private fun render() {
        val content = binding.content
        content.removeAllViews()
        when (pageType) {
            TYPE_VIDEO -> renderVideo(content)
            TYPE_MUSIC -> renderMusic(content)
            else -> renderGeneral(content)
        }
        groupRows(content)
    }

    /** Wraps consecutive rows into one glossy card with hairline dividers. */
    private fun groupRows(content: LinearLayout) {
        val views = (0 until content.childCount).map { content.getChildAt(it) }
        content.removeAllViews()
        var group: LinearLayout? = null
        views.forEach { v ->
            if (v.tag == ROW_TAG) {
                val g = group ?: LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_glass_card)
                    clipToOutline = true
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).also { it.topMargin = dp(8) }
                    content.addView(this)
                    group = this
                }
                if (g.childCount > 0) {
                    g.addView(View(this).apply { setBackgroundColor(getColor(R.color.glass_stroke)) },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).also { it.marginStart = dp(66) })
                }
                (v.layoutParams as? LinearLayout.LayoutParams)?.topMargin = 0
                g.addView(v)
            } else {
                group = null
                content.addView(v)
            }
        }
    }

    // ----- General -----

    private fun renderGeneral(content: LinearLayout) {
        // Always visible: on a TV this shows the code phones need; any device can be switched to TV mode.
        content.addView(sectionLabel("Telefondan kumanda (TV)"))
        val linkOn = com.play.tube.tv.TvSupport.linkEnabled(this)
        content.addView(menuRow("Bu cihaz TV", getString(if (linkOn) R.string.on else R.string.off)) {
            val on = !com.play.tube.tv.TvSupport.linkEnabled(this)
            com.play.tube.tv.TvSupport.setLinkEnabled(this, on)
            if (on) com.play.tube.link.TvLinkServer.start(this) else com.play.tube.link.TvLinkServer.stop()
            render()
        })
        if (linkOn) {
            content.addView(menuRow("Bağlanma kodu", com.play.tube.link.TvLinkServer.pin(this)) {
                com.play.tube.ui.common.PremiumDialog(this)
                    .setTitle("Bağlanma kodu: " + com.play.tube.link.TvLinkServer.pin(this))
                    .setMessage("Telefonda DarknesTube'da bir video açın › \"TV'de oynat\" › listeden \"" +
                        com.play.tube.link.TvLinkServer.deviceName() + "\" seçin › bu kodu yazın.\n\nTelefon ile TV aynı Wi-Fi'de olmalı ve TV'de PlayTube açık olmalı.")
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            })
        }
        content.addView(sectionLabel(getString(R.string.section_appearance)))
        content.addView(
            menuRow(getString(R.string.settings_theme), themeLabel() + " · " + ThemeActivity.accentName(this)) {
                ThemeActivity.start(this)
            }
        )
        content.addView(
            menuRow(
                getString(R.string.settings_animations),
                if (AppPrefs.animations) getString(R.string.on) else getString(R.string.off)
            ) {
                AppPrefs.animations = !AppPrefs.animations
                render()
            }
        )
        // Bottom menu: switch the optional tabs on and off (Home and Menu stay).
        content.addView(sectionLabel(getString(R.string.section_bottom_menu)))
        content.addView(
            TextView(this).apply {
                text = getString(R.string.bottom_menu_hint)
                textSize = 12.5f
                setTextColor(getColor(R.color.on_surface_variant))
                setPadding(dp(6), dp(4), dp(6), dp(2))
            }
        )
        AppPrefs.OPTIONAL_TABS.forEach { tab ->
            content.addView(
                menuRow(
                    tabLabel(tab),
                    if (AppPrefs.isTabEnabled(tab)) getString(R.string.on) else getString(R.string.off)
                ) {
                    AppPrefs.setTabEnabled(tab, !AppPrefs.isTabEnabled(tab))
                    render()
                }
            )
        }
        // Movies tab: the category chips are editable.
        content.addView(sectionLabel(getString(R.string.section_movies)))
        content.addView(
            menuRow(
                getString(R.string.settings_movie_categories),
                getString(R.string.movie_categories_count_fmt, AppPrefs.movieCategories.size)
            ) {
                showMovieCategoriesSheet()
            }
        )
        content.addView(sectionLabel(getString(R.string.section_downloads)))
        content.addView(
            menuRow(
                getString(R.string.settings_wifi_only_downloads),
                if (AppPrefs.wifiOnlyDownloads) getString(R.string.on) else getString(R.string.off)
            ) {
                AppPrefs.wifiOnlyDownloads = !AppPrefs.wifiOnlyDownloads
                render()
            }
        )
        // Local crash logs (Firebase-free crash reporting) — see
        // util/CrashReporter.kt. Row shows how many reports are on the device.
        content.addView(sectionLabel(getString(R.string.section_support)))
        content.addView(
            menuRow(getString(R.string.settings_diagnostics), "") {
                runDiagnostics()
            }
        )
        content.addView(
            menuRow(getString(R.string.settings_crash_logs), crashLogCountLabel()) {
                showCrashLogsSheet()
            }
        )
        // "Clear data" lives here now — it used to be a stray menu card.
        content.addView(
            menuRow(getString(R.string.menu_clear_data), "") {
                showClearDataSheet()
            }
        )
        // About: license notice, credits, source code and privacy policy.
        content.addView(sectionLabel(getString(R.string.section_about)))
        content.addView(
            menuRow(getString(R.string.about_row_title), "") {
                AboutActivity.start(this)
            }
        )
    }

    // ----- Crash logs (local crash reporting viewer) -----

    /** Value label for the Crash logs row — number of reports on the device. */
    private fun crashLogCountLabel(): String =
        CrashReporter.listLogs(this).size.toString()

    /**
     * Bottom sheet listing every crash report saved on the device. Tap a row
     * to share that log file (e.g. to the developer via Telegram); Share all
     * sends everything at once; Delete all removes the files.
     */
    private fun showCrashLogsSheet() {
        val logs = CrashReporter.listLogs(this)
        val sheet = BottomSheetDialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(28))
        }
        root.addView(
            TextView(this).apply {
                text = getString(R.string.settings_crash_logs)
                textSize = 18f
                setTextColor(getColor(R.color.on_surface))
                setTypeface(null, Typeface.BOLD)
            }
        )
        root.addView(
            TextView(this).apply {
                text = getString(R.string.crash_logs_location_hint)
                textSize = 12f
                setTextColor(getColor(R.color.on_surface_variant))
                setPadding(0, dp(4), 0, dp(2))
            }
        )

        if (logs.isEmpty()) {
            root.addView(
                TextView(this).apply {
                    text = getString(R.string.crash_logs_empty)
                    textSize = 14f
                    setTextColor(getColor(R.color.on_surface_variant))
                    setPadding(dp(4), dp(14), dp(4), dp(6))
                }
            )
        } else {
            // Share-all + Delete-all side by side.
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).also { it.topMargin = dp(12) }
            }
            actions.addView(
                crashSheetAction(getString(R.string.crash_logs_share_all)) {
                    shareAllCrashLogs(logs)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    ).also { it.marginEnd = dp(5) }
                }
            )
            actions.addView(
                crashSheetAction(getString(R.string.crash_logs_delete_all)) {
                    confirmDeleteCrashLogs(logs.size, sheet)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    ).also { it.marginStart = dp(5) }
                }
            )
            root.addView(actions)

            logs.forEach { log ->
                root.addView(
                    crashLogRow(log) { shareCrashLog(log) }
                )
            }
        }

        val scroll = android.widget.ScrollView(this).apply { addView(root) }
        sheet.setContentView(scroll)
        sheet.behavior.peekHeight = dp(420)
        sheet.show()
    }

    /** One crash log row: file name bold, size + date below. Tap = share. */
    private fun crashLogRow(
        log: CrashReporter.CrashLogFile,
        onClick: () -> Unit
    ): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Themes.elevatedColor(this@SettingsPageActivity))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).also { it.topMargin = dp(10) }
            setOnClickListener { onClick() }
            addView(
                TextView(this@SettingsPageActivity).apply {
                    text = log.displayName
                    textSize = 14f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                    setTextColor(getColor(R.color.on_surface))
                    setTypeface(null, Typeface.BOLD)
                }
            )
            addView(
                TextView(this@SettingsPageActivity).apply {
                    text = crashRowSubtitle(log)
                    textSize = 12f
                    setTextColor(getColor(R.color.on_surface_variant))
                    setPadding(0, dp(2), 0, 0)
                }
            )
        }

    /** Small pill-shaped action button used at the top of the sheet. */
    private fun crashSheetAction(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setTextColor(getColor(R.color.on_surface))
            setTypeface(null, Typeface.BOLD)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Themes.elevatedColor(this@SettingsPageActivity))
            }
            setOnClickListener { onClick() }
        }

    private fun crashRowSubtitle(log: CrashReporter.CrashLogFile): String {
        val date = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault())
            .format(Date(log.timeMs))
        return "${formatLogSize(log.sizeBytes)} • $date"
    }

    private fun formatLogSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 ->
            String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024 ->
            String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private fun shareCrashLog(log: CrashReporter.CrashLogFile) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, log.uri)
            putExtra(Intent.EXTRA_SUBJECT, log.displayName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.crash_log_share)))
    }

    private fun shareAllCrashLogs(logs: List<CrashReporter.CrashLogFile>) {
        val uris = ArrayList<Uri>(logs.map { it.uri })
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/plain"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.crash_logs_share_all)))
    }

    private fun confirmDeleteCrashLogs(count: Int, sheet: BottomSheetDialog) {
        com.play.tube.ui.common.PremiumDialog(this)
            .setTitle(R.string.crash_logs_delete_all)
            .setMessage(R.string.crash_logs_delete_confirm)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                CrashReporter.deleteAllLogs(this)
                Toast.makeText(
                    this,
                    getString(R.string.crash_logs_deleted, count),
                    Toast.LENGTH_SHORT
                ).show()
                sheet.dismiss()
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ----- Clear data (moved here from the menu) -----

    private fun showClearDataSheet() {
        val sheet = BottomSheetDialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(28))
        }
        root.addView(
            TextView(this).apply {
                text = getString(R.string.menu_clear_data)
                textSize = 18f
                setTextColor(getColor(R.color.on_surface))
                setTypeface(null, Typeface.BOLD)
            }
        )

        fun clearRow(label: Int, title: Int, message: Int, done: Int, action: (Context) -> Unit) {
            root.addView(
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14), dp(14), dp(14), dp(14))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(Themes.elevatedColor(this@SettingsPageActivity))
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).also { it.topMargin = dp(10) }
                    setOnClickListener {
                        confirm(title, message, done, action)
                        sheet.dismiss()
                    }
                    addView(
                        TextView(this@SettingsPageActivity).apply {
                            text = getString(label)
                            textSize = 15f
                            setTextColor(getColor(R.color.on_surface))
                            setTypeface(null, Typeface.BOLD)
                        }
                    )
                }
            )
        }

        clearRow(
            R.string.clear_history, R.string.clear_history, R.string.clear_history_confirm,
            R.string.history_cleared
        ) { LocalStore.clearHistory(it); RecommendEngine.clearPlays(it) }
        clearRow(
            R.string.clear_music_history, R.string.clear_music_history,
            R.string.clear_music_history_confirm, R.string.music_history_cleared
        ) { LocalStore.clearMusicHistory(it) }
        clearRow(
            R.string.clear_search_history, R.string.clear_search_history,
            R.string.clear_search_history_confirm, R.string.search_history_cleared
        ) { RecommendEngine.clearSearches(it) }
        clearRow(
            R.string.clear_favorites, R.string.clear_favorites, R.string.clear_favorites_confirm,
            R.string.favorites_cleared
        ) { LocalStore.clearFavorites(it) }
        clearRow(
            R.string.clear_subscriptions, R.string.clear_subscriptions,
            R.string.clear_subscriptions_confirm, R.string.subscriptions_cleared
        ) { LocalStore.clearSubscriptions(it) }
        clearRow(
            R.string.clear_downloads, R.string.clear_downloads, R.string.clear_downloads_confirm,
            R.string.downloads_cleared
        ) { DownloadCenter.clearAll(it) }
        clearRow(
            R.string.clear_recommendations, R.string.clear_recommendations,
            R.string.clear_recommendations_confirm, R.string.recommendations_cleared
        ) {
            RecommendEngine.clearPlays(it)
            RecommendEngine.clearSearches(it)
        }

        val scroll = android.widget.ScrollView(this).apply { addView(root) }
        sheet.setContentView(scroll)
        sheet.behavior.peekHeight = dp(420)
        sheet.show()
    }

    private fun confirm(
        titleRes: Int,
        messageRes: Int,
        doneRes: Int,
        action: (Context) -> Unit
    ) {
        com.play.tube.ui.common.PremiumDialog(this)
            .setTitle(titleRes)
            .setMessage(messageRes)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                action(this)
                Toast.makeText(this, doneRes, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ----- Diagnostics: shows exactly where music / Shorts / video loading fails -----

    private fun runDiagnostics() {
        val tv = TextView(this).apply {
            text = getString(R.string.diag_running)
            textSize = 13f
            setTextColor(getColor(R.color.on_surface))
            setTextIsSelectable(true)
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        val scroll = android.widget.ScrollView(this).apply { addView(tv) }
        com.play.tube.ui.common.PremiumDialog(this)
            .setTitle(R.string.settings_diagnostics)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .show()

        val sb = StringBuilder()
        fun log(s: String) { sb.appendLine(s); tv.text = sb.toString() }

        fun rangeProbe(url: String): String = try {
            val client = okhttp3.OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val req = okhttp3.Request.Builder().url(url)
                .header("User-Agent", com.play.tube.net.OkHttpDownloader.USER_AGENT)
                .header("Range", "bytes=0-2047").build()
            client.newCall(req).execute().use { r ->
                val n = r.body?.bytes()?.size ?: 0
                "HTTP ${r.code}, $n bayt"
            }
        } catch (e: Exception) {
            "HATA ${e.javaClass.simpleName}: ${(e.message ?: "").take(120)}"
        }

        lifecycleScope.launch {
            log("Sürüm ${com.play.tube.BuildConfig.VERSION_NAME}, ülke ${AppPrefs.countryOrDefault}")

            suspend fun probe(label: String, url: String) {
                try {
                    val info = com.play.tube.data.YtRepository.streamInfo(url)
                    log("$label akış bilgisi TAMAM: ${(info.name ?: "").take(36)}")
                    log("  ses=${info.audioStreams.size} video=${info.videoOnlyStreams.size} birleşik=${info.videoStreams.size}")
                    val a = info.audioStreams.firstOrNull { it.isUrl }
                    if (a == null) { log("  kullanılabilir ses akışı YOK"); return }
                    log("  ses adresi testi: " + kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { rangeProbe(a.content) })
                } catch (e: Exception) {
                    log("$label akış bilgisi HATA: ${e.javaClass.simpleName}: ${(e.message ?: "").take(160)}")
                }
            }

            try {
                val r = com.play.tube.data.YtRepository.searchMusic("pop hits")
                log("Müzik araması: ${r.items.size} sonuç")
                r.items.firstOrNull()?.let { probe("Müzik", it.url) }
            } catch (e: Exception) {
                log("Müzik araması HATA: ${e.javaClass.simpleName}: ${(e.message ?: "").take(160)}")
            }
            try {
                val r = com.play.tube.data.YtRepository.searchVideos("#shorts")
                val shorts = r.items.filter { it.isShortFormContent || it.duration in 1..75L }
                log("Shorts araması: ${r.items.size} sonuç, kısa video: ${shorts.size}")
                shorts.firstOrNull()?.let { probe("Shorts", it.url) }
            } catch (e: Exception) {
                log("Shorts araması HATA: ${e.javaClass.simpleName}: ${(e.message ?: "").take(160)}")
            }
            try {
                val r = com.play.tube.data.YtRepository.searchVideos("müzik klip")
                log("Video araması: ${r.items.size} sonuç")
                r.items.firstOrNull { it.duration > 60 }?.let { probe("Video", it.url) }
            } catch (e: Exception) {
                log("Video araması HATA: ${e.javaClass.simpleName}: ${(e.message ?: "").take(160)}")
            }
            log(getString(R.string.diag_done))
        }
    }

    // ----- Bottom menu / movie categories / dubbing -----

    private fun tabLabel(tab: String): String = getString(
        when (tab) {
            AppPrefs.TAB_MUSIC -> R.string.tab_music
            AppPrefs.TAB_MOVIES -> R.string.tab_movies
            AppPrefs.TAB_SHORTS -> R.string.tab_shorts
            AppPrefs.TAB_SUBS -> R.string.tab_subscriptions
            else -> R.string.tab_downloads
        }
    )

    private fun audioLangLabel(): String = getString(
        if (AppPrefs.preferTurkishDub) R.string.audio_lang_tr else R.string.audio_lang_original
    )

    private fun showAudioLangPicker() {
        val options = listOf(
            AppPrefs.AUDIO_LANG_TR to getString(R.string.audio_lang_tr),
            AppPrefs.AUDIO_LANG_ORIGINAL to getString(R.string.audio_lang_original)
        )
        val current = options.indexOfFirst { it.first == AppPrefs.audioLang }.coerceAtLeast(0)
        com.play.tube.ui.common.PremiumDialog(this)
            .setTitle(R.string.settings_audio_lang)
            .setSingleChoiceItems(options.map { it.second }.toTypedArray(), current) { dialog, which ->
                AppPrefs.audioLang = options[which].first
                dialog.dismiss()
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Bottom sheet to add / delete the movie categories shown as chips on the Filmler tab. */
    private fun showMovieCategoriesSheet() {
        val sheet = BottomSheetDialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(28))
        }
        root.addView(
            TextView(this).apply {
                text = getString(R.string.movie_categories_title)
                textSize = 18f
                setTextColor(getColor(R.color.on_surface))
                setTypeface(null, Typeface.BOLD)
            }
        )

        fun sheetRow(label: String, actionLabel: String?, onClick: () -> Unit, onAction: (() -> Unit)? = null) {
            root.addView(
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14), dp(14), dp(14), dp(14))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(Themes.elevatedColor(this@SettingsPageActivity))
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).also { it.topMargin = dp(10) }
                    setOnClickListener { onClick() }
                    addView(
                        TextView(this@SettingsPageActivity).apply {
                            text = label
                            textSize = 15f
                            setTextColor(getColor(R.color.on_surface))
                            setTypeface(null, Typeface.BOLD)
                        },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    )
                    if (actionLabel != null && onAction != null) {
                        addView(
                            TextView(this@SettingsPageActivity).apply {
                                text = actionLabel
                                textSize = 18f
                                setTextColor(getColor(R.color.on_surface_variant))
                                setPadding(dp(12), dp(2), dp(4), dp(2))
                                setOnClickListener { onAction() }
                            }
                        )
                    }
                }
            )
        }

        val categories = AppPrefs.movieCategories
        categories.forEach { name ->
            sheetRow(name, "✕", onClick = {}) {
                com.play.tube.ui.common.PremiumDialog(this)
                    .setTitle(R.string.settings_movie_categories)
                    .setMessage(getString(R.string.movie_category_delete_fmt, name))
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        AppPrefs.movieCategories = AppPrefs.movieCategories.filter { it != name }
                        sheet.dismiss()
                        render()
                        showMovieCategoriesSheet()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
        sheetRow("+  " + getString(R.string.movie_category_add), null, onClick = {
            sheet.dismiss()
            showAddMovieCategoryDialog()
        })
        sheetRow(getString(R.string.movie_categories_reset), null, onClick = {
            AppPrefs.movieCategories = AppPrefs.DEFAULT_MOVIE_CATEGORIES
            Toast.makeText(this, R.string.movie_categories_reset_done, Toast.LENGTH_SHORT).show()
            sheet.dismiss()
            render()
        })

        val scroll = android.widget.ScrollView(this).apply { addView(root) }
        sheet.setContentView(scroll)
        sheet.behavior.peekHeight = dp(520)
        sheet.show()
    }

    private fun showAddMovieCategoryDialog() {
        val input = android.widget.EditText(this).apply {
            hint = getString(R.string.movie_category_hint)
            setSingleLine()
            setTextColor(getColor(R.color.on_surface))
            setHintTextColor(getColor(R.color.on_surface_variant))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        com.play.tube.ui.common.PremiumDialog(this)
            .setTitle(R.string.movie_category_add)
            .setView(input)
            .setPositiveButton(R.string.create_playlist) { _, _ ->
                val name = input.text.toString().trim()
                val existing = AppPrefs.movieCategories
                if (name.isEmpty() || existing.any { it.equals(name, ignoreCase = true) }) {
                    Toast.makeText(this, R.string.movie_category_exists, Toast.LENGTH_SHORT).show()
                } else {
                    AppPrefs.movieCategories = existing + name
                    render()
                    showMovieCategoriesSheet()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun nowPlayingStyleLabel() = when (AppPrefs.nowPlayingStyle) {
        AppPrefs.NP_DARK -> "Darknes düzen"
        AppPrefs.NP_DARK_DECK -> "Darknes düzen 1"
        AppPrefs.NP_DARK_VINYL -> "Darknes düzen 2"
        else -> "Varsayılan düzen"
    }

    private fun showNowPlayingStylePicker() {
        val options = listOf(
            AppPrefs.NP_DEFAULT to "Varsayılan düzen  ·  dönen CD",
            AppPrefs.NP_DARK to "Darknes düzen  ·  büyük kapak, cam düğmeler",
            AppPrefs.NP_DARK_DECK to "Darknes düzen 1  ·  pikap (plak ve kol)",
            AppPrefs.NP_DARK_VINYL to "Darknes düzen 2  ·  dönen renkli plak"
        )
        val current = options.indexOfFirst { it.first == AppPrefs.nowPlayingStyle }
        com.play.tube.ui.common.PremiumDialog(this)
            .setTitle("Çalma ekranı düzeni")
            .setSingleChoiceItems(options.map { it.second }.toTypedArray(), current) { dialog, which ->
                AppPrefs.nowPlayingStyle = options[which].first
                dialog.dismiss()
                render()
                Toast.makeText(this, "Çalma ekranı bir sonraki açılışta yeni düzende", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ----- Music genres -----

    /** Add, edit, reorder and delete the genre tiles on the Müzik tab. */
    private fun showMusicGenresSheet() {
        val sheet = BottomSheetDialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(28))
        }
        root.addView(TextView(this).apply {
            text = "Müzik türleri"
            textSize = 18f
            setTextColor(getColor(R.color.on_surface))
            setTypeface(null, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Düzenlemek için türe dokunun. ↑ yukarı taşır, ✕ siler."
            textSize = 12.5f
            setTextColor(getColor(R.color.on_surface_variant))
            setPadding(0, dp(4), 0, dp(2))
        })
        val genres = AppPrefs.musicGenres
        fun reopen() { sheet.dismiss(); render(); showMusicGenresSheet() }
        genres.forEachIndexed { i, (name, query) ->
            root.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(6), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Themes.elevatedColor(this@SettingsPageActivity))
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).also { it.topMargin = dp(8) }
                setOnClickListener { sheet.dismiss(); showMusicGenreDialog(i) }
                addView(LinearLayout(this@SettingsPageActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(this@SettingsPageActivity).apply {
                        text = name; textSize = 15f
                        setTextColor(getColor(R.color.on_surface)); setTypeface(null, Typeface.BOLD)
                    })
                    addView(TextView(this@SettingsPageActivity).apply {
                        text = if (query.isBlank()) "Trend listesi" else "Arama: $query"
                        textSize = 12f; setTextColor(getColor(R.color.on_surface_variant))
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                fun action(label: String, onClick: () -> Unit) = addView(TextView(this@SettingsPageActivity).apply {
                    text = label; textSize = 18f; gravity = Gravity.CENTER
                    setTextColor(getColor(R.color.on_surface_variant))
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    setOnClickListener { onClick() }
                })
                if (i > 0) action("↑") {
                    val l = AppPrefs.musicGenres.toMutableList()
                    val x = l.removeAt(i); l.add(i - 1, x)
                    AppPrefs.musicGenres = l; reopen()
                }
                action("✕") {
                    com.play.tube.ui.common.PremiumDialog(this@SettingsPageActivity)
                        .setTitle("Türü sil")
                        .setMessage("\"$name\" silinsin mi?")
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            AppPrefs.musicGenres = AppPrefs.musicGenres.filterIndexed { j, _ -> j != i }
                            reopen()
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            })
        }
        fun plain(label: String, onClick: () -> Unit) = root.addView(TextView(this).apply {
            text = label; textSize = 15f
            setTextColor(getColor(R.color.on_surface)); setTypeface(null, Typeface.BOLD)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat(); setColor(Themes.elevatedColor(this@SettingsPageActivity))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).also { it.topMargin = dp(10) }
            setOnClickListener { onClick() }
        })
        plain("+  Tür ekle") { sheet.dismiss(); showMusicGenreDialog(-1) }
        plain("Varsayılan türlere dön") {
            AppPrefs.musicGenres = AppPrefs.DEFAULT_MUSIC_GENRES
            Toast.makeText(this, "Varsayılan türler geri yüklendi", Toast.LENGTH_SHORT).show()
            reopen()
        }
        val scroll = android.widget.ScrollView(this).apply { addView(root) }
        sheet.setContentView(scroll)
        sheet.behavior.peekHeight = dp(560)
        sheet.show()
    }

    /** Add (index = -1) or edit a genre: its name and what it searches for. */
    private fun showMusicGenreDialog(index: Int) {
        val current = AppPrefs.musicGenres.getOrNull(index)
        fun field(hintText: String, value: String) = android.widget.EditText(this).apply {
            hint = hintText
            setText(value)
            setSingleLine()
            setTextColor(getColor(R.color.on_surface))
            setHintTextColor(getColor(R.color.on_surface_variant))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val nameField = field("Tür adı (ör. Arabesk)", current?.first.orEmpty())
        val queryField = field("Ne aransın? (ör. arabesk şarkılar)", current?.second.orEmpty())
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
            addView(nameField)
            addView(queryField)
            addView(TextView(this@SettingsPageActivity).apply {
                text = "Arama boş bırakılırsa \"ad + şarkılar\" aranır."
                textSize = 12f; setTextColor(getColor(R.color.on_surface_variant))
                setPadding(dp(4), dp(6), 0, 0)
            })
        }
        com.play.tube.ui.common.PremiumDialog(this)
            .setTitle(if (current == null) "Tür ekle" else "Türü düzenle")
            .setView(box)
            .setPositiveButton(if (current == null) "Ekle" else "Kaydet") { _, _ ->
                val name = nameField.text.toString().trim()
                val wasTrend = current != null && current.second.isBlank()
                val query = queryField.text.toString().trim().ifEmpty {
                    if (wasTrend) "" else name.lowercase() + " şarkılar"
                }
                val list = AppPrefs.musicGenres.toMutableList()
                when {
                    name.isEmpty() -> Toast.makeText(this, "Tür adı boş olamaz", Toast.LENGTH_SHORT).show()
                    list.withIndex().any { it.index != index && it.value.first.equals(name, true) } ->
                        Toast.makeText(this, "Bu tür zaten var", Toast.LENGTH_SHORT).show()
                    else -> {
                        if (current == null) list.add(name to query) else list[index] = name to query
                        AppPrefs.musicGenres = list
                        render()
                    }
                }
                showMusicGenresSheet()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> showMusicGenresSheet() }
            .show()
    }

    // ----- Video -----

    private fun renderVideo(content: LinearLayout) {
        content.addView(sectionLabel("Shorts"))
        content.addView(menuRow("Shorts'u tekrarla", getString(if (AppPrefs.shortsLoop) R.string.on else R.string.off)) {
            AppPrefs.shortsLoop = !AppPrefs.shortsLoop
            render()
        })
        content.addView(sectionLabel(getString(R.string.section_quality)))
        content.addView(
            menuRow(getString(R.string.settings_default_quality_wifi), wifiQualityLabel()) {
                showDefaultQualityPicker(forWifi = true)
            }
        )
        content.addView(
            menuRow(getString(R.string.settings_default_quality_data), dataQualityLabel()) {
                showDefaultQualityPicker(forWifi = false)
            }
        )
        content.addView(sectionLabel(getString(R.string.section_sound)))
        content.addView(
            menuRow(getString(R.string.settings_audio_lang), audioLangLabel()) {
                showAudioLangPicker()
            }
        )
        content.addView(
            TextView(this).apply {
                text = getString(R.string.audio_lang_note)
                textSize = 12.5f
                setTextColor(getColor(R.color.on_surface_variant))
                setPadding(dp(6), dp(8), dp(6), dp(2))
            }
        )
        content.addView(sectionLabel(getString(R.string.section_playback)))
        content.addView(
            menuRow(
                getString(R.string.settings_smart_streaming),
                if (AppPrefs.smartStreaming) getString(R.string.on) else getString(R.string.off)
            ) {
                AppPrefs.smartStreaming = !AppPrefs.smartStreaming
                render()
            }
        )
        content.addView(
            menuRow(
                getString(R.string.settings_autoplay_next_video),
                if (AppPrefs.videoAutoplayNext) getString(R.string.on) else getString(R.string.off)
            ) {
                AppPrefs.videoAutoplayNext = !AppPrefs.videoAutoplayNext
                render()
            }
        )
        content.addView(
            menuRow(
                getString(R.string.settings_sponsorblock),
                if (AppPrefs.sponsorBlock) getString(R.string.on) else getString(R.string.off)
            ) {
                AppPrefs.sponsorBlock = !AppPrefs.sponsorBlock
                render()
            }
        )
        content.addView(
            menuRow(
                getString(R.string.settings_sponsorblock_intro),
                if (AppPrefs.sponsorBlockIntro) getString(R.string.on) else getString(R.string.off)
            ) {
                AppPrefs.sponsorBlockIntro = !AppPrefs.sponsorBlockIntro
                render()
            }
        )
    }

    // ----- Music -----

    private fun renderMusic(content: LinearLayout) {
        content.addView(sectionLabel("Çalma ekranı"))
        content.addView(menuRow("Çalma ekranı düzeni", nowPlayingStyleLabel()) { showNowPlayingStylePicker() })
        if (AppPrefs.nowPlayingStyle == AppPrefs.NP_DARK_VINYL) {
            content.addView(menuRow("Plak rengi", com.play.tube.ui.music.VinylColors.label()) {
                com.play.tube.ui.music.VinylColors.pick(this) { render() }
            })
        }
        content.addView(sectionLabel("Türler"))
        content.addView(
            menuRow("Müzik türleri", "${AppPrefs.musicGenres.size} tür") { showMusicGenresSheet() }
        )
        content.addView(sectionLabel(getString(R.string.section_sound)))
        content.addView(
            menuRow(getString(R.string.settings_audio_quality), audioQualityLabel()) {
                showAudioQualityPicker()
            }
        )
        content.addView(sectionLabel(getString(R.string.section_playback)))
        content.addView(
            menuRow(
                getString(R.string.settings_autoplay_next_song),
                if (AppPrefs.musicAutoplayNext) getString(R.string.on) else getString(R.string.off)
            ) {
                AppPrefs.musicAutoplayNext = !AppPrefs.musicAutoplayNext
                PlaybackCenter.applyMusicAutoplay()
                render()
            }
        )
    }

    // ----- Pickers (theme / accent / quality) -----

    private fun themeLabel(): String = when (AppPrefs.theme) {
        AppPrefs.THEME_LIGHT -> getString(R.string.theme_light)
        AppPrefs.THEME_PITCH_BLACK -> getString(R.string.theme_pitch_black)
        AppPrefs.THEME_AUTO -> getString(R.string.theme_auto)
        else -> getString(R.string.theme_dark)
    }

    private fun showThemePicker() {
        val options = listOf(
            AppPrefs.THEME_AUTO to getString(R.string.theme_auto),
            AppPrefs.THEME_DARK to getString(R.string.theme_dark),
            AppPrefs.THEME_LIGHT to getString(R.string.theme_light),
            AppPrefs.THEME_PITCH_BLACK to getString(R.string.theme_pitch_black)
        )
        val current = options.indexOfFirst { it.first == AppPrefs.theme }
        com.play.tube.ui.common.PremiumDialog(this)
            .setTitle(R.string.settings_theme)
            .setSingleChoiceItems(options.map { it.second }.toTypedArray(), current) { dialog, which ->
                Themes.setTheme(options[which].first, this)
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun accentLabel(): String = when (AppPrefs.accent) {
        "blue" -> getString(R.string.accent_blue)
        "purple" -> getString(R.string.accent_purple)
        "green" -> getString(R.string.accent_green)
        "orange" -> getString(R.string.accent_orange)
        "pink" -> getString(R.string.accent_pink)
        "teal" -> getString(R.string.accent_teal)
        else -> getString(R.string.accent_red)
    }

    private fun showAccentPicker() {
        val accents = listOf(
            "red" to getString(R.string.accent_red),
            "blue" to getString(R.string.accent_blue),
            "purple" to getString(R.string.accent_purple),
            "green" to getString(R.string.accent_green),
            "orange" to getString(R.string.accent_orange),
            "pink" to getString(R.string.accent_pink),
            "teal" to getString(R.string.accent_teal)
        )
        val current = accents.indexOfFirst { it.first == AppPrefs.accent }
        com.play.tube.ui.common.PremiumDialog(this)
            .setTitle(R.string.settings_accent)
            .setSingleChoiceItems(accents.map { it.second }.toTypedArray(), current) { dialog, which ->
                Themes.setAccent(accents[which].first, this)
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun qualityValueLabel(height: Int): String =
        if (height == 0) {
            getString(R.string.quality_auto_short)
        } else {
            "${height}p"
        }

    private fun wifiQualityLabel(): String = qualityValueLabel(AppPrefs.defaultVideoHeightWifi)

    private fun dataQualityLabel(): String = qualityValueLabel(AppPrefs.defaultVideoHeightData)

    /** @param forWifi true = the Wi-Fi default, false = the mobile-data default. */
    private fun showDefaultQualityPicker(forWifi: Boolean) {
        val choices = listOf(0, 2160, 1440, 1080, 720, 480, 360)
        val labels = choices.map {
            if (it == 0) getString(R.string.quality_auto) else "${it}p"
        }.toTypedArray()
        val currentHeight = if (forWifi) AppPrefs.defaultVideoHeightWifi else AppPrefs.defaultVideoHeightData
        val current = choices.indexOfFirst { it == currentHeight }
        com.play.tube.ui.common.PremiumDialog(this)
            .setTitle(
                if (forWifi) R.string.settings_default_quality_wifi
                else R.string.settings_default_quality_data
            )
            .setSingleChoiceItems(labels, if (current >= 0) current else 0) { dialog, which ->
                if (forWifi) {
                    AppPrefs.defaultVideoHeightWifi = choices[which]
                } else {
                    AppPrefs.defaultVideoHeightData = choices[which]
                }
                dialog.dismiss()
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun audioQualityLabel(): String = when (AppPrefs.musicAudioQuality) {
        AppPrefs.AUDIO_QUALITY_MEDIUM -> getString(R.string.quality_medium)
        AppPrefs.AUDIO_QUALITY_LOW -> getString(R.string.quality_low)
        else -> getString(R.string.quality_high)
    }

    private fun showAudioQualityPicker() {
        val options = listOf(
            AppPrefs.AUDIO_QUALITY_HIGH to getString(R.string.quality_high),
            AppPrefs.AUDIO_QUALITY_MEDIUM to getString(R.string.quality_medium),
            AppPrefs.AUDIO_QUALITY_LOW to getString(R.string.quality_low)
        )
        val current = options.indexOfFirst { it.first == AppPrefs.musicAudioQuality }
        com.play.tube.ui.common.PremiumDialog(this)
            .setTitle(R.string.settings_audio_quality)
            .setSingleChoiceItems(options.map { it.second }.toTypedArray(), current) { dialog, which ->
                AppPrefs.musicAudioQuality = options[which].first
                dialog.dismiss()
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ----- Row builder -----

    /** Small caps section heading above a group of rows. */
    private fun sectionLabel(text: String): TextView = TextView(this).apply {
        this.text = text.uppercase()
        textSize = 12f
        letterSpacing = 0.12f
        setTypeface(null, Typeface.BOLD)
        setTextColor(getColor(R.color.on_surface_variant))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(22); it.marginStart = dp(8); it.bottomMargin = dp(0) }
    }

    private fun iconFor(label: String): Int {
        val map = mapOf(
            getString(R.string.settings_theme) to R.drawable.ic_ln_palette,
            getString(R.string.settings_accent) to R.drawable.ic_ln_palette,
            getString(R.string.settings_animations) to R.drawable.ic_ln_animation,
            getString(R.string.settings_wifi_only_downloads) to R.drawable.ic_ln_wifi,
            getString(R.string.settings_crash_logs) to R.drawable.ic_ln_bug,
            getString(R.string.settings_diagnostics) to R.drawable.ic_ln_pulse,
            getString(R.string.menu_clear_data) to R.drawable.ic_ln_trash,
            getString(R.string.about_row_title) to R.drawable.ic_ln_info,
            getString(R.string.settings_movie_categories) to R.drawable.ic_ln_grid,
            "Müzik türleri" to R.drawable.ic_ln_music,
            "Çalma ekranı düzeni" to R.drawable.ic_ln_palette,
            "Plak rengi" to R.drawable.ic_ln_palette,
            "Shorts'u tekrarla" to R.drawable.ic_ln_shorts,
            getString(R.string.settings_audio_lang) to R.drawable.ic_ln_dub,
            getString(R.string.settings_default_quality_wifi) to R.drawable.ic_ln_quality,
            getString(R.string.settings_default_quality_data) to R.drawable.ic_ln_quality,
            getString(R.string.settings_smart_streaming) to R.drawable.ic_ln_speed,
            getString(R.string.settings_autoplay_next_video) to R.drawable.ic_ln_play,
            getString(R.string.settings_audio_quality) to R.drawable.ic_ln_audio,
            getString(R.string.settings_autoplay_next_song) to R.drawable.ic_ln_skip,
            tabLabel(AppPrefs.TAB_MUSIC) to R.drawable.ic_ln_music,
            tabLabel(AppPrefs.TAB_MOVIES) to R.drawable.ic_ln_film,
            tabLabel(AppPrefs.TAB_SHORTS) to R.drawable.ic_ln_shorts,
            tabLabel(AppPrefs.TAB_SUBS) to R.drawable.ic_ln_subs,
            tabLabel(AppPrefs.TAB_DOWNLOADS) to R.drawable.ic_ln_download
        )
        return map[label] ?: R.drawable.ic_ln_settings
    }

    /**
     * Premium settings row: accent icon tile, title, value (or a switch for
     * on/off options) and a chevron, inside a soft rounded card with ripple.
     */
    private fun menuRow(mainLabel: String, valueLabel: String, onClick: () -> Unit): LinearLayout {
        val onText = getString(R.string.on)
        val offText = getString(R.string.off)
        val isToggle = valueLabel == onText || valueLabel == offText
        val accent = Themes.accentColor(this)
        val ctx = this
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(13), dp(14), dp(13))
            isClickable = true
            isFocusable = true
            tag = ROW_TAG
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x22808080),
                null, android.graphics.drawable.ColorDrawable(0xFFFFFFFF.toInt())
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).also { it.topMargin = dp(8) }
            setOnClickListener {
                com.play.tube.util.Haptics.soft(it)
                onClick()
            }

            addView(
                android.widget.FrameLayout(ctx).apply {
                    setBackgroundResource(R.drawable.bg_icon_box)
                    addView(
                        android.widget.ImageView(ctx).apply {
                            setImageResource(iconFor(mainLabel))
                            setColorFilter(getColor(R.color.on_surface))
                        },
                        android.widget.FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
                    )
                },
                LinearLayout.LayoutParams(dp(36), dp(36)).also { it.marginEnd = dp(16) }
            )

            addView(
                LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(ctx).apply {
                        text = mainLabel
                        textSize = 15f
                        setTextColor(getColor(R.color.on_surface))
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    })
                    if (!isToggle && valueLabel.isNotBlank()) {
                        addView(TextView(ctx).apply {
                            text = valueLabel
                            textSize = 13f
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setTextColor(getColor(R.color.on_surface_variant))
                            setPadding(0, dp(2), 0, 0)
                        })
                    }
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )

            if (isToggle) {
                addView(
                    androidx.appcompat.widget.SwitchCompat(ctx).apply {
                        isChecked = valueLabel == onText
                        isClickable = false
                        isFocusable = false
                        thumbTintList = android.content.res.ColorStateList(
                            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                            intArrayOf(accent, 0xFF9AA0A6.toInt())
                        )
                        trackTintList = android.content.res.ColorStateList(
                            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                            intArrayOf((accent and 0x00FFFFFF) or 0x66000000, 0x33808080)
                        )
                    }
                )
            } else {
                addView(
                    android.widget.ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_ln_chevron)
                        setColorFilter(getColor(R.color.on_surface_variant))
                        alpha = 0.6f
                    },
                    LinearLayout.LayoutParams(dp(16), dp(16))
                )
            }
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics
    ).toInt()

    companion object {
        const val TYPE_GENERAL = 0
        const val TYPE_VIDEO = 1
        const val TYPE_MUSIC = 2
        private const val EXTRA_TYPE = "extra_type"
        private const val ROW_TAG = "settings_row"

        fun start(context: Context, type: Int) {
            val intent = Intent(context, SettingsPageActivity::class.java).apply {
                putExtra(EXTRA_TYPE, type)
            }
            context.startActivity(intent)
        }
    }
}
