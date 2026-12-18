package app.rewake.remote

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Rewake Remote: control your Rewake bedside clock from a phone or tablet over Tailscale.
 * Shows the clock's web panel full screen.
 */
class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private var web: WebView? = null
    private val es = java.util.Locale.getDefault().language == "es"
    private fun tr(en: String, sp: String) = if (es) sp else en
    private val prefs by lazy { getSharedPreferences("remote", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(root)
        val host = prefs.getString("host", "") ?: ""
        if (host.isBlank()) showSetup("") else showWeb(host)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun url(host: String): String {
        val h = host.trim().removeSuffix("/")
        return when {
            h.startsWith("http://") || h.startsWith("https://") -> h
            h.contains(":") -> "http://$h"
            else -> "http://$h:8080"
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showWeb(host: String) {
        root.removeAllViews()
        val w = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            settings.setSupportZoom(false)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                    if (req.isForMainFrame) showSetup(host, tr("Can't connect to $host.\nIs Tailscale on in this device?", "No se puede conectar con $host.\n¿Está Tailscale activo en este dispositivo?"))
                }
                override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                    val u = req.url
                    if (u.host == Uri.parse(url(host)).host) return false
                    startActivity(Intent(Intent.ACTION_VIEW, u)); return true
                }
            }
        }
        web = w
        root.addView(w, FrameLayout.LayoutParams(-1, -1))
        // Discreet button to change server (long press)
        val gear = TextView(this).apply {
            text = "⋯"; setTextColor(0x66FFFFFF); textSize = 20f; gravity = Gravity.CENTER
            setOnLongClickListener { showSetup(host); true }
        }
        root.addView(gear, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END))
        w.loadUrl(url(host))
    }

    private fun showSetup(current: String, error: String = "") {
        web?.destroy(); web = null
        root.removeAllViews()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(48), dp(28), dp(28))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        fun tv(t: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
            text = t; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(6), 0, dp(6))
        }
        col.addView(tv("Rewake", 32f, bold = true))
        col.addView(tv(tr("Connect to your bedside Rewake clock over Tailscale.", "Conecta con tu despertador Rewake a través de Tailscale."), 16f, 0x99EBEBF5.toInt()))
        val input = EditText(this).apply {
            setText(current.ifBlank { "rewake" })
            hint = "rewake / 100.x.y.z"
            setTextColor(Color.WHITE); setHintTextColor(0x4DEBEBF5)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            background = GradientDrawable().apply { setColor(0xFF1C1C1E.toInt()); cornerRadius = dp(12).toFloat() }
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        col.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        val status = tv(error, 14f, 0xFFFF9F0A.toInt())
        col.addView(status)
        val btn = Button(this).apply {
            text = tr("Connect", "Conectar"); setTextColor(Color.BLACK); isAllCaps = false; textSize = 17f
            background = GradientDrawable().apply { setColor(0xFFFF9F0A.toInt()); cornerRadius = dp(24).toFloat() }
            setOnClickListener {
                val h = input.text.toString().trim()
                status.text = tr("Trying ${url(h)}…", "Probando ${url(h)}…")
                thread {
                    val ok = runCatching {
                        (URL(url(h)).openConnection() as HttpURLConnection).run {
                            connectTimeout = 5000; readTimeout = 5000
                            val c = responseCode; disconnect(); c in 200..499
                        }
                    }.getOrDefault(false)
                    runOnUiThread {
                        if (ok) { prefs.edit().putString("host", h).apply(); showWeb(h) }
                        else status.text = tr("No answer from ${url(h)}.\nMake sure Tailscale is connected on this device, in the same tailnet.", "Sin respuesta de ${url(h)}.\nComprueba que Tailscale está conectado en este dispositivo y en la misma tailnet.")
                    }
                }
            }
        }
        col.addView(btn, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(12) })
        col.addView(tv(tr("Tip: turn the VPN on in the Tailscale app. The name «rewake» works with MagicDNS; otherwise use its 100.x IP.", "Consejo: activa la VPN en la app de Tailscale. El nombre «rewake» funciona con MagicDNS; si no, usa su IP 100.x."), 13f, 0x66EBEBF5))
        root.addView(col, FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val w = web
        if (w != null && w.canGoBack()) w.goBack() else super.onBackPressed()
    }

    @Suppress("unused")
    private fun hide(v: View) { v.visibility = View.GONE }
}
