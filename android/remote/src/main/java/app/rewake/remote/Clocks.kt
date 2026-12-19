package app.rewake.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** A clock the phone knows: where it answers and the token it asks for. Its name comes from the clock itself. */
data class Clock(val host: String, val name: String = "", val token: String = "", val devId: String = "", val lan: String = "") {
    fun toJson(): JSONObject = JSONObject().put("host", host).put("name", name).put("token", token).put("devId", devId).put("lan", lan)
    companion object {
        fun from(o: JSONObject) = Clock(o.optString("host"), o.optString("name"), o.optString("token"), o.optString("devId"), o.optString("lan"))
    }
}

/** Last answer from a clock's /api/info. */
data class Status(
    val online: Boolean,
    /** The clock asks for a token and the one saved here is missing or wrong. */
    val needsToken: Boolean = false,
    /** Answers, but runs a Rewake without /api/info (1.0.2 or older). */
    val old: Boolean = false,
    val info: JSONObject? = null,
    val at: Long = System.currentTimeMillis(),
    /** Address that answered: the saved one, or the home-network one found by discovery. */
    val via: String = "",
)

/** A clock announced on the local network (mDNS "_rewake._tcp"). */
data class Found(val name: String, val host: String, val devId: String, val lan: String)

fun url(host: String): String {
    val h = host.trim().removeSuffix("/")
    return when {
        h.startsWith("http://") || h.startsWith("https://") -> h
        h.contains(":") && !h.contains("::") -> "http://$h"
        else -> "http://$h:8080"
    }
}

object Clocks {
    val list = mutableStateListOf<Clock>()
    val status = mutableStateMapOf<String, Status>()
    val found = mutableStateListOf<Found>()
    private lateinit var ctx: Context
    private val prefs by lazy { ctx.getSharedPreferences("remote", Context.MODE_PRIVATE) }

    fun init(c: Context) {
        if (::ctx.isInitialized) return
        ctx = c.applicationContext
        val saved = prefs.getString("clocks", null)
        if (saved != null) runCatching {
            val a = JSONArray(saved)
            list.addAll((0 until a.length()).map { Clock.from(a.getJSONObject(it)) }.filter { it.host.isNotBlank() })
        } else {
            // 1.0: a single address
            prefs.getString("host", "")?.takeIf { it.isNotBlank() }?.let { list.add(Clock(it)) }
            save()
        }
    }

    private fun save() = prefs.edit().putString("clocks", JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()).apply()

    fun find(host: String) = list.firstOrNull { it.host.equals(host, true) }

    fun upsert(c: Clock, replacing: String? = null) {
        val i = list.indexOfFirst { it.host.equals(replacing ?: c.host, true) || (c.devId.isNotBlank() && it.devId == c.devId) }
        if (i >= 0) list[i] = c else list.add(c)
        if (replacing != null && !replacing.equals(c.host, true)) status.remove(replacing)
        save()
    }

    fun remove(host: String) { list.removeAll { it.host.equals(host, true) }; status.remove(host); save() }

    fun setToken(host: String, token: String) { find(host)?.let { upsert(it.copy(token = token)) } }

    fun move(host: String, d: Int) {
        val i = list.indexOfFirst { it.host == host }; val j = i + d
        if (i < 0 || j !in list.indices) return
        val a = list[i]; list[i] = list[j]; list[j] = a; save()
    }

    // ---------- network

