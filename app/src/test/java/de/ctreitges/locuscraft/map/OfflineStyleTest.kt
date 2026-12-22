package de.ctreitges.locuscraft.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OfflineStyleTest {
    @Test
    fun insertsMapFileAsPmtilesSource() {
        val style = """{"sources":{"protomaps":{"type":"vector","url":"{{PMTILES_URL}}"}}}"""
        val result = OfflineStyle.forMap(style, "/data/maps/eifel.pmtiles")
        assertEquals("""{"sources":{"protomaps":{"type":"vector","url":"pmtiles://file:///data/maps/eifel.pmtiles"}}}""", result)
    }

    @Test(expected = IllegalArgumentException::class)
    fun failsLoudlyWithoutPlaceholder() {
        OfflineStyle.forMap("""{"sources":{}}""", "/x.pmtiles")
    }

    @Test
    fun shippedStyleIsOfflineAndHasPlaceholder() {
        // Der mitgelieferte Stil darf nichts aus dem Netz laden: Schriften und Symbole nur über asset://
        val style = File("src/main/assets/${OfflineStyle.ASSET_PATH}").readText()
        assertTrue("{{PMTILES_URL}}" in style)
        assertTrue("\"glyphs\":\"asset://glyphs/" in style)
        assertTrue("\"sprite\":\"asset://sprites/light\"" in style)
        assertFalse("http://" in style || "https://" in style)
    }
}
