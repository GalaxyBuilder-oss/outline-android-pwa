package my.id.gbuilder.outline

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.io.File

/**
 * Layar native read-first (§14 jalur B): beranda koleksi + pencarian,
 * pohon dokumen satu koleksi, dan reader ProseMirror dengan fallback cache
 * offline. Pengeditan kaya tetap lewat MainActivity (WebView) — tombol
 * "Editor web" di reader. Semua UI dibuat programatik (tanpa layout XML)
 * agar konsisten dengan pola ServersActivity.
 */

private fun AppCompatActivity.runAsync(work: () -> Unit) {
    Thread {
        try {
            work()
        } catch (e: Exception) {
            runOnUiThread {
                android.widget.Toast.makeText(this, "Gagal: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }.start()
}

private fun verticalRoot(activity: AppCompatActivity): LinearLayout =
    LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(48, 40, 48, 40)
        // Latar mengikuti tema web Outline (putih di light, almostBlack di dark).
        setBackgroundColor(OutlineStyle.palette(activity).background)
    }

private fun titleText(activity: AppCompatActivity, text: String, size: Float = 22f): TextView =
    TextView(activity).apply {
        this.text = text
        textSize = size
        setTextColor(OutlineStyle.palette(activity).textPrimary)
        typeface = OutlineStyle.mediumTypeface()
        setPadding(0, 0, 0, 12)
    }

private fun bodyText(activity: AppCompatActivity, text: String = ""): TextView =
    TextView(activity).apply {
        this.text = text
        textSize = 14f
        setTextColor(OutlineStyle.palette(activity).textSecondary)
        setPadding(0, 4, 0, 4)
    }

private fun rowButton(
    activity: AppCompatActivity,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit
): LinearLayout {
    val row = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 20, 0, 20)
        isClickable = true
        setOnClickListener { onClick() }
    }
    row.addView(TextView(activity).apply {
        this.text = title
        textSize = 16f
        setTextColor(OutlineStyle.palette(activity).textPrimary)
        typeface = OutlineStyle.mediumTypeface()
    })
    if (!subtitle.isNullOrBlank()) {
        row.addView(bodyText(activity, subtitle).apply { textSize = 12f })
    }
    row.addView(OutlineStyle.dividerView(activity))
    return row
}

private fun scrollColumn(activity: AppCompatActivity): Pair<ScrollView, LinearLayout> {
    val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    val scroll = ScrollView(activity).apply { addView(column) }
    scroll.layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
    )
    return scroll to column
}

private fun serverEntryFor(activity: AppCompatActivity, origin: String): ServerEntry? =
    ServerStore(activity).load().firstOrNull { it.origin == origin }

private fun apiClientFor(activity: AppCompatActivity, origin: String): OutlineApiClient {
    val tokens = TokenStore(activity)
    return OutlineApiClient(origin) { tokens.load(origin) }
}

class NativeHomeActivity : AppCompatActivity() {

    private lateinit var origin: String
    private lateinit var status: TextView
    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        origin = intent.getStringExtra(EXTRA_ORIGIN).orEmpty()
        val entry = serverEntryFor(this, origin)
        if (entry == null || !TokenStore(this).hasToken(origin)) {
            finish()
            return
        }
        val root = verticalRoot(this)
        root.addView(titleText(this, entry.host))
        status = bodyText(this, "Memuat…")
        root.addView(status)

        val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val queryInput = EditText(this).apply {
            hint = "Cari dokumen…"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            OutlineStyle.styleInput(this, this@NativeHomeActivity)
        }
        val searchButton = Button(this).apply {
            text = "Cari"
            OutlineStyle.styleNeutralButton(this, this@NativeHomeActivity)
        }
        searchRow.addView(queryInput)
        searchRow.addView(searchButton)
        root.addView(searchRow)

        val (scroll, column) = scrollColumn(this)
        content = column
        root.addView(scroll)

