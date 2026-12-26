package my.id.gbuilder.outline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlRulesTest {

    @Test
    fun normalize_plainHostBecomesHttpsOrigin() {
        val result = UrlRules.normalizeServerUrl("outline.example.id") as UrlRules.NormalizeResult.Ok
        assertEquals("https://outline.example.id", result.origin)
        assertEquals("outline.example.id", result.host)
    }

    @Test
    fun normalize_discardsPathAndTrailingSlash() {
        val result = UrlRules.normalizeServerUrl("https://outline.example.id/login/") as UrlRules.NormalizeResult.Ok
        assertEquals("https://outline.example.id", result.origin)
    }

    @Test
    fun normalize_rejectsHttp() {
        val result = UrlRules.normalizeServerUrl("http://outline.example.id")
        assertTrue(result is UrlRules.NormalizeResult.Error)
    }

    @Test
    fun normalize_rejectsBlank() {
        assertTrue(UrlRules.normalizeServerUrl("  ") is UrlRules.NormalizeResult.Error)
    }

    @Test
    fun magicLink_acceptsSameHostAuthPath() {
        val result = UrlRules.validateMagicLink(
            "https://outline.example.id/auth/email?token=abc",
            "outline.example.id"
        )
        assertTrue(result is UrlRules.MagicLinkResult.Ok)
    }

    @Test
    fun magicLink_rejectsOtherHost() {
        val result = UrlRules.validateMagicLink(
            "https://jahat.example.id/auth/email?token=abc",
            "outline.example.id"
        )
        assertTrue(result is UrlRules.MagicLinkResult.Error)
    }

    @Test
    fun magicLink_rejectsNonAuthPathAndHttp() {
        assertTrue(
            UrlRules.validateMagicLink(
                "https://outline.example.id/doc/abc",
                "outline.example.id"
            ) is UrlRules.MagicLinkResult.Error
        )
        assertTrue(
            UrlRules.validateMagicLink(
                "http://outline.example.id/auth/email?token=abc",
                "outline.example.id"
            ) is UrlRules.MagicLinkResult.Error
        )
    }

    @Test
    fun internalHost_matchesServerAndFileHostsOnly() {
        val files = setOf("fs.example.id")
        assertTrue(UrlRules.isInternalHost("https://outline.example.id/doc/1", "outline.example.id", files))
        assertTrue(UrlRules.isInternalHost("https://fs.example.id/file.pdf", "outline.example.id", files))
        assertFalse(UrlRules.isInternalHost("https://google.com/", "outline.example.id", files))
    }
}
