package my.id.gbuilder.outline

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Renderer ProseMirror JSON -> LinearLayout untuk native reader (§14.2).
 * Mencakup node umum Outline: paragraph, heading, list (bullet/ordered/
 * checkbox), code_block, blockquote, horizontal_rule, table (fallback teks),
 * image (dimuat nyata bila [imageUrlResolver] diberikan — resolver berjalan
 * di background thread), mention/emoji inline. Fidelity penuh untuk embed
 * dinamis/math/diagram adalah pekerjaan lanjutan.
 */
object ProseMirrorRenderer {

    fun renderInto(
        context: Context,
        container: LinearLayout,
        root: JSONObject,
        imageUrlResolver: ((String) -> String)? = null
    ) {
        container.removeAllViews()
        renderBlockChildren(context, container, root, imageUrlResolver)
    }

    private fun renderBlockChildren(
        context: Context,
        container: LinearLayout,
        node: JSONObject,
        resolver: ((String) -> String)?
    ) {
        val content = node.optJSONArray("content") ?: return
        for (i in 0 until content.length()) {
            val child = content.optJSONObject(i) ?: continue
            renderBlock(context, container, child, resolver)
        }
    }

    private fun renderBlock(
        context: Context,
        container: LinearLayout,
        node: JSONObject,
        resolver: ((String) -> String)?
    ) {
        when (node.optString("type")) {
            "paragraph" -> {
                container.addView(textView(context, inlineText(context, node), 16f))
                // Gambar yang tertanam di dalam paragraf dirender sesudah teksnya.
                collectImages(node).forEach { (src, alt) ->
                    renderImage(context, container, src, alt, resolver)
                }
            }
            "heading" -> {
                val level = node.optJSONObject("attrs")?.optInt("level", 1) ?: 1
                val size = when (level) {
                    1 -> 24f; 2 -> 21f; 3 -> 18f; else -> 16f
                }
                container.addView(
                    textView(context, inlineText(context, node), size, bold = true).apply {
                        setPadding(0, 20, 0, 6)
                    }
                )
            }
            "bullet_list", "ordered_list", "checkbox_list" -> renderList(
                context, container, node, ordered = node.optString("type") == "ordered_list", resolver
            )
            "code_block", "code_fence" -> {
                val code = textContent(node)
                val lang = node.optJSONObject("attrs")?.optString("language").orEmpty()
                val p = OutlineStyle.palette(context)
                container.addView(textView(context, code, 13f, monospace = true).apply {
                    background = OutlineStyle.roundedBackground(context, p.codeBackground, p.codeBorder, 6f)
                    setPadding(16, 12, 16, 12)
                    contentDescription = if (lang.isNotBlank()) "Kode $lang" else null
                })
                spacer(context, container, 8)
            }
            "blockquote" -> {
                // Bar kiri slateLight khas tema web (token `quote`).
                val p = OutlineStyle.palette(context)
                val density = context.resources.displayMetrics.density
                val wrapper = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 8, 0, 8)
                }
                val bar = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams((3 * density).toInt().coerceAtLeast(2), LinearLayout.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(p.quoteBar)
                }
                val box = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    setPadding((12 * density).toInt(), 0, 0, 0)
                }
                renderBlockChildren(context, box, node, resolver)
                box.childrenTextViews().forEach { it.setTextColor(p.textSecondary) }
                wrapper.addView(bar)
                wrapper.addView(box)
                container.addView(wrapper)
                spacer(context, container, 4)
            }
            "horizontal_rule" -> {
                val line = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 2
                    ).apply { setMargins(0, 16, 0, 16) }
                    setBackgroundColor(OutlineStyle.palette(context).divider)
                }
                container.addView(line)
            }
            "image" -> {
                val attrs = node.optJSONObject("attrs") ?: JSONObject()
                renderImage(
                    context, container,
                    src = attrs.optString("src"),
                    alt = attrs.optString("alt"),
                    resolver = resolver
                )
            }
            "table" -> renderTable(context, container, node)
            else -> {
                if (node.has("content")) {
                    renderBlockChildren(context, container, node, resolver)
                } else if (node.has("text")) {
                    container.addView(textView(context, inlineText(context, node), 16f))
                }
            }
        }
    }

    private fun renderList(
        context: Context,
        container: LinearLayout,
        listNode: JSONObject,
        ordered: Boolean,
        resolver: ((String) -> String)?
    ) {
        val items = listNode.optJSONArray("content") ?: return
        var index = listNode.optJSONObject("attrs")?.optInt("order", 1) ?: 1
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val isCheckbox = item.optString("type") == "checkbox_item"
            val checked = item.optJSONObject("attrs")?.optBoolean("checked", false) ?: false
            val prefix = when {
                isCheckbox -> if (checked) "☑ " else "☐ "
                ordered -> "${index++}. "
                else -> "• "
            }
            val first = firstChild(item)
            if (first != null) {
                val tv = textView(context, prefix, 16f)
                tv.append(inlineText(context, first))
                tv.setPadding(12, 4, 0, 4)
                container.addView(tv)
                renderRemainingBlocks(context, container, item, skipFirst = true, resolver)
                collectImages(item).forEach { (src, alt) ->
                    renderImage(context, container, src, alt, resolver)
                }
            } else {
                val tv = textView(context, prefix + textContent(item).trim(), 16f)
                tv.setPadding(12, 4, 0, 4)
                container.addView(tv)
            }
        }
    }

    private fun firstChild(item: JSONObject): JSONObject? {
        val content = item.optJSONArray("content") ?: return null
        for (i in 0 until content.length()) {
            content.optJSONObject(i)?.let { return it }
        }
        return null
    }

    private fun renderRemainingBlocks(
        context: Context,
        container: LinearLayout,
        item: JSONObject,
        skipFirst: Boolean,
        resolver: ((String) -> String)?
    ) {
        val content = item.optJSONArray("content") ?: return
        val start = if (skipFirst) 1 else 0
        for (i in start until content.length()) {
            content.optJSONObject(i)?.let { renderBlock(context, container, it, resolver) }
        }
    }

    private fun renderTable(context: Context, container: LinearLayout, tableNode: JSONObject) {
        val rows = tableNode.optJSONArray("content") ?: return
        for (r in 0 until rows.length()) {
            val row = rows.optJSONObject(r) ?: continue
            val cells = row.optJSONArray("content") ?: continue
            val texts = mutableListOf<String>()
            for (c in 0 until cells.length()) {
                val cell = cells.optJSONObject(c) ?: continue
                texts += textContent(cell).trim().replace("\n", " ")
            }
            if (texts.isNotEmpty()) {
                container.addView(
                    textView(context, texts.joinToString("  |  "), 13f, monospace = true).apply {
                        setPadding(0, 6, 0, 6)
                    }
                )
            }
        }
    }

    /** Kumpulkan semua node image (src, alt) di sub-pohon, untuk dirender sebagai blok. */
    private fun collectImages(node: JSONObject): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        fun walk(n: JSONObject) {
            if (n.optString("type") == "image") {
                val attrs = n.optJSONObject("attrs") ?: JSONObject()
                val src = attrs.optString("src")
                if (src.isNotBlank()) out += src to attrs.optString("alt")
                return
            }
            val content = n.optJSONArray("content") ?: return
            for (i in 0 until content.length()) {
                content.optJSONObject(i)?.let { walk(it) }
            }
        }
        walk(node)
        return out
    }

    private fun renderImage(
        context: Context,
        container: LinearLayout,
        src: String,
        alt: String,
        resolver: ((String) -> String)?
    ) {
        val captionLabel = alt.ifBlank { "tanpa keterangan" }
        if (src.isBlank() || resolver == null) {
            container.addView(
                textView(context, "[Gambar: $captionLabel]", 13f).apply {
                    setTextColor(OutlineStyle.palette(context).textTertiary)
                }
            )
            return
        }
        val imageView = ImageView(context).apply {
            adjustViewBounds = true
            setPadding(0, 8, 0, 4)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val caption = textView(context, "Memuat gambar… $captionLabel", 12f).apply {
            setTextColor(OutlineStyle.palette(context).textTertiary)
        }
        container.addView(imageView)
        container.addView(caption)

        Thread {
            val bitmap: Bitmap? = try {
                val resolved = resolver(src)
                loadBitmap(resolved)
            } catch (e: Exception) {
                null
            }
            container.post {
                val act = context as? Activity
                if (act != null && (act.isFinishing || act.isDestroyed)) return@post
                if (bitmap != null) {
                    imageView.setImageBitmap(bitmap)
                    caption.text = captionLabel
                } else {
                    caption.text = "[Gambar gagal dimuat: $captionLabel]"
                    imageView.visibility = View.GONE
                }
            }
        }.start()
    }

    private fun loadBitmap(url: String): Bitmap? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "OutlineAndroidWrapper/1.0")
        }
        if (conn.responseCode !in 200..299) return null
        return conn.inputStream.use { BitmapFactory.decodeStream(it) }
    }

    /** Teks inline dengan span untuk marks (strong/em/code/link/strike/highlight). */
    private fun inlineText(context: Context, node: JSONObject): CharSequence {
        val sb = SpannableStringBuilder()
        appendInline(context, sb, node)
        return sb
    }

    private fun appendInline(context: Context, sb: SpannableStringBuilder, node: JSONObject) {
        when (node.optString("type")) {
            "text" -> {
                val start = sb.length
                sb.append(node.optString("text"))
                applyMarks(context, sb, start, sb.length, node.optJSONArray("marks"))
            }
            "hard_break", "br" -> sb.append("\n")
            "mention" -> {
                val label = node.optJSONObject("attrs")?.optString("label").orEmpty()
                sb.append(if (label.isNotBlank()) "@$label" else "@seseorang")
            }
            "emoji" -> {
                val name = node.optJSONObject("attrs")?.optString("data-name").orEmpty()
                sb.append(":$name:")
            }
            // Node image di dalam paragraf dilewati di sini; ia dirender
            // sebagai blok sesudah paragraf (lihat renderBlock/paragraph).
            "image" -> Unit
            else -> {
                val content = node.optJSONArray("content") ?: return
                for (i in 0 until content.length()) {
                    content.optJSONObject(i)?.let { appendInline(context, sb, it) }
                }
            }
        }
    }

    private fun applyMarks(
        context: Context,
        sb: SpannableStringBuilder,
        start: Int,
        end: Int,
        marks: JSONArray?
    ) {
        if (marks == null || start >= end) return
        val p = OutlineStyle.palette(context)
        for (i in 0 until marks.length()) {
            val mark = marks.optJSONObject(i) ?: continue
            when (mark.optString("type")) {
                "strong" -> sb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "em" -> sb.setSpan(StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "code_inline" -> {
                    sb.setSpan(TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(BackgroundColorSpan(p.codeBackground), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                "strikethrough" -> sb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "underline" -> sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "link" -> {
                    sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(
                        android.text.style.ForegroundColorSpan(p.accent),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
                "highlight" -> {
                    sb.setSpan(BackgroundColorSpan(p.highlight), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(
                        android.text.style.ForegroundColorSpan(Color.parseColor("#111319")),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }
        }
    }

    /** Gabungan semua teks keturunan (untuk code block, sel tabel, fallback). */
    private fun textContent(node: JSONObject): String {
        val sb = StringBuilder()
        fun walk(n: JSONObject) {
            if (n.has("text")) sb.append(n.optString("text"))
            val content = n.optJSONArray("content") ?: return
            for (i in 0 until content.length()) {
                content.optJSONObject(i)?.let { walk(it) }
            }
            val t = n.optString("type")
            if (t == "paragraph" || t == "heading") sb.append("\n")
        }
        walk(node)
        return sb.toString().trim()
    }

    private fun textView(
        context: Context,
        text: CharSequence,
        sizeSp: Float,
        bold: Boolean = false,
        monospace: Boolean = false
    ): TextView = TextView(context).apply {
        this.text = text
        textSize = sizeSp
        val p = OutlineStyle.palette(context)
        setTextColor(if (monospace) p.codeText else p.textPrimary)
        if (monospace) typeface = Typeface.MONOSPACE
        if (bold) setTypeface(OutlineStyle.mediumTypeface(), Typeface.BOLD)
        setPadding(0, 4, 0, 10)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    private fun spacer(context: Context, container: LinearLayout, dpHeight: Int) {
        val density = context.resources.displayMetrics.density
        container.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (dpHeight * density).toInt()
            )
        })
    }

    private fun LinearLayout.childrenTextViews(): List<TextView> =
        (0 until childCount).mapNotNull { getChildAt(it) as? TextView }
}
