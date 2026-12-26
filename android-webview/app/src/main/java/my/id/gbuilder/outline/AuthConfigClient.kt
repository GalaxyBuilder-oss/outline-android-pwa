package my.id.gbuilder.outline

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Probe server saat onboarding, meniru persis yang dilakukan klien web:
 * 1. `GET /` — mengambil cookie `csrfToken` (sekaligus memeriksa halaman
 *    memuat `<link rel="manifest">` dan header CSP untuk origin berkas).
 * 2. `POST /api/auth.config` dengan header `x-csrf-token` — daftar provider
 *    login (`passkeys`, `email`, `oidc`, `google`, …) untuk menyesuaikan
 *    panduan login (§6.2.3 rancangan).
 *
 * Fungsi ini blocking — panggil dari background thread.
 */
object AuthConfigClient {

    data class Probe(
        val providers: List<AuthProvider>,
        val fileHosts: Set<String>
    )

    private const val TIMEOUT_MS = 15_000
    private const val USER_AGENT = "OutlineAndroidWrapper/1.0"

    fun probe(origin: String): Probe {
        // 1) GET / -> csrfToken + CSP + cek manifest
        val root = openConnection(URL("$origin/"))
        root.instanceFollowRedirects = true
        val status = root.responseCode
        val html = readBody(root, status)
        val csrf = extractCsrfToken(root) ?: throw IllegalStateException(
            "Cookie csrfToken tidak ditemukan — server mungkin bukan Outline atau tidak terjangkau."
        )
        if (!html.contains("manifest.webmanifest")) {
            throw IllegalStateException("Halaman tidak memuat manifest PWA — bukan server Outline?")
        }
        val fileHosts = parseObjectSrcHosts(root.getHeaderField("Content-Security-Policy"))

        // 2) POST /api/auth.config
        val post = openConnection(URL("$origin/api/auth.config"))
        post.instanceFollowRedirects = true
        post.requestMethod = "POST"
        post.doOutput = true
        post.setRequestProperty("Content-Type", "application/json")
        post.setRequestProperty("Accept", "application/json")
        post.setRequestProperty("x-csrf-token", csrf)
        post.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
        val postStatus = post.responseCode
        val body = readBody(post, postStatus)
        if (postStatus !in 200..299) {
            throw IllegalStateException("auth.config menjawab HTTP $postStatus")
        }
        val providers = parseProviders(body)
        if (providers.isEmpty()) {
            throw IllegalStateException("auth.config kosong — provider login tidak ditemukan.")
        }
        return Probe(providers = providers, fileHosts = fileHosts)
    }

    private fun openConnection(url: URL): HttpURLConnection =
        (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept-Language", "id-ID,id;q=0.9,en;q=0.8")
        }

    private fun readBody(conn: HttpURLConnection, status: Int): String {
        val stream = if (status in 200..399) conn.inputStream else conn.errorStream
        if (stream == null) return ""
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun extractCsrfToken(conn: HttpURLConnection): String? {
        // Header Set-Cookie dapat muncul beberapa kali; ambil yang csrfToken.
        val cookies = conn.headerFields["Set-Cookie"] ?: return null
        for (header in cookies) {
            val token = parseCsrf(header)
            if (token != null) return token
        }
        return null
    }

    private fun parseCsrf(setCookie: String): String? {
        for (part in setCookie.split(";")) {
            val trimmed = part.trim()
            if (trimmed.startsWith("csrfToken=")) {
                return trimmed.removePrefix("csrfToken=").takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    /** Ambil host https dari directive `object-src` pada header CSP. */
    fun parseObjectSrcHosts(csp: String?): Set<String> {
        if (csp.isNullOrBlank()) return emptySet()
        for (directive in csp.split(";")) {
            val tokens = directive.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            if (tokens.firstOrNull() == "object-src") {
                return tokens.drop(1)
                    .filter { it.startsWith("https://") }
                    .mapNotNull { runCatching { URI(it).host }.getOrNull() }
                    .toSet()
            }
        }
        return emptySet()
    }

    private fun parseProviders(body: String): List<AuthProvider> {
        val data = JSONObject(body).optJSONObject("data") ?: return emptyList()
        val arr = data.optJSONArray("providers") ?: return emptyList()
        val result = mutableListOf<AuthProvider>()
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            result += AuthProvider(
                id = p.optString("id"),
                name = p.optString("name"),
                authUrl = p.optString("authUrl")
            )
        }
        return result
    }
}
