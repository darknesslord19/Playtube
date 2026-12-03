package com.play.tube.ui.shorts

import com.play.tube.data.YtRepository
import com.play.tube.ui.common.toUiModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * Endless Shorts feed. One "#shorts" search yields only a handful of real
 * short videos, so this asks several related searches AT THE SAME TIME
 * (4 in parallel), pages each until it runs out, and keeps short videos only.
 */
class ShortsSource(queries: List<String>, useReel: Boolean = false) {
    /** YouTube's own Shorts feed (SmartTube reel API); searches are the fallback. */
    private var reel: ReelFeed? = if (useReel) ReelFeed() else null

    private class Q(val query: String) { var page: Page? = null }

    private val active = ArrayDeque(queries.map { Q(it) })
    private val seen = HashSet<String>()
    val exhausted get() = reel == null && active.isEmpty()

    /** Next batch of new short videos. Each round runs up to 4 searches in parallel. */
    suspend fun next(minItems: Int = 10, maxRounds: Int = 3): List<com.play.tube.ui.common.VideoUiModel> {
        reel?.let { r ->
            val got = runCatching {
                val out = ArrayList<com.play.tube.ui.common.VideoUiModel>()
                var rounds = 0
                while (out.size < minItems && !r.exhausted && rounds < maxRounds) {
                    rounds++
                    r.next().filter { seen.add(it.url.substringAfterLast("/")) }.forEach { out.add(it) }
                }
                out
            }.getOrNull()
            if (!got.isNullOrEmpty()) return got
            // Reel feed failed or ran dry: continue with the search-based feed.
            reel = null
        }
        return searchNext(minItems, maxRounds).map { it.toUiModel() }
    }

    private suspend fun searchNext(minItems: Int, maxRounds: Int): List<StreamInfoItem> = coroutineScope {
        val out = ArrayList<StreamInfoItem>()
        var rounds = 0
        while (out.size < minItems && active.isNotEmpty() && rounds < maxRounds) {
            rounds++
            val batch = active.take(PARALLEL)
            val results = batch.map { q ->
                async { q to runCatching { YtRepository.searchVideos(q.query, q.page) }.getOrNull() }
            }.awaitAll()
            for ((q, r) in results) {
                if (r == null) { active.remove(q); continue }
                r.items.filter { isShort(it) && seen.add(idOf(it.url)) }.forEach { out.add(it) }
                q.page = r.nextPage
                if (q.page == null || r.items.isEmpty()) active.remove(q)
            }
            // Rotate: the searches just used go to the back so others get a turn.
            batch.forEach { if (active.remove(it)) active.addLast(it) }
        }
        out
    }

    private fun idOf(url: String) = Regex("(?:v=|/shorts/)([A-Za-z0-9_-]{11})").find(url)?.groupValues?.get(1) ?: url

    companion object {
        private const val PARALLEL = 4
        const val MAX_SHORT_SEC = 180L

        fun isShort(item: StreamInfoItem): Boolean =
            item.isShortFormContent || item.duration in -1L..MAX_SHORT_SEC && item.duration != 0L

        fun forTopic(topic: String?): ShortsSource = ShortsSource(useReel = topic == null, queries =
            if (topic == null) listOf(
                "#shorts", "#shorts türkiye", "#shorts komik", "#shorts viral", "#shorts trend",
                "#shorts keşfet", "#shorts müzik", "#shorts spor", "#shorts yemek", "#shorts oyun",
                "#shorts hayvanlar", "#shorts eğlence"
            ) else listOf(
                "#shorts $topic", "$topic shorts", "#shorts $topic türkiye", "$topic #short",
                "$topic kısa video", "#shorts $topic viral"
            )
        )
    }
}
