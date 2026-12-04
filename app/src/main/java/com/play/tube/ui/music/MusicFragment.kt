package com.play.tube.ui.music

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import coil.load
import com.play.tube.R
import com.play.tube.data.YtRepository
import com.play.tube.databinding.FragmentMusicBinding
import com.play.tube.playback.PlaybackCenter
import com.play.tube.ui.common.SkeletonPulse
import com.play.tube.ui.common.toQueueEntry
import com.play.tube.ui.common.toUiModel
import com.play.tube.ui.common.VideoUiModel
import com.play.tube.ui.search.SearchActivity
import com.play.tube.util.AppPrefs
import com.play.tube.util.Formatters
import com.play.tube.util.Net
import com.play.tube.util.Thumbs
import kotlinx.coroutines.launch

private data class Genre(val label: String, val query: String?, val top: Int, val bottom: Int, val mark: Int = Color.WHITE, val subtitle: String = "")

/**
 * Modern music home: time-of-day greeting, search field, quick access tiles
 * (favorites / downloads), a trending shelf of rounded art cards, colorful
 * genre tiles and a popular-songs list. Tapping a song opens the Now Playing
 * screen and starts a radio of related tracks (its queue is one tap away).
 */
class MusicFragment : Fragment() {

    private var _binding: FragmentMusicBinding? = null
    private val binding get() = _binding!!

    private var loadJob: kotlinx.coroutines.Job? = null

    /** Pulse animators of the currently shown skeleton placeholders. */
    private var skeletonPulse: SkeletonPulse? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMusicBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.greeting.setText(greetingRes())

        binding.searchButton.setOnClickListener {
            startActivity(SearchActivity.intent(requireContext(), music = true))
        }
        binding.favoritesButton.setOnClickListener {
            MusicListActivity.start(requireContext(), favourites = true)
        }
        binding.downloadsButton.setOnClickListener {
            MusicListActivity.start(requireContext(), favourites = false)
        }

