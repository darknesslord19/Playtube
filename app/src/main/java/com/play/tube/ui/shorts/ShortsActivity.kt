package com.play.tube.ui.shorts

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.play.tube.R
import com.play.tube.data.YtRepository
import com.play.tube.playback.PlaybackCenter
import com.play.tube.playback.StreamCatalog
import com.play.tube.ui.common.VideoUiModel
import com.play.tube.ui.common.toUiModel
import com.play.tube.util.Formatters
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page

/** Hand-over of the list the Shorts tab was showing. */
object ShortsFeed {
    var items: List<VideoUiModel> = emptyList()
    var query: String = "#shorts"
    var nextPage: Page? = null
}

/** Full-screen vertical Shorts feed: swipe up/down for the next video, tap to pause. */
class ShortsActivity : AppCompatActivity() {

    private lateinit var list: RecyclerView
    private lateinit var adapter: ShortsAdapter
    private lateinit var player: ExoPlayer
    private val items = ArrayList<VideoUiModel>()
    private var current = -1
    private var loadJob: Job? = null
    private var moreJob: Job? = null
    private var nextPage: Page? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_shorts)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        items.addAll(ShortsFeed.items)
        nextPage = ShortsFeed.nextPage

        player = ExoPlayer.Builder(this).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
        }
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                currentHolder()?.loading?.isVisible = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) currentHolder()?.thumb?.isVisible = false
            }

            override fun onPlayerError(error: PlaybackException) {
                currentHolder()?.let {
                    it.loading.isVisible = false
                    it.error.text = "Video oynatılamadı. Sonrakine geçmek için kaydırın."
                    it.error.isVisible = true
                }
            }
        })

        list = findViewById(R.id.shortsList)
        val lm = LinearLayoutManager(this, RecyclerView.VERTICAL, false)
        list.layoutManager = lm
        adapter = ShortsAdapter(items) { player.let { p -> if (p.isPlaying) p.pause() else p.play() } }
        list.adapter = adapter
        val snap = PagerSnapHelper()
        snap.attachToRecyclerView(list)
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return
                val v = snap.findSnapView(lm) ?: return
                val pos = lm.getPosition(v)
                if (pos != current) playAt(pos)
                if (pos >= items.size - 3) loadMore()
            }
        })
        findViewById<View>(R.id.shortsBack).setOnClickListener { finish() }

        val start = intent.getIntExtra(EXTRA_START, 0).coerceIn(0, (items.size - 1).coerceAtLeast(0))
        lm.scrollToPositionWithOffset(start, 0)
        list.post { playAt(start) }
    }

    private fun currentHolder(): ShortsAdapter.VH? =
        if (current < 0) null else list.findViewHolderForAdapterPosition(current) as? ShortsAdapter.VH

    private fun playAt(pos: Int) {
        if (pos !in items.indices) return
        // detach the player from every page, then attach to the current one
        for (i in 0 until list.childCount) {
            (list.getChildViewHolder(list.getChildAt(i)) as? ShortsAdapter.VH)?.let {
                it.playerView.player = null
                it.thumb.isVisible = true
                it.error.isVisible = false
            }
        }
        current = pos
        player.stop()
        player.clearMediaItems()
        val holder = currentHolder() ?: run { list.post { playAt(pos) }; return }
        holder.playerView.player = player
        holder.loading.isVisible = true
        loadJob?.cancel()
        val url = items[pos].url
        loadJob = lifecycleScope.launch {
            try {
                val c = StreamCatalog(YtRepository.streamInfo(url))
                val source = buildSource(c) ?: throw IllegalStateException("Akış bulunamadı")
                if (pos != current) return@launch
                player.setMediaSource(source)
                player.prepare()
                player.play()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (pos != current) return@launch
                holder.loading.isVisible = false
                holder.error.text = Formatters.friendlyException(e)
                holder.error.isVisible = true
            }
        }
    }

    private fun buildSource(c: StreamCatalog): MediaSource? {
        val factory = ProgressiveMediaSource.Factory(PlaybackCenter.dataSourceFactory)
        fun src(u: String): MediaSource =
            factory.createMediaSource(MediaItem.fromUri(Uri.parse(u)))
        // Shorts are small: the muxed stream (video + audio in one file) is the most reliable.
        val muxed = c.muxed.lastOrNull { it.effectiveHeight() >= 360 }?.takeIf { true }
            ?: c.muxed.firstOrNull()
        if (muxed != null) {
            val chosen = c.muxed.filter { it.effectiveHeight() <= 720 }.maxByOrNull { it.effectiveHeight() } ?: muxed
            return src(chosen.content)
        }
        val video = c.videoOnly.filter { it.effectiveHeight() <= 720 }.maxByOrNull { it.effectiveHeight() }
            ?: c.videoOnly.lastOrNull() ?: return null
        val audio = c.defaultAudioTrack()?.best ?: c.audioTracks.firstOrNull()?.best
            ?: return src(video.content)
        return MergingMediaSource(src(video.content), src(audio.content))
    }

    private fun loadMore() {
        val page = nextPage ?: return
        if (moreJob?.isActive == true) return
        moreJob = lifecycleScope.launch {
            try {
                val r = YtRepository.searchVideos(ShortsFeed.query, page)
                nextPage = r.nextPage
                val known = items.map { it.url }.toHashSet()
                val add = r.items
                    .filter { it.isShortFormContent || it.duration <= 180L }
                    .map { it.toUiModel() }
                    .filter { known.add(it.url) }
                if (add.isNotEmpty()) {
                    val from = items.size
                    items.addAll(add)
                    adapter.notifyItemRangeInserted(from, add.size)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    override fun onPause() {
        super.onPause()
        player.pause()
    }

    override fun onDestroy() {
        loadJob?.cancel()
        moreJob?.cancel()
        player.release()
        super.onDestroy()
    }

    class ShortsAdapter(
        private val data: List<VideoUiModel>,
        private val onTap: () -> Unit
    ) : RecyclerView.Adapter<ShortsAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val playerView: PlayerView = v.findViewById(R.id.shortPlayer)
            val thumb: ImageView = v.findViewById(R.id.shortThumb)
            val loading: ProgressBar = v.findViewById(R.id.shortLoading)
            val title: TextView = v.findViewById(R.id.shortTitle)
            val author: TextView = v.findViewById(R.id.shortAuthor)
            val error: TextView = v.findViewById(R.id.shortError)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_short, parent, false)
            v.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            val vh = VH(v)
            vh.playerView.useController = false
            vh.playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            v.setOnClickListener { onTap() }
            return vh
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            val m = data[position]
            h.title.text = m.title
            h.author.text = m.uploader
            h.thumb.isVisible = true
            h.error.isVisible = false
            h.loading.isVisible = true
            h.thumb.load(m.thumbnailUrl)
        }

        override fun getItemCount() = data.size
    }

    companion object {
        private const val EXTRA_START = "start"

        fun start(ctx: Context, items: List<VideoUiModel>, index: Int, query: String, nextPage: Page?) {
            ShortsFeed.items = items
            ShortsFeed.query = query
            ShortsFeed.nextPage = nextPage
            ctx.startActivity(Intent(ctx, ShortsActivity::class.java).putExtra(EXTRA_START, index))
        }
    }
}
