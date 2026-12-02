package com.play.tube.ui.browse

import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.play.tube.R
import com.play.tube.data.YtRepository
import com.play.tube.databinding.FragmentBrowseBinding
import com.play.tube.ui.common.SkeletonAdapter
import com.play.tube.ui.common.VideoAdapter
import com.play.tube.ui.common.VideoUiModel
import com.play.tube.ui.common.showSkeleton
import com.play.tube.ui.common.toUiModel
import com.play.tube.ui.player.PlayerActivity
import com.play.tube.ui.search.SearchActivity
import com.play.tube.util.AppPrefs
import com.play.tube.util.Formatters
import com.play.tube.util.Haptics
import com.play.tube.util.Layouts
import com.play.tube.util.Net
import com.play.tube.util.Themes
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * One screen for two bottom-menu tabs:
 *  - MODE_MOVIES: full-length movies, browsed by category chips. The chip list
 *    comes from Settings (add / remove categories) and the search adds
 *    "türkçe dublaj" while the Turkish dub preference is on.
 *  - MODE_SHORTS: short vertical-style clips (a plain list that opens the normal player).
 */
class BrowseFragment : Fragment() {

    private var _binding: FragmentBrowseBinding? = null
    private val binding get() = _binding!!

    private val mode: Int get() = requireArguments().getInt(ARG_MODE, MODE_MOVIES)

    private lateinit var adapter: VideoAdapter

    /** Selected chip topic; null = the "Tümü" chip. */
    private var topic: String? = null

    private var loadJob: Job? = null
    @Volatile private var generation = 0L
    private var nextPage: Page? = null
    private var shortsSource: com.play.tube.ui.shorts.ShortsSource? = null
    private var loadingMore = false
    private val items = LinkedHashMap<String, VideoUiModel>()

