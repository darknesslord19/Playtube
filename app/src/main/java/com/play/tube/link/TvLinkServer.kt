package com.play.tube.link

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.play.tube.playback.PlaybackCenter
import com.play.tube.ui.common.VideoUiModel
import com.play.tube.ui.player.PlayerActivity
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * Runs inside PlayTube on the TV: a tiny local-network server that phones
 * running PlayTube find automatically (mDNS) and control after entering the
 * 4-digit code shown in the TV's Settings. Nothing leaves the home network.
 */
object TvLinkServer {

    const val SERVICE_TYPE = "_playtube._tcp."
    private const val PORT = 47613

    private var server: ServerSocket? = null
    private var nsd: NsdManager? = null
    private var reg: NsdManager.RegistrationListener? = null
    private val main = Handler(Looper.getMainLooper())
    private var top: WeakReference<Activity>? = null
    private lateinit var app: Context

    fun setTopActivity(a: Activity) { top = WeakReference(a) }

    fun pin(ctx: Context): String {
        val p = ctx.getSharedPreferences("tv_link_server", Context.MODE_PRIVATE)
        return p.getString("pin", null) ?: (1000 + java.util.Random().nextInt(9000)).toString()
            .also { p.edit().putString("pin", it).apply() }
    }

    fun deviceName(): String = (Build.MODEL ?: "TV").ifBlank { "TV" }

    fun stop() {
        runCatching { reg?.let { nsd?.unregisterService(it) } }
        reg = null
        runCatching { server?.close() }
        server = null
    }

    val running get() = server != null

    fun start(ctx: Context) {
        if (server != null) return
        app = ctx.applicationContext
        thread(name = "tv-link", isDaemon = true) {
            try {
                val ss = ServerSocket(PORT)
                server = ss
                main.post { register(ss.localPort) }
                while (!ss.isClosed) {
                    val s = ss.accept()
                    thread(isDaemon = true) { handle(s) }
                }
            } catch (_: Exception) {
                server = null
            }
        }
    }

    private fun register(port: Int) {
        try {
            val m = app.getSystemService(Context.NSD_SERVICE) as NsdManager
            val info = NsdServiceInfo().apply {
                serviceName = "DarknesTube ${deviceName()}"
                serviceType = SERVICE_TYPE
                setPort(port)
            }
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo) {}
                override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) {}
                override fun onServiceUnregistered(i: NsdServiceInfo) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
            }
            m.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
            nsd = m; reg = l
        } catch (_: Exception) { }
    }

    private fun handle(s: Socket) {
        s.use { sock ->
            sock.soTimeout = 5000
            val reader = sock.getInputStream().bufferedReader()
            val line = reader.readLine() ?: return
            val target = line.split(" ").getOrNull(1) ?: "/"
            val path = target.substringBefore("?")
            val q = target.substringAfter("?", "").split("&").filter { it.contains("=") }
                .associate { it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8") }
            val out = JSONObject()
            if (q["pin"] != pin(app)) {
                out.put("ok", false).put("error", "pin")
            } else {
                out.put("ok", true).put("name", deviceName())
                runOnMain { act(path, q) }
                runOnMain { out.put("state", state()) }
            }
            val body = out.toString().toByteArray()
            sock.getOutputStream().apply {
                write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                write(body); flush()
            }
        }
    }

    /** Runs on the main thread and waits (player calls must happen there). */
    private fun runOnMain(block: () -> Unit) {
        val lock = java.util.concurrent.CountDownLatch(1)
        main.post { try { block() } catch (_: Exception) { } finally { lock.countDown() } }
        lock.await(3, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun act(path: String, q: Map<String, String>) {
        val p = runCatching { PlaybackCenter.player }.getOrNull()
        when (path) {
            "/hello" -> Toast.makeText(app, "Telefon bağlandı", Toast.LENGTH_SHORT).show()
            "/play" -> {
                val url = q["url"] ?: return
                val model = VideoUiModel(
                    url, q["title"].orEmpty(), q["uploader"].orEmpty(), q["thumb"].orEmpty(),
                    q["dur"]?.toLongOrNull() ?: 0L, 0L, ""
                )
                val ctx: Context = top?.get()?.takeIf { !it.isFinishing } ?: app
                PlayerActivity.start(ctx, model)
                val t = q["t"]?.toLongOrNull() ?: 0L
                if (t > 3) main.postDelayed({ runCatching { PlaybackCenter.player.seekTo(t * 1000) } }, 3500)
            }
            "/pause" -> p?.pause()
            "/resume" -> p?.play()
            "/seek" -> q["t"]?.toLongOrNull()?.let { p?.seekTo(it * 1000) }
            "/skip" -> q["d"]?.toLongOrNull()?.let { d -> p?.let { it.seekTo((it.currentPosition + d * 1000).coerceAtLeast(0)) } }
            "/volume" -> q["v"]?.toIntOrNull()?.let { v ->
                val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, (v.coerceIn(0, 100) * max + 50) / 100, AudioManager.FLAG_SHOW_UI)
            }
            "/stop" -> p?.pause()
        }
    }

    private fun state(): JSONObject {
        val o = JSONObject()
        val p = runCatching { PlaybackCenter.player }.getOrNull() ?: return o
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        o.put("title", PlaybackCenter.currentEntry?.title.orEmpty())
        o.put("pos", p.currentPosition / 1000)
        o.put("dur", if (p.duration > 0) p.duration / 1000 else PlaybackCenter.currentEntry?.durationSec ?: 0)
        o.put("playing", p.playWhenReady)
        o.put("vol", am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max)
        return o
    }
}
