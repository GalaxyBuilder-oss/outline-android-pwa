package my.id.gbuilder.outline

import android.content.Context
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
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/**
 * Renderer ProseMirror JSON -> LinearLayout TextView untuk native reader
 * (jalur read-first, §14.2). Mencakup node yang umum di Outline:
 * paragraph, heading, list (bullet/ordered/checkbox), code_block, blockquote,
 * horizontal_rule, table (fallback teks), image (placeholder), mention/emoji.
 * Node tak dikenal: anak-anaknya tetap dirender bila ada.
 * Fidelity penuh (embed dinamis, gambar in-line, math, diagram) adalah
 * pekerjaan lanjutan — lihat §14.2.
 */
object ProseMirrorRenderer {

    fun renderInto(context: Context, container: LinearLayout, root: JSONObject) {
        container.removeAllViews()
        renderBlockChildren(context, container, root)
    }

    private fun renderBlockChildren(context: Context, container: LinearLayout, node: JSONObject) {
        val content = node.optJSONArray("content") ?: return
        for (i in 0 until content.length()) {
            val child = content.optJSONObject(i) ?: continue
            renderBlock(context, container, child)
        }
    }

    private fun renderBlock(context: Context, container: LinearLayout, node: JSONObject) {
        when (node.optString("type")) {
            "paragraph" -> container.addView(textView(context, inlineText(node), 16f))
            "heading" -> {
                val level = node.optJSONObject("attrs")?.optInt("level", 1) ?: 1
                val size = when (level) {
                    1 -> 24f; 2 -> 21f; 3 -> 18f; else -> 16f
                }
                container.addView(
                    textView(context, inlineText(node), size, bold = true).apply {
                        setPadding(0, 20, 0, 6)
                    }
                )
            }
            "bullet_list", "ordered_list", "checkbox_list" -> renderList(
                context, container, node, ordered = node.optString("type") == "ordered_list"
            )
            "code_block", "code_fence" -> {
                val code = textContent(node)
                val lang = node.optJSONObject("attrs")?.optString("language").orEmpty()
                container.addView(textView(context, code, 13f, monospace = true).apply {
                    setBackgroundColor(Color.parseColor("#F3F4F6"))
                    setPadding(16, 12, 16, 12)
                    val padBottom = 12
                    setPadding(16, 12, 16, padBottom)
                    contentDescription = if (lang.isNotBlank()) "Kode $lang" else null
                })
                spacer(context, container, 8)
            }
            "blockquote" -> {
                val box = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(24, 8, 0, 8)
                }
                renderBlockChildren(context, box, node)
                box.childrenTextViews().forEach { it.setTextColor(Color.DKGRAY) }
                container.addView(box)
                spacer(context, container, 4)
            }
            "horizontal_rule" -> {
                val line = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 2
                    ).apply { setMargins(0, 16, 0, 16) }
                    setBackgroundColor(Color.parseColor("#E5E7EB"))
                }
                container.addView(line)
            }
            "image" -> {
                val attrs = node.optJSONObject("attrs") ?: JSONObject()
                val alt = attrs.optString("alt").ifBlank { "tanpa keterangan" }
                container.addView(
                    textView(context, "[Gambar: $alt — buka di editor web untuk melihat]", 13f).apply {
                        setTextColor(Color.GRAY)
                    }
                )
                spacer(context, container, 6)
            }
            "table" -> renderTable(context, container, node)
            else -> {
                // Node tak dikenal: render anak-anaknya agar teks tidak hilang.
                if (node.has("content")) {
                    renderBlockChildren(context, container, node)
                } else if (node.has("text")) {
                    container.addView(textView(context, inlineText(node), 16f))
                }
            }
        }
    }

    private fun renderList(
        context: Context,
        container: LinearLayout,
        listNode: JSONObject,
        ordered: Boolean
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
            val firstPara = firstParagraph(item)
            if (firstPara != null) {
                val tv = textView(context, prefix, 16f)
                tv.append(inlineText(firstPara))
                tv.setPadding(12, 4, 0, 4)
                container.addView(tv)
                // Paragraf berikutnya dalam item yang sama (jarang) dirender biasa.
                renderRemainingBlocks(context, container, item, skipFirst = true)
            } else {
                val tv = textView(context, prefix + textContent(item).trim(), 16f)
                tv.setPadding(12, 4, 0, 4)
                container.addView(tv)
            }
        }
    }

    private fun firstParagraph(item: JSONObject): JSONObject? {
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
        skipFirst: Boolean
    ) {
        val content = item.optJSONArray("content") ?: return
        val start = if (skipFirst) 1 else 0
        for (i in start until content.length()) {
            content.optJSONObject(i)?.let { renderBlock(context, container, it) }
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

    /** Teks inline dengan span untuk marks (strong/em/code/link/strike/highlight). */
    private fun inlineText(node: JSONObject): CharSequence {
        val sb = SpannableStringBuilder()
        appendInline(sb, node)
        return sb
    }

    private fun appendInline(sb: SpannableStringBuilder, node: JSONObject) {
        val type = node.optString("type")
        when (type) {
            "text" -> {
                val start = sb.length
                sb.append(node.optString("text"))
                applyMarks(sb, start, sb.length, node.optJSONArray("marks"))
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
            else -> {
                val content = node.optJSONArray("content") ?: return
                for (i in 0 until content.length()) {
                    content.optJSONObject(i)?.let { appendInline(sb, it) }
                }
            }
        }
    }

    private fun applyMarks(sb: SpannableStringBuilder, start: Int, end: Int, marks: JSONArray?) {
        if (marks == null || start >= end) return
        for (i in 0 until marks.length()) {
            val mark = marks.optJSONObject(i) ?: continue
            when (mark.optString("type")) {
                "strong" -> sb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "em" -> sb.setSpan(StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "code_inline" -> {
                    sb.setSpan(TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(BackgroundColorSpan(Color.parseColor("#F3F4F6")), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                "strikethrough" -> sb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "underline", "link" -> sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "highlight" -> sb.setSpan(BackgroundColorSpan(Color.parseColor("#FEF08A")), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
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
        if (monospace) typeface = Typeface.MONOSPACE
        if (bold) setTypeface(typeface, Typeface.BOLD)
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
