package com.play.tube.ui.shorts

import com.play.tube.data.YtRepository
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * Endless Shorts feed. A single "#shorts" search only yields a handful of
 * real short videos, so this walks several related queries one after another
 * (each paged until it runs out) and keeps only short-form results.
 */
class ShortsSource(private val queries: List<String>) {
    private var qi = 0
    private var page: Page? = null
    private val seen = HashSet<String>()
    val exhausted get() = qi >= queries.size

    /** Next batch of new, short-form items (may page several times to find them). */
    suspend fun next(minItems: Int = 12, maxRounds: Int = 6): List<StreamInfoItem> {
        val out = ArrayList<StreamInfoItem>()
        var rounds = 0
        while (out.size < minItems && !exhausted && rounds < maxRounds) {
            rounds++
            val r = runCatching { YtRepository.searchVideos(queries[qi], page) }.getOrNull()
            if (r == null) { qi++; page = null; continue }
            r.items.filter { isShort(it) && seen.add(it.url) }.forEach { out.add(it) }
            page = r.nextPage
            if (page == null || r.items.isEmpty()) { qi++; page = null }
        }
        return out
    }

    companion object {
        const val MAX_SHORT_SEC = 180L

        fun isShort(item: StreamInfoItem): Boolean =
            item.isShortFormContent || item.duration in -1L..MAX_SHORT_SEC && item.duration != 0L

        fun forTopic(topic: String?): ShortsSource = ShortsSource(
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
