package my.id.gbuilder.outline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {

    @Test
    fun parse_finalAndAlpha() {
        val fin = UpdateVersion.parse("v1.2.3")!!
        assertEquals(1, fin.major); assertEquals(2, fin.minor); assertEquals(3, fin.patch)
        assertEquals(4, fin.stageRank)

        val alpha = UpdateVersion.parse("0.2.0-alpha.1")!!
        assertEquals(1, alpha.stageRank); assertEquals(1, alpha.stageNumber)
    }

    @Test
    fun parse_invalidReturnsNull() {
        assertNull(UpdateVersion.parse(null))
        assertNull(UpdateVersion.parse(""))
        assertNull(UpdateVersion.parse("v1.2"))
        assertNull(UpdateVersion.parse("v1.2.3-gamma.1"))
        assertNull(UpdateVersion.parse("bukan-versi"))
    }

    @Test
    fun compare_alphasIncrementNumerically() {
        val a1 = UpdateVersion.parse("0.2.0-alpha.1")!!
        val a2 = UpdateVersion.parse("0.2.0-alpha.2")!!
        val a10 = UpdateVersion.parse("0.2.0-alpha.10")!!
        assertTrue(UpdateVersion.compare(a2, a1) > 0)
        assertTrue(UpdateVersion.compare(a10, a2) > 0) // numerik, bukan leksikografis
        assertEquals(0, UpdateVersion.compare(a1, UpdateVersion.parse("v0.2.0-alpha.1")!!))
    }

    @Test
    fun compare_stageOrderingWithinTriple() {
        val alpha = UpdateVersion.parse("0.2.0-alpha.9")!!
        val beta = UpdateVersion.parse("0.2.0-beta.1")!!
        val rc = UpdateVersion.parse("0.2.0-rc.1")!!
        val fin = UpdateVersion.parse("0.2.0")!!
        assertTrue(UpdateVersion.compare(beta, alpha) > 0)
        assertTrue(UpdateVersion.compare(rc, beta) > 0)
        assertTrue(UpdateVersion.compare(fin, rc) > 0)
    }

    @Test
    fun isNewer_cases() {
        assertTrue(UpdateVersion.isNewer("v0.2.0-alpha.2", "0.2.0-alpha.1"))
        assertTrue(UpdateVersion.isNewer("v0.2.0", "0.2.0-rc.3"))
        assertTrue(UpdateVersion.isNewer("v0.3.0-alpha.1", "0.2.0"))
        assertFalse(UpdateVersion.isNewer("v0.2.0-alpha.1", "0.2.0-alpha.1"))
        assertFalse(UpdateVersion.isNewer("v0.1.0-alpha.1", "0.2.0-alpha.1"))
        assertFalse(UpdateVersion.isNewer("sampah", "0.2.0-alpha.1"))
        assertFalse(UpdateVersion.isNewer("v0.3.0-alpha.1", "tidak-terparse"))
    }
}
