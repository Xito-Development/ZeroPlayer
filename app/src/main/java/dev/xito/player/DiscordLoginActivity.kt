package dev.xito.player

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import dev.xito.player.data.I18n

/**
 * Entrar en Discord dentro de la app (pantalla propia, como en Echo Music) y devolver la sesión.
 * Es una pantalla normal con la web de Discord: así se ve en todos los móviles (dentro de una ventana
 * emergente, en algunos se quedaba en gris). La sesión se lee en cuanto existe, sin esperar a que cargue toda Discord.
 */
class DiscordLoginActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var done = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dark = 0xFF313338.toInt()
        window.statusBarColor = dark
        window.navigationBarColor = dark
        val dp = resources.displayMetrics.density

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(dark); fitsSystemWindows = true }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (16 * dp).toInt(), (4 * dp).toInt())
        }
        bar.addView(ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            setColorFilter(Color.WHITE); background = null; contentDescription = I18n.L("Cerrar")
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams((48 * dp).toInt(), (48 * dp).toInt()))
        bar.addView(TextView(this).apply { text = I18n.L("Entrar en Discord"); setTextColor(Color.WHITE); textSize = 18f })
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; isIndeterminate = false }
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (3 * dp).toInt()))

        val box = FrameLayout(this)
        val status = TextView(this).apply {
            text = I18n.L("Conectando tu cuenta…"); setTextColor(Color.WHITE); textSize = 18f; gravity = Gravity.CENTER
            setBackgroundColor(dark); visibility = View.GONE
        }
        val webView = WebView(this).apply {
            web = this
            setBackgroundColor(dark)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            // Versión de escritorio de la web (la de móvil intenta abrir la app de Discord).
            settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, p: Int) { progress.progress = p; progress.visibility = if (p >= 100) View.INVISIBLE else View.VISIBLE }
            }
            webViewClient = object : WebViewClient() {
                // Todo se queda dentro de la app (nada de abrir el navegador o la app de Discord).
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val scheme = request.url.scheme.orEmpty()
                    return scheme != "http" && scheme != "https"
                }
                override fun onPageFinished(view: WebView, url: String?) { readToken() }
                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                    // Ya dentro: se tapa la web de Discord (pesa mucho) mientras se lee la sesión.
                    if (url != null && (url.contains("/channels/") || url.endsWith("/app"))) { status.visibility = View.VISIBLE; readToken() }
                }
            }
        }
        box.addView(webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        box.addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        if (savedInstanceState != null) webView.restoreState(savedInstanceState) else webView.loadUrl("https://discord.com/login")
        handler.postDelayed(poll, 1000)
    }

    /** Discord guarda la sesión al entrar: se mira cada medio segundo. */
    private val poll = object : Runnable {
        override fun run() { if (done) return; readToken(); handler.postDelayed(this, 500) }
    }

    private fun readToken() {
        val w = web ?: return
        if (done) return
        val js = "(function(){try{var i=document.createElement('iframe');i.style.display='none';(document.body||document.documentElement).appendChild(i);" +
            "var t=i.contentWindow.localStorage.getItem('token');i.remove();return t||'';}catch(e){return '';}})()"
        w.evaluateJavascript(js) { v ->
            val tok = v?.trim()?.removeSurrounding("\"")?.replace("\\\"", "")?.removeSurrounding("\"").orEmpty()
            if (tok.length > 20 && tok != "null" && !done) {
                done = true
                setResult(RESULT_OK, Intent().putExtra(EXTRA_TOKEN, tok))
                finish()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); web?.saveState(outState) }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { val w = web; if (w != null && w.canGoBack()) w.goBack() else super.onBackPressed() }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        // La sesión de la web se borra: ZeroPlayer la guarda aparte, solo para el estado.
        if (isFinishing) { CookieManager.getInstance().removeAllCookies(null); runCatching { WebStorage.getInstance().deleteAllData() } }
        web?.apply { stopLoading(); destroy() }
        web = null
        super.onDestroy()
    }

    companion object { const val EXTRA_TOKEN = "token" }
}
