package app.rewake

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log

/**
 * Announces the clock on the local network as "_rewake._tcp" (mDNS), so the remote app can list it without
 * typing an address. The TXT record carries the Tailscale address too: a phone that finds the clock at home
 * saves that one, which keeps working away from home. Tailscale itself has no multicast, so over the tailnet
 * the remote app finds clocks by their MagicDNS name instead.
 */
object Discovery {
    const val TYPE = "_rewake._tcp"
    private var nsd: NsdManager? = null
    private var listener: NsdManager.RegistrationListener? = null

    @Synchronized
    fun register(ctx: Context, port: Int) {
        unregister()
        runCatching {
            val m = ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
            val (tsIp, tsName) = TailscaleInfo.read(ctx)
            val info = NsdServiceInfo().apply {
                serviceName = Api.name(ctx).take(60)
                serviceType = TYPE
                setPort(port)
                setAttribute("id", Api.deviceId(ctx).take(32))
                setAttribute("v", BuildConfig.VERSION_NAME)
                if (tsIp.isNotBlank()) setAttribute("ts", tsIp)
                if (tsName.isNotBlank()) setAttribute("tsname", tsName.take(120))
            }
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo) { Log.i("Discovery", "registered ${i.serviceName}") }
                override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { Log.w("Discovery", "register failed $e") }
                override fun onServiceUnregistered(i: NsdServiceInfo) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
            }
            m.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
            nsd = m; listener = l
        }.onFailure { Log.w("Discovery", "register", it) }
    }

    @Synchronized
    fun unregister() {
        val l = listener ?: return
        runCatching { nsd?.unregisterService(l) }
        listener = null
    }
}
