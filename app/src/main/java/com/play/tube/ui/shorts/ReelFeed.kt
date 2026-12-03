package com.play.tube.ui.shorts

import com.play.tube.ui.common.VideoUiModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * YouTube's real Shorts feed (the "reel" API the YouTube website uses).
 *
 * Adapted from SmartTube (MIT, (c) yuliskov) — BrowseService2.getShortsWeb /
 * continueShortsWeb and BrowseApiHelper REEL queries, via the "shorts-motor"
 * package: reel_item_watch gives the first short and a sequence token,
 * reel_watch_sequence pages through the endless list, and reel_item_watch
 * with an item's params fills in its title and channel.
 */
class ReelFeed(private val hl: String = "tr", private val gl: String = "TR") {

    private var sequence: String? = null
    private var started = false
    var exhausted = false
        private set

    /** Next page of shorts (first call starts the feed). */
    suspend fun next(): List<VideoUiModel> = withContext(Dispatchers.IO) {
        if (exhausted) return@withContext emptyList()
        val entries = ArrayList<Pair<String, String?>>() // videoId to params
        val thumbs = HashMap<String, String>()
        if (!started) {
            started = true
            val first = post("reel/reel_item_watch", JSONObject()
                .put("disablePlayerResponse", true)
                .put("inputType", "REEL_WATCH_INPUT_TYPE_SEEDLESS")
                .put("params", "CA8="))
            sequence = first.optString("sequenceContinuation").ifBlank { null }
                ?: first.optJSONObject("continuationEndpoint")?.optJSONObject("continuationCommand")?.optString("token")
            first.optJSONObject("replacementEndpoint")?.optJSONObject("reelWatchEndpoint")?.let { ep ->
                ep.optString("videoId").takeIf { it.isNotBlank() }?.let { id ->
                    entries.add(id to ep.optString("params").ifBlank { null })
                    bestThumb(ep)?.let { thumbs[id] = it }
                }
            }
        }
        val token = sequence
        if (token == null) {
            if (entries.isEmpty()) exhausted = true
        } else {
            val page = post("reel/reel_watch_sequence", JSONObject().put("sequenceParams", token))
            val list = page.optJSONArray("entries") ?: JSONArray()
            for (i in 0 until list.length()) {
                val ep = list.optJSONObject(i)?.optJSONObject("command")?.optJSONObject("reelWatchEndpoint") ?: continue
                val id = ep.optString("videoId").ifBlank { null } ?: continue
                entries.add(id to ep.optString("params").ifBlank { null })
                bestThumb(ep)?.let { thumbs[id] = it }
            }
            sequence = page.optJSONObject("continuationEndpoint")?.optJSONObject("continuationCommand")
                ?.optString("token")?.ifBlank { null }
                ?: page.optString("continuation").ifBlank { null }
            if (sequence == null) exhausted = true
        }
        // Titles + channels: one small request per short, in parallel.
        coroutineScope {
            entries.distinctBy { it.first }.map { (id, params) ->
                async {
                    val (title, channel) = runCatching { details(id, params) }.getOrDefault("" to "")
                    VideoUiModel(
                        url = "https://www.youtube.com/shorts/$id",
                        title = title,
                        uploader = channel,
                        thumbnailUrl = thumbs[id] ?: "https://i.ytimg.com/vi/$id/oar2.jpg",
                        durationSec = 0L,
                        viewCount = 0L,
                        uploadDate = ""
                    )
                }
            }.awaitAll()
        }
    }

    private fun details(id: String, params: String?): Pair<String, String> {
        val body = JSONObject().put("disablePlayerResponse", true)
            .put("playerRequest", JSONObject().put("videoId", id))
        if (params != null) body.put("params", params)
        val r = post("reel/reel_item_watch", body)
        val header = r.optJSONObject("overlay")?.optJSONObject("reelPlayerOverlayRenderer")
            ?.optJSONObject("reelPlayerHeaderSupportedRenderers")?.optJSONObject("reelPlayerHeaderRenderer")
        val title = text(header?.opt("reelTitleText")).ifBlank { findText(r, "reelTitleText") }
        val channel = text(header?.opt("channelTitleText")).ifBlank { findText(r, "channelTitleText") }
        return title to channel
    }

    private fun bestThumb(ep: JSONObject): String? {
        val arr = ep.optJSONObject("thumbnail")?.optJSONArray("thumbnails") ?: return null
        var best: String? = null; var bw = -1
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            val w = t.optInt("width", 0)
            if (w > bw) { bw = w; best = t.optString("url") }
        }
        return best?.let { if (it.startsWith("//")) "https:$it" else it }
    }

    private fun text(o: Any?): String = when (o) {
        is JSONObject -> o.optString("simpleText").ifBlank {
            val runs = o.optJSONArray("runs") ?: return@ifBlank ""
            (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }
        }
        is String -> o
        else -> ""
    }

    /** Looks for the first object called [key] anywhere in the answer. */
    private fun findText(o: Any?, key: String, depth: Int = 0): String {
        if (depth > 12) return ""
        when (o) {
            is JSONObject -> {
                if (o.has(key)) return text(o.opt(key))
                val it = o.keys()
                while (it.hasNext()) { val r = findText(o.opt(it.next()), key, depth + 1); if (r.isNotEmpty()) return r }
            }
            is JSONArray -> for (i in 0 until o.length()) { val r = findText(o.opt(i), key, depth + 1); if (r.isNotEmpty()) return r }
        }
        return ""
    }

    private fun post(endpoint: String, payload: JSONObject): JSONObject {
        payload.put("context", JSONObject().put("client", JSONObject()
            .put("clientName", "WEB")
            .put("clientVersion", CLIENT_VERSION)
            .put("hl", hl).put("gl", gl)))
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", UA)
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/shorts")
            .header("X-YouTube-Client-Name", "1")
            .header("X-YouTube-Client-Version", CLIENT_VERSION)
            .build()
        http.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw IllegalStateException("reel HTTP ${r.code}")
            return JSONObject(body)
        }
    }

    companion object {
        private const val CLIENT_VERSION = "2.20251120.01.00"
        private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val http = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    }
}
