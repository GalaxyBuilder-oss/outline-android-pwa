package my.id.gbuilder.outline

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ApiCollection(val id: String, val name: String, val description: String?)

data class ApiNavNode(
    val id: String,
    val title: String,
    val children: List<ApiNavNode> = emptyList()
)

data class ApiSearchHit(val id: String, val title: String, val context: String)

data class ApiDocument(
    val id: String,
    val title: String,
    val updatedAt: String?,
    val updatedByName: String?,
    /** Body dokumen sebagai ProseMirror JSON (header x-api-version: 3). */
    val body: JSONObject,
    val revision: Int?
)

class ApiException(
    val status: Int,
    message: String
) : Exception(message) {
    val isUnauthorized: Boolean get() = status == 401
}

/**
 * Klien API Outline untuk jalur native read-first (§14 rancangan).
 * Outline memakai RPC-style: setiap metode adalah POST JSON ke
 * `/api/<metode>` dengan `Authorization: Bearer <token>`.
 * Fungsi-fungsi di sini blocking — panggil dari background thread.
 */
class OutlineApiClient(
    private val origin: String,
    private val tokenProvider: () -> String?
) {

    private fun call(
        method: String,
        body: JSONObject = JSONObject(),
        extraHeaders: Map<String, String> = emptyMap()
    ): JSONObject {
        val token = tokenProvider() ?: throw ApiException(401, "Token API belum disimpan untuk server ini.")
        val conn = (URL("$origin/api/$method").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("User-Agent", USER_AGENT)
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val status = conn.responseCode
        val text = readBody(conn, status)

        if (status in 300..399) {
            // API Outline tidak pernah redirect; redirect berarti ada proxy/SSO
            // di depan server yang menjawab, bukan Outline (lihat Inkharbor).
            throw ApiException(
                status,
                "Server mengalihkan request (HTTP $status), bukan jawaban API Outline. " +
                    "Periksa alamat server / proxy di depannya."
            )
        }
        val json = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw ApiException(status, "Server menjawab bukan JSON (HTTP $status).")
        }
        if (status !in 200..299) {
            throw ApiException(status, json.optString("message").ifBlank { "HTTP $status" })
        }
        if (json.has("error")) {
            throw ApiException(status, json.optString("message").ifBlank { "Error API Outline" })
        }
        return json
    }

    /** Validasi token sekaligus mendapatkan identitas user (untuk dialog token). */
    fun authInfoName(): String {
        val data = call("auth.info").optJSONObject("data")
            ?: throw ApiException(0, "Respons auth.info tidak berisi data user.")
        val user = data.optJSONObject("user") ?: throw ApiException(0, "Data user kosong.")
        return user.optString("name").ifBlank { user.optString("email") }
    }

    fun listCollections(): List<ApiCollection> {
        val all = mutableListOf<ApiCollection>()
        var offset = 0
        while (true) {
            val body = JSONObject().apply {
                put("limit", PAGE_SIZE)
                put("offset", offset)
            }
            val data = call("collections.list", body).optJSONArray("data") ?: JSONArray()
            for (i in 0 until data.length()) {
                val c = data.optJSONObject(i) ?: continue
                all += ApiCollection(
                    id = c.optString("id"),
                    name = c.optString("name").ifBlank { "(tanpa nama)" },
                    description = c.optString("description").takeIf { it.isNotBlank() }
                )
            }
            if (data.length() < PAGE_SIZE) return all
            offset += PAGE_SIZE
        }
    }

    fun collectionTree(collectionId: String): List<ApiNavNode> {
        val body = JSONObject().apply { put("id", collectionId) }
        val data = call("collections.documents", body).optJSONArray("data") ?: JSONArray()
        return parseNodes(data)
    }

    private fun parseNodes(arr: JSONArray): List<ApiNavNode> {
        val result = mutableListOf<ApiNavNode>()
        for (i in 0 until arr.length()) {
            val n = arr.optJSONObject(i) ?: continue
            result += ApiNavNode(
                id = n.optString("id"),
                title = n.optString("title").ifBlank { "(tanpa judul)" },
                children = n.optJSONArray("children")?.let { parseNodes(it) } ?: emptyList()
            )
        }
        return result
    }

    fun search(query: String, offset: Int = 0, limit: Int = 20): List<ApiSearchHit> {
        val body = JSONObject().apply {
            put("query", query)
            put("offset", offset)
            put("limit", limit)
        }
        val data = call("documents.search", body).optJSONArray("data") ?: JSONArray()
        val result = mutableListOf<ApiSearchHit>()
        for (i in 0 until data.length()) {
            val hit = data.optJSONObject(i) ?: continue
            val doc = hit.optJSONObject("document") ?: continue
            result += ApiSearchHit(
                id = doc.optString("id"),
                title = doc.optString("title").ifBlank { "(tanpa judul)" },
                context = hit.optString("context")
            )
        }
        return result
    }

    fun documentInfo(id: String): ApiDocument {
        val body = JSONObject().apply { put("id", id) }
        // API v3: respons dibungkus { document: { ..., data: <ProseMirror JSON> } }
        val root = call("documents.info", body, mapOf("x-api-version" to "3"))
        val doc = root.optJSONObject("data")?.optJSONObject("document")
            ?: throw ApiException(0, "Respons documents.info tidak berisi dokumen.")
        val pmBody = doc.optJSONObject("data")
            ?: throw ApiException(0, "Dokumen tidak berisi body ProseMirror (server terlalu lama?).")
        return ApiDocument(
            id = doc.optString("id"),
            title = doc.optString("title").ifBlank { "(tanpa judul)" },
            updatedAt = doc.optString("updatedAt").takeIf { it.isNotBlank() },
            updatedByName = doc.optJSONObject("updatedBy")?.optString("name")?.takeIf { it.isNotBlank() },
            body = pmBody,
            revision = if (doc.has("revision") && !doc.isNull("revision")) doc.optInt("revision") else null
        )
    }

    /**
     * Ubah src gambar `/api/attachments.redirect?id=…` menjadi URL berkas
     * bertanda tangan (signed) yang bisa dibuka tanpa header auth.
     * Mengikuti redirect satu per satu dengan HEAD: Bearer token hanya
     * dikirim ke origin server sendiri, lompatan pertama ke host lain
     * (storage) adalah jawabannya — tanpa mengunduh berkasnya.
     */
    fun resolveAttachmentUrl(src: String): String {
        val trimmed = src.trim()
        var url = when {
            trimmed.startsWith("/") -> "$origin$trimmed"
            else -> trimmed
        }
        val originHost = runCatching { java.net.URI(origin).host }.getOrNull()
        repeat(5) {
            val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return url
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                instanceFollowRedirects = false
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                if (uri.host != null && uri.host.equals(originHost, ignoreCase = true)) {
                    tokenProvider()?.let { setRequestProperty("Authorization", "Bearer $it") }
                }
            }
            val status = conn.responseCode
            if (status !in 300..399) return url
            val location = conn.getHeaderField("Location") ?: return url
            val next = when {
                location.startsWith("http://", ignoreCase = true) ||
                    location.startsWith("https://", ignoreCase = true) -> location
                location.startsWith("/") -> {
                    val scheme = uri.scheme ?: "https"
                    val portPart = if (uri.port != -1) ":${uri.port}" else ""
                    "$scheme://${uri.host}$portPart$location"
                }
                else -> return url
            }
            val nextHost = runCatching { java.net.URI(next).host }.getOrNull()
            if (nextHost == null || !nextHost.equals(originHost, ignoreCase = true)) {
                return next // URL storage bertanda tangan — selesai, jangan di-request dengan token
            }
            url = next
        }
        return url
    }

    private fun readBody(conn: HttpURLConnection, status: Int): String {
        val stream = if (status in 200..399) conn.inputStream else conn.errorStream
            ?: return ""
        return try {
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            ""
        }
    }

    companion object {
        private const val TIMEOUT_MS = 20_000
        private const val PAGE_SIZE = 100
        private const val USER_AGENT = "OutlineAndroidWrapper/1.0"
    }
}
