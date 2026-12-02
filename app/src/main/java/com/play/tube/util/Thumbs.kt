package com.play.tube.util

import android.graphics.drawable.ColorDrawable
import android.widget.ImageView
import androidx.core.content.ContextCompat
import coil.load
import com.play.tube.R

/**
 * Thumbnail loading for YouTube video images.
 *
 * Feed items often come with `hqdefault.jpg` thumbnails, which are 4:3 with
 * black bars baked into the image. PlayTube upgrades those to the true 16:9
 * `hq720` variant and falls back to `mqdefault` (also 16:9, always present)
 * if the larger one is missing for an old video.
 */
object Thumbs {

    private fun placeholderDrawable(view: ImageView): ColorDrawable =
        ColorDrawable(ContextCompat.getColor(view.context, R.color.thumbnail_placeholder))

    fun load(view: ImageView, url: String?) {
        val original = url.orEmpty()
        if (original.isBlank()) {
            // Recycled views (RecyclerView) must not keep showing whatever
            // the previously bound item's image was — clear to the plain
            // placeholder instead of silently leaving the stale bitmap.
            view.setImageDrawable(placeholderDrawable(view))
            return
        }
        // TVs (often weak Wi-Fi boxes): the small 16:9 image is plenty and loads much faster.
        val tv = com.play.tube.tv.TvSupport.isTv(view.context)
        val primary = when {
            tv -> original.replace("/hqdefault.", "/mqdefault.").replace("/hq720.", "/mqdefault.")
            else -> original.replace("/hqdefault.", "/hq720.")
        }
        val fallback = original.replace("/hqdefault.", "/mqdefault.").replace("/hq720.", "/mqdefault.")
        loadWithRetry(view, primary, fallback, attempt = 0)
    }

    /** Loads [url]; on failure tries [fallback], then retries a couple of times (flaky networks). */
    private fun loadWithRetry(view: ImageView, url: String, fallback: String, attempt: Int) {
        view.setTag(R.id.thumb_url_tag, url)
        view.load(url) {
            placeholder(placeholderDrawable(view))
            error(placeholderDrawable(view))
            crossfade(attempt == 0)
            listener(onError = { _, _ ->
                // Recycled for another item meanwhile? Then stop.
                if (view.getTag(R.id.thumb_url_tag) != url) return@listener
                when {
                    url != fallback -> loadWithRetry(view, fallback, fallback, attempt)
                    attempt < 2 -> view.postDelayed({
                        if (view.getTag(R.id.thumb_url_tag) == url) loadWithRetry(view, url, fallback, attempt + 1)
                    }, 1500L * (attempt + 1))
                }
            })
        }
    }
}
