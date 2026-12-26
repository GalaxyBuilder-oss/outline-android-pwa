package my.id.gbuilder.outline

import android.content.Intent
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_servers)
        store = ServerStore(this)

        serverList = findViewById(R.id.serverList)
        inputUrl = findViewById(R.id.inputUrl)
        statusText = findViewById(R.id.statusText)
        addButton = findViewById(R.id.addButton)
        helpText = findViewById(R.id.helpText)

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
        """.trimIndent()

        addButton.setOnClickListener { addServer() }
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
            labels.addView(TextView(this).apply {
                text = server.origin + if (isCurrent) "  (aktif)" else ""
                textSize = 16f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            labels.addView(TextView(this).apply {
                text = providerSummary(server)
                textSize = 12f
            })
            labels.setOnClickListener { openServer(server) }

            val openButton = Button(this).apply {
                text = "Buka"
                setOnClickListener { openServer(server) }
            }
            val deleteButton = Button(this).apply {
                text = "Hapus"
                setOnClickListener { confirmDelete(server) }
            }
            row.addView(labels)
            row.addView(openButton)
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

    private fun confirmDelete(server: ServerEntry) {
        AlertDialog.Builder(this)
            .setTitle("Hapus server?")
            .setMessage(
                "${server.origin}\n\nCookie/sesi untuk server ini ikut dihapus " +
                    "(sesi server lain ikut terhapus karena cookie jar WebView tunggal)."
            )
            .setPositiveButton("Hapus") { _, _ ->
                store.remove(server.id)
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