        buildGenreTiles()
        load()
    }

    override fun onResume() {
        super.onResume()
        refreshGenresIfChanged()
        if (binding.shelfRow.childCount == 0) {
            load()
        }
    }

    private fun greetingRes(): Int {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..11 -> R.string.greeting_morning
            in 12..16 -> R.string.greeting_afternoon
            in 17..21 -> R.string.greeting_evening
            else -> R.string.greeting_night
        }
    }

    private fun playSong(model: VideoUiModel, radio: Boolean) {
        PlaybackCenter.playMusic(model.toQueueEntry(isMusic = true), radio = radio)
        NowPlayingActivity.start(requireContext())
    }

    private fun load() {
        loadJob?.cancel()
        // Same as HomeFragment: work on a captured binding reference so a
        // theme-change relaunch (view destroyed mid-coroutine) cannot NPE.
        val b = _binding ?: return
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            b.errorView.isVisible = false
            // Skeleton placeholders instead of a spinner: the trending shelf
            // and the popular list keep their shape while data loads.
            showMusicSkeleton(b)
            try {
                if (!Net.isOnline(requireContext())) return@launch // offline: keep the skeleton
                val result = YtRepository.musicTrending(AppPrefs.countryOrDefault)
                val models = result.items.map { it.toUiModel() }
                clearMusicSkeleton(b)
                bindTrending(b, models)
                if (models.isEmpty()) {
                    b.errorText.text = getString(R.string.error_no_songs)
                    b.errorView.isVisible = true
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // A newer load() cancelled this one: not an error.
                throw e
            } catch (e: Exception) {
                clearMusicSkeleton(b)
                b.errorText.text = Formatters.friendlyException(e)
                b.errorView.isVisible = true
            }
        }
    }

    /** Connection is back: replace the offline skeleton with real content. */
    fun onBackOnline() {
        if (_binding != null && skeletonPulse != null) load()
    }

    /** Fills the shelf + popular list with pulsing placeholder cards. */
    private fun showMusicSkeleton(b: FragmentMusicBinding) {
        clearMusicSkeleton(b)
        b.shelfTitle.isVisible = true
        b.shelfScroller.isVisible = true
        b.popularTitle.isVisible = true
        val pulse = SkeletonPulse()
        skeletonPulse = pulse
        repeat(8) { i ->
            val card = layoutInflater.inflate(R.layout.item_skeleton_music_card, b.shelfRow, false)
            b.shelfRow.addView(card)
            pulse.attach(card, i)
        }
        repeat(6) { i ->
            val row = layoutInflater.inflate(R.layout.item_skeleton_row, b.popularList, false)
            b.popularList.addView(row)
            pulse.attach(row, i)
        }
    }

    /** Stops the placeholder pulse; real binders clear the views themselves. */
    private fun clearMusicSkeleton(b: FragmentMusicBinding) {
        skeletonPulse?.cancel()
        skeletonPulse = null
        b.shelfRow.removeAllViews()
        b.popularList.removeAllViews()
    }

    private fun bindTrending(b: FragmentMusicBinding, models: List<VideoUiModel>) {
        // --- Trending shelf (square art cards) ---
        b.shelfTitle.isVisible = models.isNotEmpty()
        b.shelfScroller.isVisible = models.isNotEmpty()
        b.shelfRow.removeAllViews()
        models.take(12).forEach { model ->
            val card = layoutInflater.inflate(R.layout.item_music_card, b.shelfRow, false)
            Thumbs.load(card.findViewById(R.id.art), model.thumbnailUrl)
            card.findViewById<TextView>(R.id.title).text = model.title
            card.findViewById<TextView>(R.id.subtitle).text = model.uploader
            card.setOnClickListener { playSong(model, radio = true) }
            b.shelfRow.addView(card)
        }

        // --- Popular list ---
        b.popularTitle.isVisible = models.isNotEmpty()
        b.popularList.removeAllViews()
        models.drop(12).take(15).forEach { model ->
            val row = layoutInflater.inflate(R.layout.item_music_row, b.popularList, false)
            Thumbs.load(row.findViewById(R.id.art), model.thumbnailUrl)
            row.findViewById<TextView>(R.id.title).text = model.title
            row.findViewById<TextView>(R.id.subtitle).text = model.uploader
            row.findViewById<TextView>(R.id.duration).text = model.durationLabel
            row.setOnClickListener { playSong(model, radio = true) }
            b.popularList.addView(row)
        }
    }

    private var genresShown: List<Pair<String, String>>? = null

    private fun refreshGenresIfChanged() {
        if (_binding == null) return
        val now = com.play.tube.util.AppPrefs.musicGenres
        if (genresShown != null && genresShown != now) buildGenreTiles()
    }

    private fun buildGenreTiles() {
        genresShown = com.play.tube.util.AppPrefs.musicGenres
        val grid = binding.genreGrid
        grid.removeAllViews()
        binding.genreCount.text = "${GENRES.size} TÜR"
        val margin = dp(13)
        GENRES.forEach { genre ->
            val ctx = requireContext()
            val tile = FrameLayout(ctx).apply {
                minimumHeight = dp(112)
                val r = dp(23).toFloat()
                // Gradient body, a light sheen from the top-left, hairline white edge.
                background = android.graphics.drawable.LayerDrawable(arrayOf(
                    GradientDrawable().apply {
                        orientation = GradientDrawable.Orientation.TL_BR
                        cornerRadius = r
                        colors = intArrayOf(genre.top, genre.bottom)
                    },
                    GradientDrawable().apply {
                        orientation = GradientDrawable.Orientation.TL_BR
                        cornerRadius = r
                        colors = intArrayOf(0x22FFFFFF, 0x00FFFFFF, 0x13000000)
                    },
                    GradientDrawable().apply {
                        cornerRadius = r
                        setColor(Color.TRANSPARENT)
                        setStroke(dp(1), 0x2EFFFFFF)
                    }
                ))
                elevation = dp(6).toFloat()
                // The clef glyph is taller than its text box: don't cut it at the
                // box edge, only at the card's rounded outline.
                clipChildren = false
                clipToPadding = false
                clipToOutline = true
                outlineProvider = ViewOutlineProvider.BACKGROUND
                isClickable = true
                isFocusable = true
                foreground = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x33FFFFFF), null,
                    GradientDrawable().apply { cornerRadius = r; setColor(Color.WHITE) })

                // Glowing treble clef in the corner (music note if the font lacks it).
                val clef = "\uD834\uDD1E"
                val hasClef = android.graphics.Paint().hasGlyph(clef)
                addView(
                    TextView(ctx).apply {
                        text = if (hasClef) clef else "♫"
                        textSize = if (hasClef) 66f else 60f
                        includeFontPadding = true
                        setPadding(0, dp(16), 0, dp(16))
                        setTextColor(genre.mark)
                        alpha = 0.48f
                        rotation = -5f
                        setShadowLayer(dp(8).toFloat(), 0f, dp(1).toFloat(), genre.mark)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.END or Gravity.CENTER_VERTICAL
                    ).apply { marginEnd = dp(10) }
                )
                addView(
                    LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(TextView(ctx).apply {
                            text = genre.label
                            textSize = 18f
                            letterSpacing = -0.015f
                            setTextColor(Color.WHITE)
                            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                        })
                        addView(TextView(ctx).apply {
                            text = genre.subtitle.uppercase(java.util.Locale("tr"))
                            textSize = 10f
                            letterSpacing = 0.14f
                            setTextColor(0xA8FFFFFF.toInt())
                            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                            setPadding(0, dp(7), dp(40), 0)
                        })
                    },
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.START or Gravity.TOP
                    ).apply { setMargins(dp(17), dp(19), dp(14), dp(14)) }
                )
                setOnClickListener {
                    if (genre.query == null) {
                        // Trending chip: scroll back to the top shelf.
                        binding.root.smoothScrollTo(0, 0)
                        load()
                    } else {
                        startActivity(
                            SearchActivity.intent(requireContext(), music = true, prefill = genre.query)
                        )
                    }
                }
            }
            val params = GridLayout.LayoutParams().apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                topMargin = margin / 2
                bottomMargin = margin / 2
                marginStart = margin / 2
                marginEnd = margin / 2
            }
            grid.addView(tile, params)
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics
    ).toInt()

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        /** Music Glass palette: top colour, bottom colour, glowing clef colour. */
        private val GENRE_COLORS = listOf(
            Triple(0xFF22C875, 0xFF087B4A, 0xFFA9FFCF), Triple(0xFFEC4D91, 0xFFA80D59, 0xFFFFD0E5),
            Triple(0xFF8954DF, 0xFF4523A1, 0xFFDFC7FF), Triple(0xFFFF9B17, 0xFFED4C0C, 0xFFFFE0A8),
            Triple(0xFF5AB96C, 0xFF16733B, 0xFFD4FFD9), Triple(0xFFF0444B, 0xFFA80E20, 0xFFFFC6CB),
            Triple(0xFF19C2D0, 0xFF087B91, 0xFFC6FBFF), Triple(0xFF8A6B60, 0xFF49342F, 0xFFF1D9D0),
            Triple(0xFFC044CF, 0xFF67128D, 0xFFF3C5FF), Triple(0xFF3798ED, 0xFF1454AE, 0xFFC5E6FF),
            Triple(0xFFFFB900, 0xFFF07B00, 0xFFFFF0B5), Triple(0xFF22B5A0, 0xFF087466, 0xFFBFFFF2)
        )

        private val SUBTITLES = mapOf(
            "trend" to "Popüler seçimler", "türkçe pop" to "En sevilenler", "pop" to "Pop müzik",
            "rap" to "Ritmi yakala", "rock" to "Güçlü sound", "arabesk" to "Arabesk seçkisi",
            "halk müziği" to "Geleneksel ezgiler", "slow" to "Sakin melodiler",
            "elektronik" to "Elektronik ritimler", "lofi" to "Odaklan ve dinle",
            "klasik" to "Zamansız eserler", "enstrümantal" to "Sözsüz müzik", "arabesk rap" to "Yeni nesil sound"
        )

        /** Genres from Settings (editable), each with a color from the palette. */
        private val GENRES: List<Genre>
            get() = com.play.tube.util.AppPrefs.musicGenres.mapIndexed { i, (name, query) ->
                val (top, bottom, mark) = GENRE_COLORS[i % GENRE_COLORS.size]
                Genre(name, query.ifBlank { null }, top.toInt(), bottom.toInt(), mark.toInt(),
                    SUBTITLES[name.lowercase(java.util.Locale("tr"))] ?: "Müzik seçkisi")
            }
    }
}
