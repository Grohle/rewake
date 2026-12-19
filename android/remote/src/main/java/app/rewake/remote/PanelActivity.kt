package app.rewake.remote

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * One clock's panel, full screen. A plain Activity with the WebView as its own view (like Rewake Remote 1.0):
 * inside a Compose AndroidView the panel stayed black on some phones.
 */
class PanelActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var cover: LinearLayout
    private lateinit var msg: TextView
    private lateinit var retry: TextView
    private var host = ""
    private var base = ""

    companion object {
        fun open(ctx: Context, c: Clock, url: String) = ctx.startActivity(Intent(ctx, PanelActivity::class.java)
            .putExtra("host", c.host).putExtra("url", url).putExtra("name", c.name.ifBlank { c.host }).putExtra("token", c.token))
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Clocks.init(this)
        host = intent.getStringExtra("host").orEmpty()
        base = intent.getStringExtra("url").orEmpty()
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.setSupportZoom(false)
            settings.userAgentString = settings.userAgentString + " RewakeRemote/1.1"
            addJavascriptInterface(Bridge({ finish() }) { t -> Clocks.setToken(host, t) }, "RewakeRemote")
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, u: String?) { if (retry.visibility != View.VISIBLE) cover.visibility = View.GONE }
                override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                    if (req.isForMainFrame) showError()
                }
                override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                    val u = req.url
                    if (u.host == Uri.parse(base).host) return false
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, u)) }
                    return true
                }
            }
        }
        root.addView(web, FrameLayout.LayoutParams(-1, -1))

        // "Connecting…" / error cover, in the app's style
        cover = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.BLACK)
            setPadding(dp(28), dp(28), dp(28), dp(28))
        }
        val font = runCatching { resources.getFont(R.font.inter_semibold) }.getOrDefault(Typeface.DEFAULT_BOLD)
        val reg = runCatching { resources.getFont(R.font.inter_regular) }.getOrDefault(Typeface.DEFAULT)
        cover.addView(TextView(this).apply {
            text = intent.getStringExtra("name"); textSize = 22f; setTextColor(Color.WHITE); typeface = font; gravity = Gravity.CENTER
        })
        msg = TextView(this).apply {
            text = tr("Connecting…", "Conectando…"); textSize = 15f; setTextColor(0x99EBEBF5.toInt()); typeface = reg; gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(22))
        }
        cover.addView(msg)
        fun pill(t: String, bg: Int, fg: Int, onClick: () -> Unit) = TextView(this).apply {
            text = t; textSize = 16f; setTextColor(fg); typeface = font; gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(bg); cornerRadius = dp(25).toFloat() }
            setPadding(dp(28), 0, dp(28), 0); setOnClickListener { onClick() }
        }
        retry = pill(tr("Try again", "Reintentar"), 0xFFFF9F0A.toInt(), Color.BLACK) { load() }
        cover.addView(retry, LinearLayout.LayoutParams(dp(220), dp(50)))
        val back = pill("‹ " + tr("Clocks", "Despertadores"), 0xFF2C2C2E.toInt(), Color.WHITE) { finish() }
        cover.addView(back, LinearLayout.LayoutParams(dp(220), dp(50)).apply { topMargin = dp(10) })
        root.addView(cover, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        load()
    }

    private fun showError() {
        msg.text = tr("Can't reach it. Is Tailscale on in this phone?", "No responde. ¿Está Tailscale activo en este móvil?")
        cover.visibility = View.VISIBLE
        (1 until cover.childCount).forEach { cover.getChildAt(it).visibility = View.VISIBLE }
    }

    private fun load() {
        msg.text = tr("Connecting…", "Conectando…")
        cover.visibility = View.VISIBLE
        retry.visibility = View.GONE; cover.getChildAt(3).visibility = View.GONE
        val tok = Clocks.find(host)?.token ?: intent.getStringExtra("token").orEmpty()
        web.loadUrl(base + "/" + (if (tok.isNotBlank()) "?t=" + Uri.encode(tok) else ""))
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (cover.visibility != View.VISIBLE && web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() { web.destroy(); super.onDestroy() }
}

/** Called by the panel (window.RewakeRemote). */
class Bridge(private val onBack: () -> Unit, private val onToken: (String) -> Unit) {
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @JavascriptInterface fun back() { main.post(onBack) }
    @JavascriptInterface fun token(t: String) { main.post { onToken(t) } }
}
