package my.id.gbuilder.outline

import java.net.URI

/**
 * Aturan URL murni (tanpa dependensi Android) agar bisa di-unit-test di CI.
 * Lihat docs/RANCANGAN.md §6.2.1 dan §6.2.3.
 */
object UrlRules {

    sealed interface NormalizeResult {
        /** [origin] selalu berbentuk `https://host[:port]` tanpa path/trailing slash. */
        data class Ok(val origin: String, val host: String) : NormalizeResult
        data class Error(val message: String) : NormalizeResult
    }

    /**
     * Normalisasi URL server dari input user menjadi origin https.
     * - Menolak http:// (cleartext dimatikan di networkSecurityConfig).
     * - Path dari input dibuang: server Outline selalu berada di root domain.
     */
    fun normalizeServerUrl(rawInput: String): NormalizeResult {
        val input = rawInput.trim().removeSuffix("/")
        if (input.isBlank()) {
            return NormalizeResult.Error("Alamat server kosong.")
        }
        val withScheme = if (input.contains("://")) input else "https://$input"
        val uri = try {
            URI(withScheme)
        } catch (e: Exception) {
            return NormalizeResult.Error("Alamat tidak valid: ${e.message}")
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return NormalizeResult.Error("Hanya https:// yang didukung (http:// ditolak).")
        }
        val host = uri.host ?: return NormalizeResult.Error("Host tidak ditemukan pada alamat.")
        val portPart = if (uri.port != -1) ":${uri.port}" else ""
        return NormalizeResult.Ok(origin = "https://$host$portPart", host = host)
    }

    sealed interface MagicLinkResult {
        data class Ok(val url: String) : MagicLinkResult
        data class Error(val message: String) : MagicLinkResult
    }

    /**
     * Validasi URL magic link yang ditempel user (kredensial sekali jalan —
     * jangan pernah di-log). Hanya https, host persis sama dengan server
     * terpilih, dan path di bawah /auth/ (jalur masuk Outline).
     */
    fun validateMagicLink(rawInput: String, serverHost: String): MagicLinkResult {
        val input = rawInput.trim()
        if (input.isBlank()) {
            return MagicLinkResult.Error("Tempel URL lengkap link masuk dari email.")
        }
        val uri = try {
            URI(input)
        } catch (e: Exception) {
            return MagicLinkResult.Error("URL tidak valid: ${e.message}")
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return MagicLinkResult.Error("Link masuk harus berawalan https://")
        }
        val host = uri.host ?: return MagicLinkResult.Error("Host tidak ditemukan pada link.")
        if (!host.equals(serverHost, ignoreCase = true)) {
            return MagicLinkResult.Error(
                "Host link ($host) tidak sama dengan server terpilih ($serverHost)."
            )
        }
        val path = uri.path ?: ""
        if (!path.startsWith("/auth/")) {
            return MagicLinkResult.Error("Path link harus diawali /auth/ (link masuk Outline).")
        }
        return MagicLinkResult.Ok(url = input)
    }

    /**
     * Apakah host tujuan navigasi adalah "internal" (dimuat di WebView):
     * host server terpilih atau origin berkas yang dideklarasikan server
     * lewat header CSP (mis. fs.<domain>). Host lain dilempar ke browser —
     * kecuali saat alur auth sedang berjalan (lihat MainActivity).
     */
    fun isInternalHost(url: String, serverHost: String, fileHosts: Set<String>): Boolean {
        val host = try {
            URI(url).host
        } catch (e: Exception) {
            null
        } ?: return false
        return host.equals(serverHost, ignoreCase = true) ||
            fileHosts.any { it.equals(host, ignoreCase = true) }
    }
}
