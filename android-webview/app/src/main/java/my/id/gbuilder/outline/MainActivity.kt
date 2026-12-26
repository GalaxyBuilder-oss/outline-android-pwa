package my.id.gbuilder.outline

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.text.InputType
import android.util.Log
import android.view.View
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/**
 * Shell WebView untuk satu instance Outline terpilih (§6.2 rancangan).
 *
 * Catatan passkey (penting): plugin passkeys Outline memeriksa origin dengan
 * daftar tunggal `https://<host>` (expectedOrigin), sehingga seremoni yang
 * berjalan sebagai "app" (origin `android:apk-key-hash:...`, mode FOR_APP)
 * ditolak server stock. Karena itu di sini dicoba mode FOR_BROWSER dulu
 * (origin web https; lolos pemeriksaan server), lalu fallback FOR_APP, dan
 * mode yang benar-benar aktif dicatat untuk bantuan login. Pada Android 14+
 * seremoni WebAuthn diteruskan Credential Manager ke provider passkey yang
 * dipilih user di Pengaturan sistem — termasuk Bitwarden bila ditetapkan
 * sebagai provider passkey.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var offlineOverlay: View
    private lateinit var offlineMessage: TextView
    private lateinit var serverTitle: TextView

    private lateinit var server: ServerEntry
    private var authInProgress = false
    private var webAuthModeLabel = "belum diperiksa"
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val current = ServerStore(this).current()
        if (current == null) {
            startActivity(Intent(this, ServersActivity::class.java))
            finish()
            return
        }
        server = current

        webView = findViewById(R.id.webView)
        progressBar = findViewById(R.id.progressBar)
        offlineOverlay = findViewById(R.id.offlineOverlay)
        offlineMessage = findViewById(R.id.offlineMessage)
        serverTitle = findViewById(R.id.serverTitle)
        serverTitle.text = server.host
        // Chrome WebView mengikuti titlebar web: putih, teks almostBlack,
        // tombol netral, progress bar aksen tema (OutlineStyle).
        OutlineStyle.styleNeutralButton(findViewById(R.id.pasteLinkButton), this)
        OutlineStyle.styleNeutralButton(findViewById(R.id.serversButton), this)
        progressBar.progressTintList =
            ColorStateList.valueOf(OutlineStyle.palette(this).accent)

        findViewById<Button>(R.id.serversButton).setOnClickListener {
            startActivity(
                Intent(this, ServersActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
            )
            finish()
        }
        findViewById<Button>(R.id.pasteLinkButton).setOnClickListener { showPasteMagicLinkDialog() }
        findViewById<Button>(R.id.retryButton).setOnClickListener {
            offlineOverlay.visibility = View.GONE
            val target = webView.url ?: server.origin
            webView.loadUrl(target)
        }

        setupWebView()
        webView.loadUrl(server.origin)
    }

    private fun setupWebView() {
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            // Popup window (target=_blank OAuth) sengaja tidak diaktifkan di MVP:
            // navigasi popup ditangani shouldOverrideUrlLoading untuk frame utama.
            setSupportMultipleWindows(false)
        }
        setupWebAuthentication()

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val url = request.url.toString()
                updateAuthFlowState(url)
                val scheme = request.url.scheme.orEmpty().lowercase()
                if (scheme != "http" && scheme != "https") {
                    return openExternally(url)
                }
                if (UrlRules.isInternalHost(url, server.host, server.fileHosts) || authInProgress) {
                    return false // muat di WebView
                }
                return openExternally(url)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                updateAuthFlowState(url)
                if (offlineOverlay.visibility == View.VISIBLE &&
                    UrlRules.isInternalHost(url, server.host, server.fileHosts)
                ) {
                    offlineOverlay.visibility = View.GONE
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                progressBar.progress = 100
                progressBar.visibility = View.GONE
                val title = view.title?.trim()?.takeIf { it.isNotBlank() }
                serverTitle.text = if (title != null) "${server.host} — $title" else server.host
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (!request.isForMainFrame) return
                showErrorOverlay("Tidak ada koneksi atau server tidak terjangkau.\n${error.description}")
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                if (!request.isForMainFrame) return
                if (errorResponse.statusCode >= 500) {
                    showErrorOverlay("Server menjawab HTTP ${errorResponse.statusCode}. Coba lagi nanti.")
                }
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError
            ) {
                // Jangan pernah proceed pada error sertifikat.
                handler.cancel()
                showErrorOverlay("Sertifikat server tidak valid. Koneksi dibatalkan demi keamanan.")
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progressBar.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
                progressBar.progress = newProgress
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(Intent.createChooser(intent, "Pilih berkas"), REQUEST_FILE)
                    true
                } catch (e: ActivityNotFoundException) {
                    fileCallback = null
                    Toast.makeText(this@MainActivity, "Tidak ada aplikasi pemilih berkas", Toast.LENGTH_SHORT).show()
                    false
                }
            }
        }

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            handleDownload(url, userAgent, contentDisposition, mimetype)
        })
    }

    /**
     * Aktifkan WebAuthn untuk passkey bila WebView perangkat mendukung.
     * Dicoba berurutan: FOR_BROWSER (origin https — cocok dengan pemeriksaan
     * origin server Outline stock), lalu FOR_APP (origin android facet —
     * butuh assetlinks.json per domain + server mengizinkan origin tersebut).
     */
    private fun setupWebAuthentication() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
            webAuthModeLabel = "tidak didukung WebView perangkat ini"
            Log.i(TAG, "WebAuthn tidak didukung WebView: ${WebView.getCurrentWebViewPackage()?.versionName}")
            return
        }
        val settings = webView.settings

        WebSettingsCompat.setWebAuthenticationSupport(
            settings, WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER
        )
        var actual = WebSettingsCompat.getWebAuthenticationSupport(settings)
        if (actual == WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER) {
            webAuthModeLabel = "mode browser (origin https)"
            Log.i(TAG, "WebAuthn aktif: FOR_BROWSER")
            return
        }

        WebSettingsCompat.setWebAuthenticationSupport(
            settings, WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP
        )
        actual = WebSettingsCompat.getWebAuthenticationSupport(settings)
        webAuthModeLabel = if (actual == WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP) {
            "mode app (butuh assetlinks di server + origin diizinkan server)"
        } else {
            "tidak aktif"
        }
        Log.i(TAG, "WebAuthn aktif: $webAuthModeLabel")
    }

    /**
     * Lacak apakah user sedang dalam alur login: mulai saat berada di
     * `/login` atau path yang diawali `/auth/` pada host server, selesai saat kembali ke
     * halaman biasa server. Selama alur auth, navigasi frame utama ke IdP
     * (host lain) diizinkan di dalam WebView — supaya cookie sesi terpasang
     * di WebView, bukan browser.
     */
    private fun updateAuthFlowState(url: String) {
        val uri = try {
            Uri.parse(url)
        } catch (e: Exception) {
            return
        }
        if (!uri.host.equals(server.host, ignoreCase = true)) return
        val path = uri.path.orEmpty()
        authInProgress = path.startsWith("/login") || path.startsWith("/auth/")
    }

    private fun openExternally(url: String): Boolean {
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            true
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Tidak ada aplikasi untuk membuka tautan ini", Toast.LENGTH_SHORT).show()
            true
        }
    }

    private fun showErrorOverlay(message: String) {
        offlineMessage.text = message
        offlineOverlay.visibility = View.VISIBLE
    }

    private fun handleDownload(url: String, userAgent: String, contentDisposition: String?, mimetype: String?) {
        val filename = URLUtil.guessFileName(url, contentDisposition, mimetype)
        val request = DownloadManager.Request(Uri.parse(url)).apply {
            setTitle(filename)
            setDescription(server.host)
            setMimeType(mimetype)
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            val cookie = CookieManager.getInstance().getCookie(url)
            if (!cookie.isNullOrBlank()) addRequestHeader("Cookie", cookie)
            if (!userAgent.isNullOrBlank()) addRequestHeader("User-Agent", userAgent)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Outline/$filename")
            } else {
                // API < 29: folder berkas eksternal milik app (tanpa izin penyimpanan).
                setDestinationInExternalFilesDir(this@MainActivity, Environment.DIRECTORY_DOWNLOADS, filename)
            }
        }
        val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        try {
            manager.enqueue(request)
            Toast.makeText(this, "Mengunduh: $filename", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Unduhan gagal dimulai", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Alur login email (magic link): link dari email membuka browser dan sesi
     * mendarat di profil Chrome — bukan WebView. Lembar ini menerima URL
     * lengkap yang disalin user dan memuatnya di WebView agar cookie sesi
     * terpasang di sini. URL adalah kredensial: tidak pernah di-log.
     */
    private fun showPasteMagicLinkDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 0)
        }
        val info = TextView(this).apply {
            text = buildString {
                append("Tempel URL lengkap magic link dari email Anda (diawali https://")
                append(server.host)
                append("/auth/). Link hanya berlaku sekali dan sebentar — jangan dibagikan.\n\n")
                if (server.hasProvider("passkeys")) {
                    append("Alternatif passkey: kembali ke halaman masuk lalu ketuk login passkey. ")
                    append("Status WebAuthn perangkat ini: $webAuthModeLabel. ")
                    append("Di Android 14+, provider passkey (mis. Bitwarden) dipilih di Pengaturan sistem.")
                }
            }
            textSize = 13f
        }
        val input = EditText(this).apply {
            hint = "https://${server.host}/auth/…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = false
        }
        container.addView(info)
        container.addView(input)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Tempel link masuk")
            .setView(container)
            .setPositiveButton("Masuk", null) // ditangani manual agar validasi gagal tidak menutup dialog
            .setNegativeButton("Batal", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                when (val result = UrlRules.validateMagicLink(input.text.toString(), server.host)) {
                    is UrlRules.MagicLinkResult.Error ->
                        Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
                    is UrlRules.MagicLinkResult.Ok -> {
                        // Sengaja tidak di-log: URL memuat token sesi.
                        webView.loadUrl(result.url)
                        input.text.clear()
                        dialog.dismiss()
                    }
                }
            }
        }
        dialog.show()
    }

    @Deprecated("Deprecated in Java", ReplaceWith("finish()"))
    override fun onBackPressed() {
        when {
            offlineOverlay.visibility == View.VISIBLE -> offlineOverlay.visibility = View.GONE
            webView.canGoBack() -> webView.goBack()
            else -> {
                startActivity(
                    Intent(this, ServersActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                )
                finish()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_FILE) return
        val callback = fileCallback ?: return
        fileCallback = null
        val uris: Array<Uri>? = if (resultCode == RESULT_OK) {
            val clip = data?.clipData
            when {
                clip != null && clip.itemCount > 0 ->
                    Array(clip.itemCount) { clip.getItemAt(it).uri }
                data?.data != null -> arrayOf(data.data!!)
                else -> null
            }
        } else {
            null
        }
        callback.onReceiveValue(uris)
    }

    companion object {
        private const val TAG = "OutlineWrapper"
        private const val REQUEST_FILE = 1001
    }
}
