package my.id.gbuilder.outline

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class GhRelease(
    val tagName: String,
    val name: String?,
    val htmlUrl: String,
    val isPrerelease: Boolean,
    val publishedAt: String?,
    /** URL unduhan APK dari aset release (null bila aset tidak ditemukan). */
    val apkDownloadUrl: String?
)

class UpdateCheckException(
    val status: Int,
    message: String
) : Exception(message)

/**
 * Pengecekan update dari GitHub Releases repo ini.
 *
 * Catatan penting soal visibilitas repo: endpoint API tanpa autentikasi
 * hanya menjawab untuk repo **publik**. Untuk repo private, GitHub menjawab
 * 404 (seolah repo tidak ada) — caller menampilkan pesan yang jelas, bukan
 * banner update yang salah. Token GitHub TIDAK PERNAH ditanamkan di app.
 *
 * Endpoint yang dipakai adalah daftar releases (bukan `/releases/latest`)
 * karena channel saat ini adalah prerelease alpha — `/latest` di GitHub
 * mengecualikan prerelease.
 */
object GitHubUpdateClient {

    /** `owner/repo` — sumber kebenaran pengecekan update. Ubah di sini bila repo pindah. */
    const val REPO = "GalaxyBuilder-oss/outline-android-pwa"

    private const val TIMEOUT_MS = 15_000

    /** Blocking — panggil dari background thread. Mengembalikan rilis non-draft terbaru. */
    fun fetchLatestRelease(): GhRelease {
        val url = URL("https://api.github.com/repos/$REPO/releases?per_page=10")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "OutlineAndroidWrapper-UpdateCheck/1.0")
        }
        val status = conn.responseCode
        val text = readBody(conn, status)
        if (status !in 200..299) {
            val hint = if (status == 404) {
                " (repo private/belum publik tidak bisa dicek tanpa login GitHub)"
            } else {
                ""
            }
            throw UpdateCheckException(status, "GitHub menjawab HTTP $status$hint")
        }
        val releases = try {
            JSONArray(text)
        } catch (e: Exception) {
            throw UpdateCheckException(status, "Respons GitHub bukan JSON yang dikenal.")
        }
        for (i in 0 until releases.length()) {
            val r = releases.optJSONObject(i) ?: continue
            if (r.optBoolean("draft", false)) continue
            val tag = r.optString("tag_name")
            if (tag.isBlank()) continue
            var apkUrl: String? = null
            val assets = r.optJSONArray("assets") ?: JSONArray()
            for (a in 0 until assets.length()) {
                val asset = assets.optJSONObject(a) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk")) {
                    apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                    break
                }
            }
            return GhRelease(
                tagName = tag,
                name = r.optString("name").takeIf { it.isNotBlank() },
                htmlUrl = r.optString("html_url"),
                isPrerelease = r.optBoolean("prerelease", false),
                publishedAt = r.optString("published_at").takeIf { it.isNotBlank() },
                apkDownloadUrl = apkUrl
            )
        }
        throw UpdateCheckException(0, "Tidak ada release yang diterbitkan di GitHub.")
    }

    private fun readBody(conn: HttpURLConnection, status: Int): String {
        val stream = if (status in 200..299) conn.inputStream else conn.errorStream ?: return ""
        return try {
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            ""
        }
    }
}
