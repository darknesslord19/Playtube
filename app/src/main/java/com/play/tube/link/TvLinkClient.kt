package com.play.tube.link

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Phone side of the PlayTube TV link: finds TVs on the Wi-Fi and sends commands. */
object TvLinkClient {

    data class Tv(val name: String, val host: String, val port: Int)

    private val http = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()

    private fun prefs(c: Context) = c.getSharedPreferences("tv_link_client", Context.MODE_PRIVATE)

    fun saved(c: Context): Pair<Tv, String>? {
        val p = prefs(c)
        val host = p.getString("host", null) ?: return null
        return Tv(p.getString("name", "TV") ?: "TV", host, p.getInt("port", 0)) to (p.getString("pin", "") ?: "")
    }

    fun save(c: Context, tv: Tv, pin: String) = prefs(c).edit()
        .putString("name", tv.name).putString("host", tv.host).putInt("port", tv.port).putString("pin", pin).apply()

    fun forget(c: Context) = prefs(c).edit().clear().apply()

    /** Looks for PlayTube TVs on the local network for [ms] milliseconds. */
    suspend fun discover(c: Context, ms: Long = 4000): List<Tv> {
        val nsd = c.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
        val found = LinkedHashMap<String, Tv>()
        val pending = ArrayList<NsdServiceInfo>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(s: NsdServiceInfo) {}
            override fun onServiceFound(s: NsdServiceInfo) { synchronized(pending) { pending.add(s) } }
        }
        try {
            nsd.discoverServices(TvLinkServer.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) {
                val next = synchronized(pending) { if (pending.isEmpty()) null else pending.removeAt(0) }
                if (next == null) { delay(200); continue }
                resolve(nsd, next)?.let { found[it.host] = it }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
        return found.values.toList()
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager, s: NsdServiceInfo): Tv? {
        var result: Tv? = null
        var done = false
        nsd.resolveService(s, object : NsdManager.ResolveListener {
            override fun onResolveFailed(i: NsdServiceInfo, e: Int) { done = true }
            override fun onServiceResolved(i: NsdServiceInfo) {
                val host = i.host?.hostAddress
                if (host != null) result = Tv(i.serviceName.removePrefix("DarknesTube ").removePrefix("PlayTube ").ifBlank { "TV" }, host, i.port)
                done = true
            }
        })
        var waited = 0
        while (!done && waited < 3000) { delay(100); waited += 100 }
        return result
    }

    /**
     * Finds the PlayTube TV that accepts [pin]: first via mDNS, then (some
     * routers block mDNS) by asking every address of the phone's Wi-Fi subnet.
     */
    suspend fun findByPin(c: Context, pin: String): Tv? {
        for (tv in discover(c, 2500)) {
            if (runCatching { call(tv, pin, "/hello").optBoolean("ok") }.getOrDefault(false)) return tv
        }
        val prefix = localPrefix(c) ?: return null
        return withContext(Dispatchers.IO) {
            val quick = OkHttpClient.Builder().connectTimeout(700, TimeUnit.MILLISECONDS)
                .readTimeout(1500, TimeUnit.MILLISECONDS).build()
            val jobs = (1..254).map { i ->
                async {
                    val host = "$prefix.$i"
                    runCatching {
                        val req = Request.Builder().url("http://$host:47613/hello?pin=$pin").build()
                        quick.newCall(req).execute().use { r ->
                            val o = JSONObject(r.body?.string().orEmpty())
                            if (o.optBoolean("ok")) Tv(o.optString("name", "TV"), host, 47613) else null
                        }
                    }.getOrNull()
                }
            }
            jobs.firstNotNullOfOrNull { it.await() }
        }
    }

    private fun localPrefix(c: Context): String? = runCatching {
        val cm = c.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val lp = cm.getLinkProperties(cm.activeNetwork) ?: return null
        val addr = lp.linkAddresses.map { it.address }.firstOrNull { it is java.net.Inet4Address && !it.isLoopbackAddress }
            ?: return null
        addr.hostAddress?.substringBeforeLast(".")
    }.getOrNull()

    /** Sends a command; returns the TV's answer (state included). */
    suspend fun call(tv: Tv, pin: String, path: String, args: Map<String, String> = emptyMap()): JSONObject =
        withContext(Dispatchers.IO) {
            val q = (args + ("pin" to pin)).entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
            val req = Request.Builder().url("http://${tv.host}:${tv.port}$path?$q").build()
            http.newCall(req).execute().use { JSONObject(it.body?.string().orEmpty()) }
        }
}