        val webButton = Button(this).apply {
            text = "Buka versi web / editor"
            OutlineStyle.styleNeutralButton(this, this@NativeHomeActivity)
        }
        webButton.setOnClickListener {
            ServerStore(this@NativeHomeActivity).setCurrentId(entry.id)
            startActivity(Intent(this@NativeHomeActivity, MainActivity::class.java))
            finish()
        }
        root.addView(webButton)
        setContentView(root)

        searchButton.setOnClickListener {
            val q = queryInput.text.toString().trim()
            if (q.isNotBlank()) runSearch(q)
        }

        loadCollections()
    }

    private fun loadCollections() {
        status.text = "Memuat koleksi…"
        runAsync {
            val collections = apiClientFor(this, origin).listCollections()
            runOnUiThread {
                content.removeAllViews()
                if (collections.isEmpty()) {
                    content.addView(bodyText(this, "Tidak ada koleksi yang bisa dibaca token ini."))
                }
                collections.forEach { c ->
                    content.addView(rowButton(this, c.name, c.description) {
                        startActivity(
                            Intent(this, NativeTreeActivity::class.java).apply {
                                putExtra(NativeTreeActivity.EXTRA_ORIGIN, origin)
                                putExtra(NativeTreeActivity.EXTRA_COLLECTION_ID, c.id)
                                putExtra(NativeTreeActivity.EXTRA_COLLECTION_NAME, c.name)
                            }
                        )
                    })
                }
                status.text = "${collections.size} koleksi — ketuk untuk membuka pohon dokumen."
            }
        }
    }

    private fun runSearch(query: String) {
        status.text = "Mencari \"$query\"…"
        runAsync {
            val hits = apiClientFor(this, origin).search(query)
            runOnUiThread {
                content.removeAllViews()
                status.text = "${hits.size} hasil untuk \"$query\""
                if (hits.isEmpty()) {
                    content.addView(bodyText(this, "Tidak ada hasil."))
                }
                hits.forEach { hit ->
                    content.addView(rowButton(this, hit.title, cleanSnippet(hit.context)) {
                        openReader(hit.id)
                    })
                }
            }
        }
    }

    private fun openReader(documentId: String) {
        startActivity(
            Intent(this, NativeReaderActivity::class.java).apply {
                putExtra(NativeReaderActivity.EXTRA_ORIGIN, origin)
                putExtra(NativeReaderActivity.EXTRA_DOCUMENT_ID, documentId)
            }
        )
    }

    private fun cleanSnippet(context: String): String =
        context.replace(Regex("<[^>]+>"), "")
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'")
            .replace(Regex("\\s+"), " ").trim()

    companion object {
        const val EXTRA_ORIGIN = "origin"
    }
}

class NativeTreeActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val origin = intent.getStringExtra(EXTRA_ORIGIN).orEmpty()
        val collectionId = intent.getStringExtra(EXTRA_COLLECTION_ID).orEmpty()
        val collectionName = intent.getStringExtra(EXTRA_COLLECTION_NAME) ?: "Koleksi"

        val root = verticalRoot(this)
        root.addView(titleText(this, collectionName, 20f))
        val status = bodyText(this, "Memuat pohon dokumen…")
        root.addView(status)
        val (scroll, column) = scrollColumn(this)
        root.addView(scroll)
        setContentView(root)

        fun addNodes(nodes: List<ApiNavNode>, depth: Int) {
            nodes.forEach { node ->
                val row = rowButton(this, node.title) {
                    startActivity(
                        Intent(this, NativeReaderActivity::class.java).apply {
                            putExtra(NativeReaderActivity.EXTRA_ORIGIN, origin)
                            putExtra(NativeReaderActivity.EXTRA_DOCUMENT_ID, node.id)
                        }
                    )
                }
                row.setPadding(16 + depth * 36, 20, 0, 20)
                column.addView(row)
                addNodes(node.children, depth + 1)
            }
        }

        runAsync {
            val tree = apiClientFor(this, origin).collectionTree(collectionId)
            runOnUiThread {
                column.removeAllViews()
                addNodes(tree, 0)
                status.text = if (tree.isEmpty()) "Koleksi ini kosong." else "Ketuk dokumen untuk membaca."
            }
        }
    }

    companion object {
        const val EXTRA_ORIGIN = "origin"
        const val EXTRA_COLLECTION_ID = "collection_id"
        const val EXTRA_COLLECTION_NAME = "collection_name"
    }
}