    private fun get(u: String, token: String, timeout: Int = 4000): Pair<Int, String> {
        val c = URL(u).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = timeout; c.readTimeout = timeout
            if (token.isNotBlank()) c.setRequestProperty("X-Token", token)
            val code = c.responseCode
            val body = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            code to body
        } finally { c.disconnect() }
    }

    fun post(c: Clock, path: String, body: JSONObject = JSONObject()): Boolean = runCatching {
        val h = URL(url(c.host) + "/api/" + path).openConnection() as HttpURLConnection
        try {
            h.connectTimeout = 4000; h.readTimeout = 8000; h.requestMethod = "POST"; h.doOutput = true
            h.setRequestProperty("Content-Type", "application/json")
            if (c.token.isNotBlank()) h.setRequestProperty("X-Token", c.token)
            h.outputStream.use { it.write(body.toString().toByteArray()) }
            h.responseCode in 200..299
        } finally { h.disconnect() }
    }.getOrDefault(false)

    /** Asks a clock who it is and how it is doing. */
    fun probe(host: String, token: String): Status = runCatching {
        val base = url(host)
        val (code, body) = get("$base/api/info", token)
        when {
            code == 200 && body.trimStart().startsWith("{") -> {
                val o = JSONObject(body)
                if (o.optString("app") != "rewake") Status(false)
                else Status(true, needsToken = !o.optBoolean("auth", true), info = o)
            }
            code == 401 -> Status(true, needsToken = true)
            code == 404 -> {
                // a Rewake from before the remote app's list: the panel still works
                val (c2, b2) = get("$base/api/state", token)
                when (c2) {
                    200 -> Status(true, old = true, info = runCatching { JSONObject(b2) }.getOrNull()?.let { s ->
                        JSONObject().put("name", "Rewake").put("version", s.optString("version"))
                    })
                    401 -> Status(true, needsToken = true, old = true)
                    else -> Status(false)
                }
            }
            code == 403 -> Status(false, info = JSONObject().put("error", "403"))
            else -> Status(false)
        }
    }.getOrElse { Status(false) }

    /** The saved address first; at home without Tailscale, the local-network one found by discovery. */
    fun probeBest(c: Clock): Status {
        val st = probe(c.host, c.token)
        if (st.online || c.lan.isBlank() || c.lan.equals(c.host, true)) return st.copy(via = c.host)
        val l = probe(c.lan, c.token)
        return if (l.online) l.copy(via = c.lan) else st.copy(via = c.host)
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        coroutineScope {
            list.toList().map { c -> async { c.host to probeBest(c) } }.awaitAll().forEach { (h, st) ->
                status[h] = st
                val c = find(h) ?: return@forEach
                val name = st.info?.optString("name").orEmpty()
                val id = st.info?.optString("id").orEmpty()
                if ((name.isNotBlank() && name != c.name) || (id.isNotBlank() && id != c.devId))
                    withContext(Dispatchers.Main) { upsert(c.copy(name = name.ifBlank { c.name }, devId = id.ifBlank { c.devId })) }
            }
        }
        // the usual MagicDNS name, if this phone doesn't have that clock yet
        if (found.none { it.host == "rewake" } && list.none { it.host.substringBefore('.').substringBefore(':').equals("rewake", true) }) {
            val st = probe("rewake", "")
            val id = st.info?.optString("id").orEmpty()
            if (st.online && list.none { id.isNotBlank() && it.devId == id })
                withContext(Dispatchers.Main) {
                    if (found.none { it.host == "rewake" }) found.add(Found(st.info?.optString("name")?.ifBlank { null } ?: "Rewake", "rewake", id, "Tailscale · MagicDNS"))
                }
        }
        withContext(Dispatchers.Main) { found.removeAll { f -> list.any { (f.devId.isNotBlank() && it.devId == f.devId) || it.host.equals(f.host, true) } } }
    }

    // ---------- local network discovery

    private var nsd: NsdManager? = null
    private var disc: NsdManager.DiscoveryListener? = null
    private val resolver = Executors.newSingleThreadExecutor()

    fun startDiscovery() {
        if (disc != null) return
        val m = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { disc = null }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) {}
            override fun onServiceFound(i: NsdServiceInfo) { resolver.execute { resolve(m, i) } }
        }
        runCatching { m.discoverServices("_rewake._tcp", NsdManager.PROTOCOL_DNS_SD, l); nsd = m; disc = l }
    }

    fun stopDiscovery() { disc?.let { l -> runCatching { nsd?.stopServiceDiscovery(l) } }; disc = null }

    @Suppress("DEPRECATION")
    private fun resolve(m: NsdManager, i: NsdServiceInfo) {
        val lock = Object()
        var done = false
        m.resolveService(i, object : NsdManager.ResolveListener {
            override fun onResolveFailed(s: NsdServiceInfo, e: Int) { synchronized(lock) { done = true; lock.notifyAll() } }
            override fun onServiceResolved(s: NsdServiceInfo) {
                val attr = s.attributes
                fun a(k: String) = attr[k]?.toString(Charsets.UTF_8).orEmpty()
                val addr = if (Build.VERSION.SDK_INT >= 34) s.hostAddresses.firstOrNull()?.hostAddress else s.host?.hostAddress
                val lan = addr?.let { if (it.contains(':')) "[$it]:${s.port}" else "$it:${s.port}" }.orEmpty()
                // prefer the Tailscale address: it keeps working away from home
                val ts = a("ts").takeIf { it.isNotBlank() }?.let { if (s.port == 8080) it else "$it:${s.port}" }
                val host = ts ?: lan
                val f = Found(s.serviceName, host, a("id"), lan)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (host.isNotBlank() && list.none { (f.devId.isNotBlank() && it.devId == f.devId) || it.host.equals(host, true) }) {
                        found.removeAll { it.devId.isNotBlank() && it.devId == f.devId || it.host == host }
                        found.add(f)
                    }
                }
                synchronized(lock) { done = true; lock.notifyAll() }
            }
        })
        synchronized(lock) { if (!done) lock.wait(6000) }
    }
}
