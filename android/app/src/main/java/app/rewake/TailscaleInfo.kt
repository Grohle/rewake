package app.rewake

import android.content.Context
import java.io.File

/**
 * Tailscale address of this device. tailscaled runs as root in userspace mode, so the app
 * can't see a tun interface; the root daemon writes files/ts.conf (ip=, name=) every minute.
 */
object TailscaleInfo {
    /** (ip, MagicDNS name) — empty strings if unknown. */
    fun read(ctx: Context): Pair<String, String> = runCatching {
        val kv = File(ctx.filesDir, "ts.conf").readLines().mapNotNull {
            val i = it.indexOf('='); if (i > 0) it.substring(0, i) to it.substring(i + 1).trim() else null
        }.toMap()
        (kv["ip"] ?: "") to (kv["name"] ?: "").removeSuffix(".")
    }.getOrDefault("" to "")

    /** Best address for a phone in the same tailnet (IP works even without MagicDNS). */
    fun url(ctx: Context, port: Int, path: String = ""): String? {
        val (ip, _) = read(ctx)
        return if (ip.isBlank()) null else "http://$ip:$port$path"
    }
}