class NativeReaderActivity : AppCompatActivity() {

    private lateinit var origin: String
    private lateinit var documentId: String
    private lateinit var titleView: TextView
    private lateinit var metaView: TextView
    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        origin = intent.getStringExtra(EXTRA_ORIGIN).orEmpty()
        documentId = intent.getStringExtra(EXTRA_DOCUMENT_ID).orEmpty()

        val root = verticalRoot(this)
        titleView = titleText(this, "Memuat…")
        root.addView(titleView)
        metaView = bodyText(this).apply {
            setTextColor(OutlineStyle.palette(this@NativeReaderActivity).textTertiary)
        }
        root.addView(metaView)

        val buttonRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val reloadButton = Button(this).apply {
            text = "Muat ulang"
            OutlineStyle.styleNeutralButton(this, this@NativeReaderActivity)
        }
        reloadButton.setOnClickListener { loadDocument() }
        val editorButton = Button(this).apply {
            text = "Buka di editor web"
            OutlineStyle.styleNeutralButton(this, this@NativeReaderActivity)
        }
        editorButton.setOnClickListener {
            serverEntryFor(this, origin)?.let { entry ->
                ServerStore(this).setCurrentId(entry.id)
                startActivity(Intent(this, MainActivity::class.java))
                finish()
            }
        }
        buttonRow.addView(reloadButton)
        buttonRow.addView(editorButton)
        root.addView(buttonRow)

        val (scroll, column) = scrollColumn(this)
        content = column
        root.addView(scroll)
        setContentView(root)

        loadDocument()
    }

    private data class LoadedDoc(
        val title: String,
        val meta: String,
        val body: JSONObject,
        val fromCache: Boolean
    )

    private fun cacheFile(): File {
        val safeId = documentId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(cacheDir, "doc-$safeId.json")
    }

    private fun loadDocument() {
        metaView.text = "Memuat…"
        runAsync {
            val loaded = try {
                val doc = apiClientFor(this, origin).documentInfo(documentId)
                val payload = JSONObject().apply {
                    put("title", doc.title)
                    put("meta", docMeta(doc.updatedByName, doc.updatedAt))
                    put("body", doc.body)
                }
                runCatching { cacheFile().writeText(payload.toString()) }
                LoadedDoc(doc.title, docMeta(doc.updatedByName, doc.updatedAt), doc.body, fromCache = false)
            } catch (e: Exception) {
                val cached = runCatching {
                    val payload = JSONObject(cacheFile().readText())
                    LoadedDoc(
                        title = payload.optString("title"),
                        meta = payload.optString("meta"),
                        body = payload.getJSONObject("body"),
                        fromCache = true
                    )
                }.getOrNull()
                if (cached != null) cached else throw e
            }
            runOnUiThread {
                titleView.text = loaded.title
                metaView.text = if (loaded.fromCache) {
                    "${loaded.meta}\n(koneksi gagal — menampilkan cache offline)"
                } else {
                    loaded.meta
                }
                ProseMirrorRenderer.renderInto(this, content, loaded.body) { src ->
                    apiClientFor(this, origin).resolveAttachmentUrl(src)
                }
            }
        }
    }

    private fun docMeta(updatedBy: String?, updatedAt: String?): String =
        listOfNotNull(
            updatedBy?.let { "diperbarui oleh $it" },
            updatedAt?.let { "pada ${it.replace("T", " ").take(16)}" }
        ).joinToString(" ")

    companion object {
        const val EXTRA_ORIGIN = "origin"
        const val EXTRA_DOCUMENT_ID = "document_id"
    }
}
