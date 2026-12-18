package app.rewake

import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

object Http {
    /** tailscaled (userspace) HTTP proxy, used to reach tailnet hosts. */
    private val tsProxy = java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", 1056))

    private fun isTailnet(host: String): Boolean {
        if (host.endsWith(".ts.net") || (!host.contains('.') && host != "localhost")) return true
        val p = host.split('.')
        if (p.size == 4 && p[0] == "100") p[1].toIntOrNull()?.let { return it in 64..127 }
        return false
    }

    private fun open(url: String, timeoutMs: Int): HttpURLConnection {
        var u = url.trim()
        if (u.startsWith("webcal://")) u = "https://" + u.removePrefix("webcal://")
        val parsed = URL(u)
        val userInfo = parsed.userInfo
        val clean = if (userInfo != null) URL(u.replaceFirst("$userInfo@", "")) else parsed
        val c = (if (isTailnet(clean.host)) clean.openConnection(tsProxy) else clean.openConnection()) as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Rewake/2.0")
        c.setRequestProperty("Accept-Encoding", "identity")
        if (userInfo != null) {
            val decoded = URLDecoder.decode(userInfo, "UTF-8")
            c.setRequestProperty("Authorization", "Basic " + Base64.encodeToString(decoded.toByteArray(), Base64.NO_WRAP))
        }
        return c
    }

    private fun body(c: HttpURLConnection): String {
        val code = c.responseCode
        if (code !in 200..299) {
            val err = runCatching { c.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
            throw RuntimeException("HTTP $code ${err.take(300)}")
        }
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    fun get(url: String, timeoutMs: Int = 15000, headers: Map<String, String> = emptyMap()): String {
        val c = open(url, timeoutMs)
        try {
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            return body(c)
        } finally { c.disconnect() }
    }

    /** Any method (POST/DELETE...) with an optional JSON body. Returns "" for 204. */
    fun send(method: String, url: String, json: String?, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 20000): String {
        val c = open(url, timeoutMs)
        try {
            c.requestMethod = method
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (json != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(json.toByteArray()) }
            }
            if (c.responseCode == 204) return ""
            return body(c)
        } finally { c.disconnect() }
    }

    fun post(url: String, json: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 90000): String {
        val c = open(url, timeoutMs)
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(json.toByteArray()) }
            return body(c)
        } finally { c.disconnect() }
    }
}

data class Place(val name: String, val region: String, val country: String, val lat: Double, val lon: Double, val tz: String = "")

object WeatherApi {
    fun fetch(lat: Double, lon: Double): Weather {
        val la = String.format(Locale.US, "%.4f", lat)
        val lo = String.format(Locale.US, "%.4f", lon)
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$la&longitude=$lo" +
            "&current=temperature_2m,apparent_temperature,weather_code,is_day,relative_humidity_2m,wind_speed_10m" +
            "&hourly=temperature_2m,weather_code,precipitation_probability,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset" +
            "&timezone=auto&forecast_days=7"
        val o = JSONObject(Http.get(url))
        val cur = o.getJSONObject("current")
        val h = o.getJSONObject("hourly")
        val ht = h.getJSONArray("time")
        val curTime = cur.getString("time").take(13) // yyyy-MM-ddTHH
        var startIdx = 0
        for (i in 0 until ht.length()) if (ht.getString(i).take(13) >= curTime) { startIdx = i; break }
        val hourly = (startIdx until minOf(startIdx + 25, ht.length())).map { i ->
            Hour(
                ht.getString(i),
                h.getJSONArray("temperature_2m").optDouble(i),
                h.getJSONArray("weather_code").optInt(i),
                h.getJSONArray("precipitation_probability").optInt(i),
                h.getJSONArray("is_day").optInt(i, 1) == 1,
            )
        }
        val d = o.getJSONObject("daily")
        val dt = d.getJSONArray("time")
        val daily = (0 until dt.length()).map { i ->
            Day(
                dt.getString(i),
                d.getJSONArray("weather_code").optInt(i),
                d.getJSONArray("temperature_2m_max").optDouble(i),
                d.getJSONArray("temperature_2m_min").optDouble(i),
                d.getJSONArray("precipitation_probability_max").optInt(i),
                d.getJSONArray("sunrise").optString(i),
                d.getJSONArray("sunset").optString(i),
            )
        }
        return Weather(
            fetched = System.currentTimeMillis(),
            temp = cur.optDouble("temperature_2m"),
            feels = cur.optDouble("apparent_temperature"),
            code = cur.optInt("weather_code"),
            isDay = cur.optInt("is_day", 1) == 1,
            humidity = cur.optInt("relative_humidity_2m"),
            wind = cur.optDouble("wind_speed_10m"),
            hourly = hourly,
            daily = daily,
            tz = o.optString("timezone"),
        )
    }

    fun geocode(q: String): List<Place> {
        if (q.isBlank()) return emptyList()
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=" +
            URLEncoder.encode(q.trim(), "UTF-8") + "&count=6&language=es&format=json"
        val o = JSONObject(Http.get(url))
        return o.optJSONArray("results").mapObj {
            Place(it.getString("name"), it.optString("admin1"), it.optString("country"),
                it.getDouble("latitude"), it.getDouble("longitude"), it.optString("timezone"))
        }
    }
}
