package de.ctreitges.locuscraft.ui.theme

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.ui.theme.PaletteContrastTest.Companion.resFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * Symbole der Bedienung (docs/design/ux-spec.md §4): Material Symbols Rounded mit Quellkommentar, ohne android:tint,
 * keine Emojis mehr in Code und Texten; Punkt-Symbole behalten ihre gespeicherten Namen (Daten auf dem Handy).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class IconResourcesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val drawables = resFile("src/main/res/drawable")

    @Test
    fun pointSymbolKeysStayTheSame() {
        // Gespeicherter Schlüssel = Enum-Name. Umbenennen oder Umsortieren hier hieße: alte Punkte verlieren ihr Symbol.
        val keys = listOf("PIN", "STAR", "FLAG", "HOUSE", "PARKING", "FOOD", "WATER", "VIEW", "CHURCH", "TREE", "CAMERA", "DANGER")
        assertEquals(keys, PointSymbol.entries.map { it.name })
        assertEquals(PointSymbol.PIN, PointSymbol.of("UNBEKANNT"))
    }

    @Test
    fun everyPointSymbolHasItsOwnMaterialSymbol() {
        val names = PointSymbol.entries.map { context.resources.getResourceEntryName(it.icon) }
        assertEquals(names.size, names.toSet().size)
        names.forEach { assertTrue("$it ohne Quellkommentar", isMaterialSymbol(File(drawables, "$it.xml").readText())) }
    }

    @Test
    fun materialSymbolsCarrySourceAndNoTint() {
        val own = setOf("ic_launcher_background", "ic_launcher_foreground", "ic_launcher_monochrome", "ic_share_foreground", "ic_share_monochrome", "ic_stat_trailscout")
        val files = drawables.listFiles { f -> f.name.startsWith("ic_") && !f.name.startsWith("ic_ts_") && f.nameWithoutExtension !in own }!!.sortedBy { it.name }
        assertTrue("nur ${files.size} Symbole", files.size >= 15)
        files.forEach { f ->
            val text = f.readText()
            assertTrue("${f.name}: Quellkommentar fehlt", isMaterialSymbol(text))
            assertTrue("${f.name}: Viewport 960", text.contains("android:viewportWidth=\"960\""))
            assertFalse("${f.name}: android:tint", text.contains("android:tint=\""))
        }
    }

    @Test
    fun ownSymbolsUseThePaletteAndLoad() {
        // Eigene Zeichen ic_ts_* (docs/design/map-screen.md §5.1): Palettenfarben statt Tint; Form und Pfade prüft tools/test_ts_icons.py.
        val files = drawables.listFiles { f -> f.name.startsWith("ic_ts_") }!!.sortedBy { it.name }
        assertEquals(33, files.size)
        files.forEach { f ->
            val text = f.readText()
            assertFalse("${f.name}: feste Farbwerte", text.contains("Color=\"#"))
            assertTrue("${f.name}: keine Palette-Farbe", text.contains("Color=\"@color/ts_"))
            assertFalse("${f.name}: android:tint", text.contains("android:tint=\""))
            val id = context.resources.getIdentifier(f.nameWithoutExtension, "drawable", context.packageName)
            assertTrue("${f.name}: lädt nicht", context.getDrawable(id)!!.intrinsicWidth > 0)
        }
    }

    @Test
    fun appIconColorsComeFromThePalette() {
        // Review PR #18: Farben in den farbigen Icon-Ebenen nur per @color/ts_* (colors.xml = einzige Farbquelle).
        listOf("ic_launcher_background", "ic_launcher_foreground", "ic_share_foreground").forEach { name ->
            val text = File(drawables, "$name.xml").readText()
            val literals = Regex("android:(fill|stroke|start|end)Color=\"#").findAll(text).count()
            assertEquals("$name: feste Farbwerte", 0, literals)
            assertTrue("$name: keine Palette-Farbe", text.contains("@color/ts_"))
        }
    }

    @Test
    fun noEmojiInCodeAndTexts() {
        val roots = listOf(resFile("src/main/java"), resFile("src/main/res/values"))
        val hits = roots.flatMap { root -> root.walkTopDown().filter { it.isFile } }
            .flatMap { f -> f.readLines().mapIndexedNotNull { n, line -> if (EMOJI.containsMatchIn(line)) "${f.name}:${n + 1}" else null } }
        assertTrue("Emojis gefunden: $hits", hits.isEmpty())
    }

    @Test
    fun emojiPatternFindsTheOldSymbols() {
        listOf("📍", "⭐", "🅿️", "⛰️", "⚠️", "⚙️", "🥾", "🚲", "📁", "▶️", "⬆️", "↩️", "⏸").forEach { assertTrue(it, EMOJI.containsMatchIn(it)) }
        listOf("Einstellungen", "Südeifel", "≈ 30 s", "→", "·", "–").forEach { assertFalse(it, EMOJI.containsMatchIn(it)) }
    }

    private fun isMaterialSymbol(text: String) =
        text.contains("Material Symbols Rounded") && text.contains("Weight 400, Fill 0, 24 dp") && text.contains("Apache 2.0")

    private companion object {
        /**
         * Emoji: Bildzeichen (1F000–1FAFF), Verschiedene Symbole und Dingbats (2600–27BF), Pfeile/Sterne (2B00–2BFF),
         * Medien-Tasten (23E9–23FA, 25B6, 25C0) und jedes Zeichen mit Emoji-Darstellung (Variantenwähler FE0F).
         * Typografische Pfeile wie „→“ (2192) bleiben erlaubt (Kommentare, Texte).
         */
        val EMOJI = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{23E9}-\\x{23FA}\\x{25B6}\\x{25C0}\\x{FE0F}]")
    }
}