    /** Signature of what the current list was built from (chips + dub setting). */
    private var builtFor: String? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentBrowseBinding.inflate(inflater, container, false)
        return binding.root
    }

    private var shortsAdapter: com.play.tube.ui.shorts.ShortsGridAdapter? = null

    private fun listAdapter(): RecyclerView.Adapter<*> =
        if (mode == MODE_SHORTS) shortsAdapter ?: adapter else adapter

    private fun submit(list: List<VideoUiModel>) {
        if (mode == MODE_SHORTS) shortsAdapter?.submitList(list) else adapter.submitList(list)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val b = binding

        b.browseTitle.setText(if (mode == MODE_MOVIES) R.string.tab_movies else R.string.tab_shorts)

        adapter = VideoAdapter(onClick = { model ->
            if (mode == MODE_SHORTS) {
                val list = items.values.toList()
                com.play.tube.ui.shorts.ShortsActivity.start(
                    requireContext(), list, list.indexOfFirst { it.url == model.url }.coerceAtLeast(0),
                    shortsSource
                )
            } else PlayerActivity.start(requireContext(), model)
        })
        shortsAdapter = com.play.tube.ui.shorts.ShortsGridAdapter { model ->
            val list = items.values.toList()
            com.play.tube.ui.shorts.ShortsActivity.start(
                requireContext(), list, list.indexOfFirst { it.url == model.url }.coerceAtLeast(0), shortsSource
            )
        }
        val span = if (mode == MODE_SHORTS) Layouts.videoSpan(requireContext()) * 2 else Layouts.videoSpan(requireContext())
        val layoutManager = GridLayoutManager(requireContext(), span)
        b.list.layoutManager = layoutManager
        b.list.adapter = listAdapter()
        com.play.tube.util.HeaderHider(b.list, b.browseHeader)

        b.list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0) return
                val last = layoutManager.findLastVisibleItemPosition()
                if (last >= (b.list.adapter?.itemCount ?: 0) - 4) loadMore()
            }
        })

        b.swipe.setOnRefreshListener { reload() }
        b.swipe.setColorSchemeColors(Themes.accentColor(requireContext()))
        b.swipe.setProgressBackgroundColorSchemeColor(Themes.elevatedColor(requireContext()))
        b.retryButton.setOnClickListener { reload() }
        b.searchButton.setOnClickListener {
            startActivity(
                SearchActivity.intent(
                    requireContext(), music = false,
                    prefill = if (mode == MODE_SHORTS) "#shorts" else null
                )
            )
        }
        bindChips()
    }

    override fun onResume() {
        super.onResume()
        refreshIfSettingsChanged()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) refreshIfSettingsChanged()
    }

    /** (label, topic) pairs shown as chips. */
    private fun chips(): List<Pair<String, String?>> {
        val all = getString(R.string.cat_all) to (null as String?)
        return if (mode == MODE_MOVIES) {
            listOf(all) + AppPrefs.movieCategories.map { it to it }
        } else {
            listOf(
                all,
                getString(R.string.shorts_cat_funny) to "komik",
                getString(R.string.shorts_cat_music) to "müzik",
                getString(R.string.shorts_cat_gaming) to "oyun",
                getString(R.string.shorts_cat_sports) to "spor",
                getString(R.string.shorts_cat_food) to "yemek"
            )
        }
    }

    private fun signature(): String =
        mode.toString() + "|" + chips().joinToString(",") { it.first } + "|" + AppPrefs.audioLang

    /** Reload when categories or the dub preference changed in Settings; first show loads too. */
    private fun refreshIfSettingsChanged() {
        if (_binding == null) return
        val sig = signature()
        if (sig != builtFor) {
            if (chips().none { it.second == topic }) topic = null
            bindChips()
            reload()
        }
    }

    private fun bindChips() {
        val b = _binding ?: return
        val ctx = requireContext()
        val d = resources.displayMetrics.density
        b.categoryRow.removeAllViews()
        chips().forEach { (label, chipTopic) ->
            val selected = chipTopic == topic
            val chip = TextView(ctx).apply {
                text = label
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_chip)
                isSelected = selected
                setTextColor(
                    ContextCompat.getColor(ctx, if (selected) R.color.white else R.color.on_surface)
                )
                setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
                setOnClickListener {
                    if (chipTopic == topic) return@setOnClickListener
                    Haptics.soft(it)
                    topic = chipTopic
                    bindChips()
                    b.list.scrollToPosition(0)
                    reload()
                }
            }
            b.categoryRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).also { it.marginEnd = (8 * d).toInt() }
            )
        }
    }

    private fun buildQuery(): String {
        return if (mode == MODE_MOVIES) {
            val dub = if (AppPrefs.preferTurkishDub) " türkçe dublaj" else ""
            val t = topic
            if (t == null) "full film$dub izle" else "$t filmleri$dub full izle"
        } else {
            val t = topic
            if (t == null) "#shorts" else "#shorts $t"
        }
    }

    /** Keeps only real movies (>= 40 min) or real shorts (<= 75 s). */
    private fun keep(item: StreamInfoItem): Boolean =
        if (mode == MODE_MOVIES) !item.isShortFormContent && item.duration >= MIN_MOVIE_SEC
        // YouTube reports no length for Shorts in search, so rely on the short-form flag.
        else item.isShortFormContent || item.duration <= MAX_SHORT_SEC

    private fun reload() {
        val b = _binding ?: return
        val ctx = requireContext()
        val gen = ++generation
        loadJob?.cancel()
        builtFor = signature()
        nextPage = null
        loadingMore = false
        items.clear()
        submit(emptyList())
        b.errorView.isVisible = false
        if (!Net.isOnline(ctx)) {
            b.swipe.isRefreshing = false
            showSkeleton(b.list, SkeletonAdapter.STYLE_VIDEO, count = 10)
            builtFor = null // load again once we are back online / shown again
            return
        }
        showSkeleton(b.list, SkeletonAdapter.STYLE_VIDEO, count = 10)
        val query = buildQuery()
        val src = if (mode == MODE_SHORTS) com.play.tube.ui.shorts.ShortsSource.forTopic(topic) else null
        shortsSource = src
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                if (src != null) {
                    // Show the first results quickly; the rest fills in while scrolling.
                    src.next(minItems = 6, maxRounds = 2).map { it.toUiModel() }.forEach { items.putIfAbsent(it.url, it) }
                    if (_binding !== b || gen != generation) return@launch
                    b.list.adapter = listAdapter()
                    submit(items.values.toList())
                    if (items.isEmpty()) {
                        b.errorText.text = getString(R.string.shorts_empty)
                        b.errorView.isVisible = true
                    } else b.list.post { loadMore() }
                    return@launch
                }
                // Movie searches drop most results, so keep paging a few times until
                // there is something to show.
                var page: Page? = null
                var rounds = 0
                do {
                    val r = YtRepository.searchVideos(query, page)
                    if (_binding !== b || gen != generation) return@launch
                    page = r.nextPage
                    r.items.filter { keep(it) }.map { it.toUiModel() }.forEach { items.putIfAbsent(it.url, it) }
                    rounds++
                } while (items.size < MIN_FIRST_SCREEN && page != null && rounds < 4)
                nextPage = page
                b.list.adapter = listAdapter()
                submit(items.values.toList())
                if (items.isEmpty()) {
                    b.errorText.text = getString(
                        if (mode == MODE_MOVIES) R.string.error_no_movies else R.string.shorts_empty
                    )
                    b.errorView.isVisible = true
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_binding !== b || gen != generation) return@launch
                b.list.adapter = listAdapter()
                b.errorText.text = Formatters.friendlyException(e)
                b.errorView.isVisible = true
                builtFor = null // retry automatically next time the tab is shown
            } finally {
                if (_binding === b && gen == generation) b.swipe.isRefreshing = false
            }
        }
    }

    private fun loadMore() {
        val b = _binding ?: return
        shortsSource?.let { src ->
            if (loadingMore || src.exhausted) return
            loadingMore = true
            val gen = generation
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val add = src.next()
                    if (_binding !== b || gen != generation) return@launch
                    add.map { it.toUiModel() }.forEach { items.putIfAbsent(it.url, it) }
                    submit(items.values.toList())
                } finally {
                    if (gen == generation) loadingMore = false
                }
                // Keep filling until the screen has a comfortable amount to scroll.
                if (_binding === b && gen == generation && items.size < 30 && !src.exhausted) b.list.post { loadMore() }
            }
            return
        }
        val page = nextPage ?: return
        if (loadingMore) return
        loadingMore = true
        val gen = generation
        val query = buildQuery()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val r = YtRepository.searchVideos(query, page)
                if (_binding !== b || gen != generation) return@launch
                nextPage = r.nextPage
                r.items.filter { keep(it) }.map { it.toUiModel() }.forEach { items.putIfAbsent(it.url, it) }
                submit(items.values.toList())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Ignore: scrolling again retries.
            } finally {
                if (gen == generation) loadingMore = false
            }
        }
    }

    /** Connection is back: fill an empty list. */
    fun onBackOnline() {
        if (_binding != null && items.isEmpty()) reload()
    }

    fun scrollToTop() {
        _binding?.list?.smoothScrollToPosition(0)
    }

    override fun onDestroyView() {
        generation++
        loadJob?.cancel()
        builtFor = null
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val MODE_MOVIES = 0
        const val MODE_SHORTS = 1
        private const val ARG_MODE = "mode"
        private const val MIN_MOVIE_SEC = 40 * 60L
        private const val MAX_SHORT_SEC = 180L
        private const val MIN_FIRST_SCREEN = 6

        fun newInstance(mode: Int) = BrowseFragment().apply {
            arguments = bundleOf(ARG_MODE to mode)
        }
    }
}
