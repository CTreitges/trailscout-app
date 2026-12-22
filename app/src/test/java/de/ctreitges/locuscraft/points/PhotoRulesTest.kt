package de.ctreitges.locuscraft.points

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoRulesTest {
    @Test
    fun largePhotoShrinksToMaxEdgeKeepingAspect() {
        assertEquals(2048 to 1536, PhotoRules.targetSize(4000, 3000))
        assertEquals(1152 to 2048, PhotoRules.targetSize(2250, 4000))
        assertEquals(2048 to 2048, PhotoRules.targetSize(5000, 5000))
    }

    @Test
    fun smallPhotoIsNeverEnlarged() {
        assertEquals(640 to 480, PhotoRules.targetSize(640, 480))
        assertEquals(2048 to 10, PhotoRules.targetSize(2048, 10))
    }

    @Test
    fun extremePanoramaKeepsAtLeastOnePixel() {
        assertEquals(2048 to 1, PhotoRules.targetSize(100_000, 10))
    }

    @Test
    fun newNamesAreOwnAndUnique() {
        val a = PhotoRules.newName()
        val b = PhotoRules.newName()
        assertTrue(a, PhotoRules.isOwnName(a))
        assertNotEquals(a, b)
    }

    /** Bedrohungsmodell: Namen aus der Datenbank (oder einer Sicherung) dürfen nie auf andere Dateien zeigen. */
    @Test
    fun foreignNamesAndPathsAreRejected() {
        for (bad in listOf(
            null, "", "foto.jpg", "../locuscraft.db", "pt-0123456789abcdef0123456789abcdef.jpg/../../x",
            "../pt-0123456789abcdef0123456789abcdef.jpg", "pt-0123456789ABCDEF0123456789ABCDEF.jpg",
            "pt-0123456789abcdef0123456789abcdef.png", "pt-0123456789abcdef0123456789abcdef.jpg\n",
        )) {
            assertFalse("$bad", PhotoRules.isOwnName(bad))
        }
    }
}
