package my.id.gbuilder.outline

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/**
 * Layar utama (launcher): daftar server Outline + tambah server baru.
 * Nilai tambah native utama wrapper (§6.2.9 rancangan): multi-server dengan
 * sesi terisolasi per origin, yang tidak bisa dilakukan PWA biasa.
 */
class ServersActivity : AppCompatActivity() {

    private lateinit var store: ServerStore
    private lateinit var serverList: LinearLayout
    private lateinit var inputUrl: EditText
    private lateinit var statusText: TextView
    private lateinit var addButton: Button
    private lateinit var helpText: TextView
    private lateinit var updateButton: Button
    private lateinit var updateStatusText: TextView
    private var checkingUpdate = false
    private var pendingUpdate: GhRelease? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_servers)
        store = ServerStore(this)

        serverList = findViewById(R.id.serverList)
        inputUrl = findViewById(R.id.inputUrl)
        statusText = findViewById(R.id.statusText)
        addButton = findViewById(R.id.addButton)
        helpText = findViewById(R.id.helpText)
        updateButton = findViewById(R.id.updateButton)
        updateStatusText = findViewById(R.id.updateStatusText)

        // Gaya mengikuti tema web Outline (OutlineStyle, token dari theme.ts).
        val palette = OutlineStyle.palette(this)
        findViewById<View>(R.id.serverList).rootView.setBackgroundColor(palette.background)
        findViewById<TextView>(R.id.screenTitle).apply {
            setTextColor(palette.textPrimary)
            typeface = OutlineStyle.mediumTypeface()
        }
        findViewById<TextView>(R.id.screenSubtitle).setTextColor(palette.textSecondary)
        statusText.setTextColor(palette.textSecondary)
        helpText.setTextColor(palette.textTertiary)
        updateStatusText.setTextColor(palette.textSecondary)
        OutlineStyle.styleInput(inputUrl, this)
        OutlineStyle.styleNeutralButton(addButton, this)
        OutlineStyle.styleNeutralButton(updateButton, this)

        helpText.text = """
            Login passkey: pada Android 14 atau lebih baru, passkey dapat
            disimpan di Bitwarden — tetapkan Bitwarden sebagai provider
            passkey di Pengaturan Android > Sandi, kunci & akun >
            Provider passkey (atau dari menu Bitwarden: Pengaturan >
            Autofill > Manajemen passkey), lalu login dengan passkey di
            halaman masuk. Pada Android di bawah 14, hanya Google Password
            Manager yang tersedia sebagai provider passkey sistem.

            Login email memakai magic link: setelah memasukkan email di
            dalam app, salin URL lengkap dari email Anda lalu gunakan
            tombol "Tempel link masuk" di layar utama.

            Tombol "Baca" membuka mode baca native (daftar koleksi, pohon
            dokumen, pencarian, reader) langsung dari API Outline — butuh
            API key `ol_api_…` dari Settings → API & Apps di web server ini.
        """.trimIndent()

        addButton.setOnClickListener { addServer() }
        updateButton.setOnClickListener {
            val pending = pendingUpdate
            if (pending != null) {
                openReleasePage(pending)
            } else {
                checkForUpdates()
            }
        }
        // Pemeriksaan otomatis sekali saat layar utama dibuat (§15 rancangan).
        checkForUpdates()
    }

    private fun currentVersionName(): String = try {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    private fun checkForUpdates() {
        if (checkingUpdate) return
        checkingUpdate = true
        updateButton.isEnabled = false
        updateStatusText.text = "Memeriksa update di GitHub…"
        Thread {
            val outcome = runCatching { GitHubUpdateClient.fetchLatestRelease() }
            runOnUiThread {
                checkingUpdate = false
                updateButton.isEnabled = true
                outcome.fold(
                    onSuccess = { release ->
                        if (UpdateVersion.isNewer(release.tagName, currentVersionName())) {
                            pendingUpdate = release
                            updateButton.text = "Buka update ${release.tagName}"
                            updateStatusText.text =
                                "Update tersedia: ${release.tagName}" +
                                    if (release.isPrerelease) " (prerelease)" else "" +
                                    " — ketuk tombol di atas untuk membuka halaman rilis."
                        } else {
                            pendingUpdate = null
                            updateButton.text = "Periksa update di GitHub"
                            updateStatusText.text =
                                "App sudah versi terbaru (${currentVersionName()})."
                        }
                    },
                    onFailure = { e ->
                        updateStatusText.text = "Tidak dapat memeriksa update: ${e.message}"
                    }
                )
            }
        }.start()
    }

    private fun openReleasePage(release: GhRelease) {
        val url = release.htmlUrl.ifBlank { release.apkDownloadUrl.orEmpty() }
        if (url.isBlank()) {
            Toast.makeText(this, "URL rilis tidak tersedia", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(this, "Tidak ada aplikasi untuk membuka halaman rilis", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        renderServers()
    }

    private fun renderServers() {
        val servers = store.load()
        serverList.removeAllViews()
        if (servers.isEmpty()) {
            val empty = TextView(this).apply {
                text = "Belum ada server. Tambahkan alamat server Outline Anda di bawah."
                textSize = 14f
            }
            serverList.addView(empty)
            return
        }
        val currentId = store.current()?.id
        servers.forEach { server ->
            val isCurrent = server.id == currentId
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 12, 0, 12)
            }
            val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            labels.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            val rowPalette = OutlineStyle.palette(this)
            labels.addView(TextView(this).apply {
                text = server.origin + if (isCurrent) "  (aktif)" else ""
                textSize = 16f
                setTextColor(rowPalette.textPrimary)
                typeface = OutlineStyle.mediumTypeface()
            })
            labels.addView(TextView(this).apply {
                text = providerSummary(server)
                textSize = 12f
                setTextColor(rowPalette.textSecondary)
            })
            labels.setOnClickListener { openServer(server) }

            val openButton = Button(this).apply {
                text = "Buka"
                OutlineStyle.styleNeutralButton(this, this@ServersActivity)
                textSize = 12f
                setOnClickListener { openServer(server) }
            }
            val readButton = Button(this).apply {
                text = "Baca"
                OutlineStyle.styleNeutralButton(this, this@ServersActivity)
                textSize = 12f
                setOnClickListener { openNativeReader(server) }
            }
            val deleteButton = Button(this).apply {
                text = "Hapus"
                OutlineStyle.styleNeutralButton(this, this@ServersActivity)
                textSize = 12f
                setOnClickListener { confirmDelete(server) }
            }
            row.addView(labels)
            row.addView(openButton)
            row.addView(readButton)
            row.addView(deleteButton)
            serverList.addView(row)
        }
    }

    private fun providerSummary(server: ServerEntry): String {
        if (server.providers.isEmpty()) return "Provider login belum diketahui"
        return "Login: " + server.providers.joinToString(", ") { it.name.ifBlank { it.id } }
    }

    private fun openServer(server: ServerEntry) {
        store.setCurrentId(server.id)
        startActivity(Intent(this, MainActivity::class.java))
    }

    /** Masuk mode baca native (§14): butuh API token tersimpan, selain itu minta token dulu. */
    private fun openNativeReader(server: ServerEntry) {
        if (TokenStore(this).hasToken(server.origin)) {
            store.setCurrentId(server.id)
            startActivity(
                Intent(this, NativeHomeActivity::class.java).apply {
                    putExtra(NativeHomeActivity.EXTRA_ORIGIN, server.origin)
                }
            )
        } else {
            promptApiToken(server)
        }
    }

    /**
     * Minta API key Outline (diawali `ol_api_`) untuk akses baca native.
     * Token divalidasi dengan `auth.info` SEBELUM disimpan (terenkripsi di
     * TokenStore) — tidak pernah di-log. Pembuatan key: web Outline →
     * Settings → API & Apps, disarankan scope baca (`read` /
     * `documents:read` + `collections:read`) dengan masa berlaku.
     */
    private fun promptApiToken(server: ServerEntry) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 0)
        }
        val info = TextView(this).apply {
            text = "Mode baca native memakai API Outline. Buat API key di web Outline " +
                "server ini (Settings → API & Apps, mulai dengan `ol_api_`), disarankan " +
                "scope baca saja, lalu tempel di sini. Token disimpan terenkripsi di perangkat."
            textSize = 13f
        }
        val input = EditText(this).apply {
            hint = "ol_api_…"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        container.addView(info)
        container.addView(input)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Token API — ${server.host}")
            .setView(container)
            .setPositiveButton("Simpan & periksa", null)
            .setNegativeButton("Batal", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val token = input.text.toString().trim()
                if (!token.startsWith("ol_api_")) {
                    Toast.makeText(this, "Token harus diawali ol_api_ (API key Outline).", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                Thread {
                    val outcome = runCatching {
                        OutlineApiClient(server.origin) { token }.authInfoName()
                    }
                    runOnUiThread {
                        outcome.fold(
                            onSuccess = { userName ->
                                TokenStore(this).save(server.origin, token)
                                input.text.clear()
                                dialog.dismiss()
                                Toast.makeText(
                                    this,
                                    "Token tersimpan (masuk sebagai $userName)",
                                    Toast.LENGTH_LONG
                                ).show()
                                openNativeReader(server)
                            },
                            onFailure = { e ->
                                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                                Toast.makeText(this, "Token ditolak: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        )
                    }
                }.start()
            }
        }
        dialog.show()
    }

    private fun confirmDelete(server: ServerEntry) {
        AlertDialog.Builder(this)
            .setTitle("Hapus server?")
            .setMessage(
                "${server.origin}\n\nCookie/sesi untuk server ini ikut dihapus " +
                    "(sesi server lain ikut terhapus karena cookie jar WebView tunggal)."
            )
            .setPositiveButton("Hapus") { _, _ ->
                store.remove(server.id)
                TokenStore(this).delete(server.origin)
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                renderServers()
                Toast.makeText(this, "Server dihapus", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun addServer() {
        val raw = inputUrl.text.toString()
        val normalized = when (val r = UrlRules.normalizeServerUrl(raw)) {
            is UrlRules.NormalizeResult.Ok -> r
            is UrlRules.NormalizeResult.Error -> {
                statusText.text = r.message
                statusText.visibility = View.VISIBLE
                return
            }
        }
        addButton.isEnabled = false
        statusText.text = "Memeriksa ${normalized.origin} …"
        statusText.visibility = View.VISIBLE

        Thread {
            val outcome = runCatching {
                AuthConfigClient.probe(normalized.origin)
            }
            runOnUiThread {
                addButton.isEnabled = true
                outcome.fold(
                    onSuccess = { probe ->
                        val entry = ServerEntry(
                            origin = normalized.origin,
                            host = normalized.host,
                            providers = probe.providers,
                            fileHosts = probe.fileHosts
                        )
                        store.upsert(entry)
                        inputUrl.text.clear()
                        renderServers()
                        statusText.text =
                            "Ditambahkan: ${entry.origin}\n" + providerSummary(entry) +
                                "\n" + loginHint(entry)
                    },
                    onFailure = { e ->
                        statusText.text = "Gagal memeriksa server: ${e.message}"
                    }
                )
            }
        }.start()
    }

    private fun loginHint(server: ServerEntry): String {
        val hints = mutableListOf<String>()
        if (server.hasProvider("email")) {
            hints += "Email: pakai tombol \"Tempel link masuk\" setelah menerima magic link."
        }
        if (server.hasProvider("passkeys")) {
            hints += "Passkey: ketuk login passkey di halaman masuk — provider (Bitwarden/Google) dipilih sistem Android."
        }
        if (server.hasProvider("google")) {
            hints += "Google: login Google di dalam WebView bisa ditolak Google; bila gagal, gunakan provider lain di server ini."
        }
        if (hints.isEmpty() && server.providers.isNotEmpty()) {
            hints += "Login lewat tombol provider di halaman masuk server."
        }
        return hints.joinToString("\n")
    }
}
