package com.play.tube.cast

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * "Link with TV code": talks to the YouTube app on a TV the same way the
 * official phone app does (YouTube "lounge" remote protocol). The TV shows a
 * code under Settings › Link with TV code; after pairing, PlayTube can start a
 * video on the TV and control it (play/pause, seek, volume) — the TV streams
 * the video itself in full quality.
 */
object YouTubeTvLink {

    private const val BASE = "https://www.youtube.com/api/lounge"
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    data class Screen(val id: String, val token: String, val name: String)

    private var sid: String? = null
    private var gsid: String? = null
    private var rid = 1
    private var ofs = 0
    private val deviceId = UUID.randomUUID().toString()

    // ----- saved TV -----

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tv_link", Context.MODE_PRIVATE)

    fun saved(ctx: Context): Screen? {
        val p = prefs(ctx)
        val id = p.getString("id", null) ?: return null
        return Screen(id, p.getString("token", "") ?: "", p.getString("name", "TV") ?: "TV")
    }

    private fun save(ctx: Context, s: Screen) =
        prefs(ctx).edit().putString("id", s.id).putString("token", s.token).putString("name", s.name).apply()

    fun forget(ctx: Context) {
        prefs(ctx).edit().clear().apply()
        sid = null; gsid = null
    }

    // ----- pairing -----

    /** Pairs with the code shown on the TV (spaces allowed). */
    suspend fun pair(ctx: Context, code: String): Screen = withContext(Dispatchers.IO) {
        val digits = code.filter { it.isDigit() }
        require(digits.length >= 8) { "Kod eksik görünüyor" }
        val body = post("$BASE/pairing/get_screen", mapOf("pairing_code" to digits))
        val screen = JSONObject(body).getJSONObject("screen")
        val s = Screen(
            screen.getString("screenId"),
            screen.getString("loungeToken"),
            screen.optString("name").ifBlank { "TV" }
        )
        save(ctx, s)
        sid = null; gsid = null
        s
    }

    /** Lounge tokens expire after a while; get a fresh one for the saved screen. */
    private fun refreshToken(ctx: Context, s: Screen): Screen {
        val body = post("$BASE/pairing/get_lounge_token_batch", mapOf("screen_ids" to s.id))
        val token = JSONObject(body).getJSONArray("screens").getJSONObject(0).getString("loungeToken")
        return s.copy(token = token).also { save(ctx, it) }
    }

    // ----- session -----

    private fun bind(s: Screen) {
        rid = 1; ofs = 0
        val url = "$BASE/bc/bind?RID=${rid++}&VER=8&CVER=1&auth_failure_option=send_error"
        val body = post(
            url,
            mapOf(
                "device" to "REMOTE_CONTROL",
                "app" to "youtube-desktop",
                "name" to "DarknesTube",
                "id" to deviceId,
                "mdx-version" to "3",
                "loungeIdToken" to s.token,
                "count" to "0"
            ),
            token = s.token
        )
        sid = Regex("\\[\"c\",\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        gsid = Regex("\\[\"S\",\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        if (sid == null) throw IllegalStateException("TV yanıt vermedi")
    }

    private fun command(s: Screen, cmd: String, args: Map<String, String>) {
        val url = "$BASE/bc/bind?device=REMOTE_CONTROL&app=youtube-desktop&name=DarknesTube" +
            "&loungeIdToken=${s.token}&id=$deviceId&SID=$sid&gsessionid=$gsid&VER=8&v=2&RID=${rid++}&CVER=1"
        val form = LinkedHashMap<String, String>()
        form["count"] = "1"
        form["ofs"] = (ofs++).toString()
        form["req0__sc"] = cmd
        args.forEach { (k, v) -> form["req0_$k"] = v }
        post(url, form, token = s.token)
    }

    /** Runs a command, (re)connecting and refreshing the token when needed. */
    private suspend fun exec(ctx: Context, cmd: String, args: Map<String, String> = emptyMap()) =
        withContext(Dispatchers.IO) {
            var s = saved(ctx) ?: throw IllegalStateException("Önce bir TV bağlayın")
            try {
                if (sid == null) bind(s)
                command(s, cmd, args)
            } catch (e: Exception) {
                // Expired session or token: refresh and try once more.
                s = runCatching { refreshToken(ctx, s) }.getOrDefault(s)
                bind(s)
                command(s, cmd, args)
            }
        }

    // ----- remote commands -----

    suspend fun playVideo(ctx: Context, videoId: String, startSec: Long) {
        sid = null // fresh session each time a video is sent
        exec(
            ctx, "setPlaylist", mapOf(
                "videoId" to videoId,
                "videoIds" to videoId,
                "currentTime" to startSec.toString(),
                "currentIndex" to "0",
                "listId" to "",
                "audioOnly" to "false",
                "params" to "",
                "playerParams" to "",
                "prioritizeMobileSenderPlaybackStateOnConnection" to "true"
            )
        )
    }

    suspend fun play(ctx: Context) = exec(ctx, "play")
    suspend fun pause(ctx: Context) = exec(ctx, "pause")
    suspend fun seekTo(ctx: Context, sec: Long) = exec(ctx, "seekTo", mapOf("newTime" to sec.coerceAtLeast(0).toString()))
    suspend fun setVolume(ctx: Context, vol: Int) = exec(ctx, "setVolume", mapOf("volume" to vol.coerceIn(0, 100).toString()))
    suspend fun next(ctx: Context) = exec(ctx, "next")

    /** YouTube video id from any watch / shorts / youtu.be URL. */
    fun videoId(url: String): String? =
        Regex("(?:v=|/shorts/|youtu\\.be/|/embed/)([A-Za-z0-9_-]{11})").find(url)?.groupValues?.get(1)

    // ----- http -----

    private fun post(url: String, form: Map<String, String>, token: String? = null): String {
        val fb = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        val req = Request.Builder().url(url).post(fb)
            .header("Origin", "https://www.youtube.com")
            .apply { if (token != null) header("X-YouTube-LoungeId-Token", token) }
            .build()
        http.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
            return body
        }
    }
}
