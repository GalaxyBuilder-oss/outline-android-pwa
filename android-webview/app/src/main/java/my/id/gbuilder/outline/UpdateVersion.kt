package my.id.gbuilder.outline

/**
 * Perbandingan versi app vs tag GitHub Release (murni, bisa di-unit-test).
 *
 * Format yang didukung (selaras skema tag workflow §9.1):
 * `MAJOR.MINOR.PATCH` (final) dan carrying suffix `-alpha.N`, `-beta.N`,
 * `-rc.N`. Urutan dalam triple yang sama: alpha < beta < rc < final,
 * dan N dibandingkan secara numerik. Tag boleh berawalan `v`.
 */
object UpdateVersion {

    data class Parsed(
        val major: Int,
        val minor: Int,
        val patch: Int,
        /** 1=alpha, 2=beta, 3=rc, 4=final (tanpa suffix). */
        val stageRank: Int,
        val stageNumber: Int
    )

    fun parse(raw: String?): Parsed? {
        if (raw.isNullOrBlank()) return null
        val text = raw.trim().removePrefix("v").removePrefix("V")
        val base = text.substringBefore("-")
        val suffix = if (text.contains("-")) text.substringAfter("-") else ""
        val parts = base.split(".")
        if (parts.size != 3) return null
        val nums = parts.map { it.toIntOrNull() ?: return null }
        if (suffix.isEmpty()) {
            return Parsed(nums[0], nums[1], nums[2], stageRank = 4, stageNumber = 0)
        }
        val m = Regex("""^(alpha|beta|rc)\.(\d+)$""").matchEntire(suffix) ?: return null
        val rank = when (m.groupValues[1]) {
            "alpha" -> 1
            "beta" -> 2
            else -> 3 // rc
        }
        val n = m.groupValues[2].toIntOrNull() ?: return null
        return Parsed(nums[0], nums[1], nums[2], stageRank = rank, stageNumber = n)
    }

    /** >0 bila [a] lebih baru dari [b], <0 bila lebih lama, 0 bila sama. */
    fun compare(a: Parsed, b: Parsed): Int {
        if (a.major != b.major) return a.major - b.major
        if (a.minor != b.minor) return a.minor - b.minor
        if (a.patch != b.patch) return a.patch - b.patch
        if (a.stageRank != b.stageRank) return a.stageRank - b.stageRank
        return a.stageNumber - b.stageNumber
    }

    /**
     * True bila [remoteTag] adalah versi yang lebih baru dari [currentVersion].
     * String tak terpars adalah bukan update (false) — pengecekan gagal
     * secara aman, bukan memunculkan banner yang salah.
     */
    fun isNewer(remoteTag: String?, currentVersion: String?): Boolean {
        val remote = parse(remoteTag) ?: return false
        val current = parse(currentVersion) ?: return false
        return compare(remote, current) > 0
    }
}
