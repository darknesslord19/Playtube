package com.play.tube.ui.shorts

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.media3.common.VideoSize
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
import com.play.tube.playback.effectiveHeight
import com.play.tube.ui.common.VideoUiModel
import com.play.tube.ui.common.toUiModel
import com.play.tube.util.Formatters
import com.play.tube.data.LocalStore
import com.play.tube.data.VideoEntry
import com.play.tube.ui.player.CommentsSheet
import com.play.tube.ui.channel.ChannelActivity
import com.play.tube.ui.search.SearchActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page

/** Hand-over of the list the Shorts tab was showing. */
object ShortsFeed {
    var items: List<VideoUiModel> = emptyList()
    var source: ShortsSource? = null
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
    private var source: ShortsSource? = null
    private val channelUrls = HashMap<String, String>()
    private val ticker = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val d = player.duration
            currentHolder()?.progress?.progress =
                if (d > 0) (player.currentPosition * 1000 / d).toInt() else 0
            ticker.postDelayed(this, 200)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_shorts)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        items.addAll(ShortsFeed.items)
        source = ShortsFeed.source ?: ShortsSource.forTopic(null)

        player = ExoPlayer.Builder(this)
            // Start as soon as a little is buffered: Shorts are tiny, waiting for the default 2.5 s feels slow.
            .setLoadControl(
                androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(4_000, 20_000, 300, 800)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            )
            .build().apply {
            // Loop engine (SmartTube): a short repeats, or plays the next one when it ends.
            repeatMode = if (com.play.tube.util.AppPrefs.shortsLoop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            playWhenReady = true
        }
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && !com.play.tube.util.AppPrefs.shortsLoop) {
                    list.post { step(1) }
                }
                currentHolder()?.loading?.isVisible = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) currentHolder()?.thumb?.isVisible = false
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                currentHolder()?.spin?.let { if (isPlaying) { if (it.isPaused) it.resume() else if (!it.isStarted) it.start() } else it.pause() }
                currentHolder()?.paused?.isVisible = !isPlaying && player.playbackState == Player.STATE_READY && !player.playWhenReady
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                // Vertical videos fill the screen like Shorts; wide ones stay whole.
                currentHolder()?.playerView?.resizeMode =
                    if (size.height >= size.width) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else AspectRatioFrameLayout.RESIZE_MODE_FIT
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
        adapter = ShortsAdapter(items, onTap = {
            if (player.playWhenReady) player.pause() else player.play()
            currentHolder()?.paused?.isVisible = !player.playWhenReady
        }, onAction = { pos, action -> onAction(pos, action) })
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
        findViewById<View>(R.id.shortsSearch).setOnClickListener {
            startActivity(SearchActivity.intent(this, music = false, prefill = "#shorts "))
        }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.shortsTop)) { v, ins ->
            val top = ins.getInsets(WindowInsetsCompat.Type.statusBars()).top
            v.setPadding(v.paddingLeft, top.coerceAtLeast(v.resources.displayMetrics.density.toInt() * 12), v.paddingRight, 0)
            ins
        }
        ticker.post(tick)

        val start = intent.getIntExtra(EXTRA_START, 0).coerceIn(0, (items.size - 1).coerceAtLeast(0))
        lm.scrollToPositionWithOffset(start, 0)
        list.post { playAt(start); if (start >= items.size - 3) loadMore() }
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
                it.paused.isVisible = false
                it.progress.progress = 0
            }
        }
        current = pos
        prefetchAround(pos)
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
                channelUrls[url] = c.uploaderUrl
                if (pos == current) bindDetails(holder, c)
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
        // Sharp picture: separate HD video + best audio (the single-file
        // "muxed" stream YouTube offers is only 360p, which looked pixelated).
        // Cap = the video quality from Settings (Wi-Fi / mobile data), 1080p
        // when that is "Auto".
        val pref = com.play.tube.util.AppPrefs.defaultVideoHeightNow(this)
        val cap = if (pref > 0) pref else 1080
        fun pickVideo() = c.videoOnly.filter { it.effectiveHeight() <= cap }.maxByOrNull { it.effectiveHeight() }
            ?: c.videoOnly.minByOrNull { it.effectiveHeight() }
        val video = pickVideo()
        val audio = c.defaultAudioTrack()?.best ?: c.audioTracks.firstOrNull()?.best
        if (video == null || audio == null) {
            val muxed = c.muxed.maxByOrNull { it.effectiveHeight() } ?: return null
            return src(muxed.content)
        }
        return MergingMediaSource(src(video.content), src(audio.content))
    }

    private val prefetched = HashSet<String>()

    /** Resolve the next videos' streams in the background so swiping starts them at once. */
    private fun prefetchAround(pos: Int) {
        for (i in pos + 1..pos + 3) {
            val url = items.getOrNull(i)?.url ?: continue
            if (!prefetched.add(url)) continue
            lifecycleScope.launch {
                runCatching {
                    val c = StreamCatalog(YtRepository.streamInfo(url))
                    // Warm the connection: fetch the first bytes so the CDN is ready.
                    val pref = com.play.tube.util.AppPrefs.defaultVideoHeightNow(this@ShortsActivity)
                    val cap = if (pref > 0) pref else 1080
                    val u = (c.videoOnly.filter { it.effectiveHeight() <= cap }.maxByOrNull { it.effectiveHeight() }
                        ?: c.muxed.maxByOrNull { it.effectiveHeight() })?.content
                    if (u != null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val req = okhttp3.Request.Builder().url(u).header("Range", "bytes=0-65535").build()
                        warmClient.newCall(req).execute().use { it.body?.bytes() }
                    }
                }
            }
        }
    }

    private fun bindDetails(h: ShortsAdapter.VH, c: StreamCatalog) {
        if (c.likeCount > 0) h.like.text = compact(c.likeCount)
        if (c.uploaderAvatarUrl.isNotBlank()) {
            h.avatar.load(c.uploaderAvatarUrl) { transformations(coil.transform.CircleCropTransformation()) }
            h.channel.load(c.uploaderAvatarUrl) { transformations(coil.transform.CircleCropTransformation()) }
        }
        val fav = LocalStore.isFavorite(this, items[current].url)
        h.saveBox.isSelected = fav
        h.save.text = if (fav) "Kaydedildi" else "Kaydet"
        // The reel feed may not know the channel: take it from the video itself.
        if (c.uploaderName.isNotBlank()) {
            h.author.text = handle(c.uploaderName)
            h.music.text = "Orijinal ses · ${c.uploaderName}"
            if (items[current].title.isBlank() && c.title.isNotBlank()) h.title.text = c.title
        }
        val subbed = c.uploaderUrl.isNotBlank() && LocalStore.isSubscribed(this, c.uploaderUrl)
        h.subscribe.isSelected = subbed
        h.subscribe.text = if (subbed) "Abonesin" else "Abone ol"
        channelNames[items[current].url] = c.uploaderName
        channelAvatars[items[current].url] = c.uploaderAvatarUrl
    }

    private val channelNames = HashMap<String, String>()
    private val channelAvatars = HashMap<String, String>()

    private fun handle(name: String) = if (name.isBlank()) "" else "@" + name.replace(" ", "").lowercase()

    private fun compact(n: Long): String = when {
        n >= 1_000_000_000 -> String.format("%.1f Mr", n / 1e9)
        n >= 1_000_000 -> String.format("%.1f Mn", n / 1e6)
        n >= 1_000 -> String.format("%.0f B", n / 1e3)
        else -> n.toString()
    }.replace(".0 ", " ").replace('.', ',')

    private fun onAction(pos: Int, action: Int) {
        val m = items.getOrNull(pos) ?: return
        when (action) {
            ACT_COMMENT -> CommentsSheet(this, lifecycleScope, m.url, null).show()
            ACT_SAVE -> {
                val fav = LocalStore.toggleFavorite(this, VideoEntry(m.url, m.title, m.uploader, m.thumbnailUrl, m.durationSec))
                currentHolder()?.let { it.saveBox.isSelected = fav; it.save.text = if (fav) "Kaydedildi" else "Kaydet" }
                Toast.makeText(this, if (fav) R.string.added_to_favorites else R.string.removed_from_favorites, Toast.LENGTH_SHORT).show()
            }
            ACT_SHARE -> startActivity(Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.url.replace("watch?v=", "shorts/")),
                getString(R.string.share_via)))
            ACT_CHANNEL -> channelUrls[m.url]?.takeIf { it.isNotBlank() }?.let {
                player.pause(); ChannelActivity.start(this, it, m.uploader)
            }
            ACT_SUBSCRIBE -> {
                val url = channelUrls[m.url]?.takeIf { it.isNotBlank() } ?: return
                val name = channelNames[m.url].orEmpty().ifBlank { m.uploader }
                val on = LocalStore.toggleSubscription(this,
                    com.play.tube.data.ChannelEntry(url, name, channelAvatars[m.url].orEmpty(), 0L))
                currentHolder()?.subscribe?.let { it.isSelected = on; it.text = if (on) "Abonesin" else "Abone ol" }
                Toast.makeText(this, if (on) "Abone olundu" else "Abonelikten çıkıldı", Toast.LENGTH_SHORT).show()
            }
            ACT_LIKE -> Toast.makeText(this, "Beğeni için YouTube hesabı gerekir", Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadMore() {
        val src = source ?: return
        if (moreJob?.isActive == true || src.exhausted) return
        moreJob = lifecycleScope.launch {
            val known = items.map { it.url }.toHashSet()
            val add = src.next().filter { known.add(it.url) }
            if (add.isNotEmpty()) {
                val from = items.size
                items.addAll(add)
                adapter.notifyItemRangeInserted(from, add.size)
            }
        }
    }

    /** TV remote / keyboard: up-down switches video, center pauses. */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        when (keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_CHANNEL_DOWN -> step(1)
            android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_CHANNEL_UP -> step(-1)
            android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER,
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (player.playWhenReady) player.pause() else player.play()
                currentHolder()?.paused?.isVisible = !player.playWhenReady
            }
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    private fun step(delta: Int) {
        val target = (current + delta).coerceIn(0, (items.size - 1).coerceAtLeast(0))
        if (target == current) return
        list.smoothScrollToPosition(target)
        list.postDelayed({ if (current != target) playAt(target); if (target >= items.size - 3) loadMore() }, 350)
    }

    override fun onPause() {
        super.onPause()
        player.pause()
    }

    override fun onDestroy() {
        ticker.removeCallbacks(tick)
        loadJob?.cancel()
        moreJob?.cancel()
        player.release()
        super.onDestroy()
    }

    class ShortsAdapter(
        private val data: List<VideoUiModel>,
        private val onTap: () -> Unit,
        private val onAction: (Int, Int) -> Unit
    ) : RecyclerView.Adapter<ShortsAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val playerView: PlayerView = v.findViewById(R.id.shortPlayer)
            val thumb: ImageView = v.findViewById(R.id.shortThumb)
            val loading: ProgressBar = v.findViewById(R.id.shortLoading)
            val paused: ImageView = v.findViewById(R.id.shortPaused)
            val title: TextView = v.findViewById(R.id.shortTitle)
            val author: TextView = v.findViewById(R.id.shortAuthor)
            val avatar: ImageView = v.findViewById(R.id.shortAvatar)
            val error: TextView = v.findViewById(R.id.shortError)
            val like: TextView = v.findViewById(R.id.actLike)
            val save: TextView = v.findViewById(R.id.actSave)
            val channel: ImageView = v.findViewById(R.id.actChannel)
            val disc: View = v.findViewById(R.id.actChannelDisc)
            val saveBox: View = v.findViewById(R.id.actSaveBox)
            val music: TextView = v.findViewById(R.id.shortMusic)
            val subscribe: TextView = v.findViewById(R.id.shortSubscribe)
            var spin: android.animation.ObjectAnimator? = null
            val progress: ProgressBar = v.findViewById(R.id.shortProgress)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_short, parent, false)
            v.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            val vh = VH(v)
            vh.playerView.useController = false
            vh.playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            v.setOnClickListener { onTap() }
            fun bind(id: Int, act: Int) = v.findViewById<View>(id).setOnClickListener {
                val p = vh.bindingAdapterPosition
                if (p != RecyclerView.NO_POSITION) onAction(p, act)
            }
            bind(R.id.actLikeBox, ACT_LIKE); bind(R.id.actCommentBox, ACT_COMMENT); bind(R.id.actSaveBox, ACT_SAVE)
            bind(R.id.actShareBox, ACT_SHARE); bind(R.id.actChannelDisc, ACT_CHANNEL)
            bind(R.id.shortAvatar, ACT_CHANNEL); bind(R.id.shortAuthor, ACT_CHANNEL); bind(R.id.shortSubscribe, ACT_SUBSCRIBE)
            // round channel disc turns slowly while the short plays
            // Keep the turning picture inside the round disc (clipToOutline needs API 31 in XML).
            vh.disc.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            vh.disc.clipToOutline = true
            vh.channel.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            vh.channel.clipToOutline = true
            vh.spin = android.animation.ObjectAnimator.ofFloat(vh.disc, View.ROTATION, 0f, 360f).apply {
                duration = 5000; repeatCount = android.animation.ValueAnimator.INFINITE
                interpolator = android.view.animation.LinearInterpolator()
            }
            return vh
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            val m = data[position]
            h.title.text = m.title
            h.author.text = if (m.uploader.isBlank()) "" else "@" + m.uploader.replace(" ", "").lowercase()
            h.music.text = if (m.uploader.isNotBlank()) "Orijinal ses · ${m.uploader}" else "Orijinal ses"
            h.subscribe.isSelected = false
            h.subscribe.text = "Abone ol"
            h.saveBox.isSelected = false
            h.spin?.cancel(); h.disc.rotation = 0f
            h.thumb.isVisible = true
            h.error.isVisible = false
            h.paused.isVisible = false
            h.loading.isVisible = true
            h.progress.progress = 0
            h.like.text = "Beğen"
            h.save.text = "Kaydet"
            h.thumb.load(m.thumbnailUrl)
            h.avatar.setImageDrawable(null)
            h.channel.setImageDrawable(null)
            if (m.uploaderAvatarUrl.isNotBlank()) {
                h.avatar.load(m.uploaderAvatarUrl) { transformations(coil.transform.CircleCropTransformation()) }
                h.channel.load(m.uploaderAvatarUrl) { transformations(coil.transform.CircleCropTransformation()) }
            }
        }

        override fun getItemCount() = data.size
    }

    companion object {
        private const val EXTRA_START = "start"
        private val warmClient by lazy {
            okhttp3.OkHttpClient.Builder()
                .callTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .build()
        }
        const val ACT_LIKE = 0
        const val ACT_COMMENT = 1
        const val ACT_SAVE = 2
        const val ACT_SHARE = 3
        const val ACT_CHANNEL = 4
        const val ACT_SUBSCRIBE = 5

        fun start(ctx: Context, items: List<VideoUiModel>, index: Int, source: ShortsSource?) {
            ShortsFeed.items = items
            ShortsFeed.source = source
            ctx.startActivity(Intent(ctx, ShortsActivity::class.java).putExtra(EXTRA_START, index))
        }
    }
}
