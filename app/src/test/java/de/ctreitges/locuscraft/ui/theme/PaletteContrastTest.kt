package de.ctreitges.locuscraft.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * T2: Kontrast jeder genutzten Farb-Paarung, gerechnet mit den echten Werten aus res/values/colors.xml und den
 * Flächenfarben des hellen Kartenstils (assets/style/light.json). Grenzen nach WCAG 2.2 AA: Text 4,5:1 (1.4.3),
 * Bedienelement-Ränder und Grafik 3:1 (1.4.11). Formel: https://www.w3.org/TR/WCAG22/#dfn-contrast-ratio
 * Robolectric nur für org.json (Kartenstil als echtes JSON lesen).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PaletteContrastTest {

    private val palette = Colors.read(resFile("src/main/res/values/colors.xml"))
    private val style = resFile("src/main/assets/style/light.json").readText()

    @Test
    fun everyUsedPairMeetsWcagAa() {
        val results = Contrast.check(pairs(palette, mapColors(style)))
        val failures = results.filter { !it.passes }
        assertTrue("Zu wenig Kontrast:\n" + failures.joinToString("\n"), failures.isEmpty())
        val smallest = results.minBy { it.ratio }
        // Zeile für progress.md (T2); CI zieht sie aus dem Test-Bericht.
        println(
            "T2 Kontrast: ${results.size} Paare geprüft, kleinster Wert " +
                String.format(Locale.GERMANY, "%.2f", smallest.ratio) + ":1, alle über der Grenze",
        )
    }

    @Test
    fun tooDarkTextIsReported() {
        // Absichtlich zu dunkler Sekundärtext (= Divider-Farbe): der Test muss die Paarung melden.
        val dark = palette + ("ts_onSurfaceVariant" to palette.getValue("ts_outlineVariant"))
        val failures = Contrast.check(pairs(dark, mapColors(style))).filter { !it.passes }
        assertTrue(failures.isNotEmpty())
        assertTrue(failures.all { it.name.startsWith("onSurfaceVariant") })
    }

    @Test
    fun ratioMatchesWcagReference() {
        // Schwarz auf Weiß = 21:1, gleiche Farben = 1:1, #767676 auf Weiß ≈ 4,54:1 (bekannte Grenzfarbe).
        assertEquals(21.0, Contrast.ratio(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.001)
        assertEquals(1.0, Contrast.ratio(0xFF0F1311.toInt(), 0xFF0F1311.toInt()), 0.001)
        assertEquals(4.54, Contrast.ratio(0xFF767676.toInt(), 0xFFFFFFFF.toInt()), 0.01)
    }

    @Test
    fun mapColorsComeFromTheStyle() {
        val map = mapColors(style)
        // Flächen-Ebenen mit festen Farben und Farben aus Ausdrücken (landcover ist ein match-Ausdruck).
        assertTrue(map.size >= 10)
        assertTrue(map.keys.any { it.startsWith("landcover#") })
        assertEquals(Colors.parse("#e2dfda"), map["earth#0"])
        // Dunkelste Kartenfläche ist eine der Grünflächen, nicht der hellere Land-Grundton.
        val darkest = map.minBy { Contrast.luminance(it.value) }
        assertTrue(Contrast.luminance(darkest.value) < Contrast.luminance(Colors.parse("#e2dfda")))
    }

    @Test
    fun cssColorsParse() {
        assertEquals(Colors.parse("#d2efcf"), Colors.parseCss("rgba(210, 239, 207, 1)"))
        assertEquals(Colors.parse("#9cd3b4"), Colors.parseCss("#9cd3b4"))
        assertEquals(null, Colors.parseCss("grassland"))
    }

    /** Genutzte Paarungen: Name „Vordergrund/Hintergrund“, Grenze 4,5 (Text) oder 3,0 (Rand, Grafik). */
    private fun pairs(c: Map<String, Int>, map: Map<String, Int>): List<Pair3> {
        fun t(fg: String, bg: String) = Pair3("$fg/$bg", c.getValue("ts_$fg"), c.getValue("ts_$bg"), TEXT)
        fun g(fg: String, bg: String) = Pair3("$fg/$bg", c.getValue("ts_$fg"), c.getValue("ts_$bg"), GRAPHIC)
        val surfaces = listOf(
            "background", "surfaceContainerLowest", "surfaceContainerLow", "surfaceContainer",
            "surfaceContainerHigh", "surfaceContainerHighest", "surfaceBright",
        )
        val panels = listOf("background", "surfaceContainer", "surfaceContainerHigh", "surfaceContainerHighest")
        val list = mutableListOf<Pair3>()
        surfaces.forEach { list += t("onSurface", it) } // Text auf Fenster, Karten, Leisten, Dialogen, Menüs
        panels.forEach { list += t("onSurfaceVariant", it) } // Sekundärtext, Live-Werte-Beschriftung, Quellenangabe
        panels.forEach { list += t("primary", it) } // Text-Knöpfe, „Wird verwendet“, „Teilen“
        panels.forEach { list += t("error", it) } // Löschen-Knöpfe, Fehlertexte am Feld
        list += t("error", "surfaceBright") // „Löschen“ im „Mehr“-Menü (TsMoreMenu)
        list += t("outline", "background") // Platzhalter
        list += t("onPrimary", "primary") // Hauptknöpfe
        list += t("onPrimaryContainer", "primaryContainer") // „Route planen“, „Folgen“, gewählte Kachel
        list += t("onSecondary", "secondary")
        list += t("onSecondaryContainer", "secondaryContainer") // Tonal-Knöpfe („Koordinaten“, „Pause“)
        list += t("tertiary", "background")
        list += t("onTertiary", "tertiary")
        list += t("onTertiaryContainer", "tertiaryContainer")
        list += t("onError", "error")
        list += t("onErrorContainer", "errorContainer")
        list += t("recordingText", "background")
        list += t("recordingText", "surfaceContainer")
        list += t("recordingText", "recordingContainer") // „Aufzeichnen“ auf der Karte
        list += t("onRecording", "recording") // „Stopp“
        list += t("success", "background")
        list += t("onSuccessContainer", "successContainer")
        list += t("warning", "background")
        list += t("onWarningContainer", "warningContainer")
        list += t("disabledContent", "disabledContainer") // ausgegraute gefüllte Knöpfe
        list += t("disabledContent", "surfaceContainer") // ausgegraute umrandete Knöpfe in Leisten
        list += Pair3("inverseOnSurface/inverseSurface", c.getValue("ts_surfaceContainer"), c.getValue("ts_onSurface"), TEXT) // Snackbar
        // Ausgeblendeter Ordner: Zeile mit HIDDEN_ALPHA über der Ordner-Karte.
        val card = c.getValue("ts_surfaceContainer")
        listOf("onSurface", "onSurfaceVariant", "primary").forEach {
            list += Pair3("$it@hidden/surfaceContainer", Contrast.blend(c.getValue("ts_$it"), TsPalette.HIDDEN_ALPHA, card), card, TEXT)
        }
        list += Pair3("outline@hidden/surfaceContainer", Contrast.blend(c.getValue("ts_outline"), TsPalette.HIDDEN_ALPHA, card), card, GRAPHIC)
        // Höhenprofil im Dialog (surfaceContainerHigh): Linie primary über der Füllfläche (primary mit PROFILE_FILL_ALPHA)
        // und über dem Dialog; die Füllfläche selbst ist Schmuck, die Information trägt die Linie.
        val dialog = c.getValue("ts_surfaceContainerHigh")
        val profileFill = Contrast.blend(c.getValue("ts_primary"), TsPalette.PROFILE_FILL_ALPHA, dialog)
        list += Pair3("primary/profileFill", c.getValue("ts_primary"), profileFill, GRAPHIC)
        list += Pair3("outline/surfaceContainerHigh", c.getValue("ts_outline"), dialog, GRAPHIC) // Grundlinie des Profils
        // Ränder und Grafik
        panels.dropLast(1).forEach { list += g("outline", it) } // Feld-, Kachel- und Schalter-Ränder
        list += g("primary", "primaryContainer") // Rahmen der gewählten Kachel
        list += g("primary", "surfaceContainerHigh") // Rahmen der gewählten Karte
        list += g("recording", "surfaceContainer") // „Stopp“-Fläche in der Leiste
        // Bedienelemente über der hellen Karte gegen die dunkelste und die hellste Kartenfläche
        val darkest = map.minBy { Contrast.luminance(it.value) }
        val lightest = map.maxBy { Contrast.luminance(it.value) }
        listOf("primaryContainer", "secondaryContainer", "recordingContainer", "surfaceContainer", "surfaceContainerHigh").forEach { ctl ->
            listOf(darkest, lightest).forEach { (name, color) -> list += Pair3("$ctl/Karte:$name", c.getValue("ts_$ctl"), color, GRAPHIC) }
        }
        // Punkt-Symbol auf der Karte (PointSymbolBitmap.draw): Symbol auf dem Kreis, Kreis auf jeder Kartenfläche.
        list += Pair3("Punkt-Symbol onPrimaryContainer/primaryContainer", c.getValue("ts_onPrimaryContainer"), c.getValue("ts_primaryContainer"), GRAPHIC)
        listOf(darkest, lightest).forEach { (name, color) ->
            list += Pair3("Punkt-Kreis primaryContainer/Karte:$name", c.getValue("ts_primaryContainer"), color, GRAPHIC)
        }
        // Launcher-Icon (ic_launcher_*.xml): Fahne auf dem Hintergrund. Berg (primary/primaryContainer) und Pfad
        // (onPrimary/primary) decken die Paarungen oben schon ab.
        list += g("secondary", "primaryContainer").copy(name = "Icon-Fahne secondary/primaryContainer")
        return list
    }

    /** Alle wörtlichen Flächenfarben der hellen Karte: Fill- und Background-Ebenen, auch in match/case-Ausdrücken. */
    private fun mapColors(json: String): Map<String, Int> {
        val layers = JSONObject(json).getJSONArray("layers")
        val found = linkedMapOf<String, Int>()
        for (i in 0 until layers.length()) {
            val layer = layers.getJSONObject(i)
            val key = when (layer.getString("type")) {
                "fill" -> "fill-color"
                "background" -> "background-color"
                else -> continue
            }
            val value = layer.optJSONObject("paint")?.opt(key) ?: continue
            colorLiterals(value).forEachIndexed { n, color -> found["${layer.getString("id")}#$n"] = color }
        }
        return found
    }

    private fun colorLiterals(value: Any): List<Int> = when (value) {
        is String -> listOfNotNull(Colors.parseCss(value))
        is JSONArray -> (0 until value.length()).flatMap { colorLiterals(value.get(it)) }
        else -> emptyList()
    }

    data class Pair3(val name: String, val fg: Int, val bg: Int, val min: Double)

    companion object {
        const val TEXT = 4.5
        const val GRAPHIC = 3.0

        /** Gradle startet Unit-Tests im Modulordner `app/`; aus dem Repo-Ordner heraus gilt der Pfad mit `app/`. */
        fun resFile(path: String): File = listOf(File(path), File("app/$path")).first { it.exists() }
    }
}

/** Liest `<color name="…">#RRGGBB</color>` aus colors.xml (nur deckende Farben, wie in der Palette). */
object Colors {
    fun read(file: File): Map<String, Int> =
        Regex("<color name=\"([^\"]+)\">(#[0-9A-Fa-f]{6,8})</color>").findAll(file.readText())
            .associate { it.groupValues[1] to parse(it.groupValues[2]) }

    /** `#rrggbb` oder `rgb(a)(r, g, b[, a])` (Alpha wird ignoriert); sonst null (z. B. Werte wie „grassland“). */
    fun parseCss(value: String): Int? {
        if (Regex("#[0-9A-Fa-f]{6}").matches(value)) return parse(value)
        val m = Regex("rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)(,\\s*[\\d.]+)?\\)").matchEntire(value) ?: return null
        val (r, g, b) = m.destructured
        return (0xFF shl 24) or (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
    }

    fun parse(hex: String): Int {
        val v = hex.removePrefix("#").toLong(16)
        return (if (hex.length == 7) v or 0xFF000000 else v).toInt()
    }
}

/** WCAG-Kontrast (relative Leuchtdichte, sRGB). */
object Contrast {
    data class Result(val name: String, val ratio: Double, val min: Double) {
        val passes get() = ratio >= min
        override fun toString() = "$name: ${"%.2f".format(Locale.ROOT, ratio)}:1 (Grenze $min)"
    }

    fun check(pairs: List<PaletteContrastTest.Pair3>) = pairs.map { Result(it.name, ratio(it.fg, it.bg), it.min) }

    fun ratio(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** Farbe [fg] mit Deckkraft [alpha] über [bg] (Ergebnis deckend). */
    fun blend(fg: Int, alpha: Float, bg: Int): Int {
        fun ch(c: Int, shift: Int) = (c shr shift) and 0xFF
        fun mix(shift: Int) = (alpha * ch(fg, shift) + (1 - alpha) * ch(bg, shift)).roundToInt()
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    fun luminance(c: Int): Double {
        fun lin(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin((c shr 16) and 0xFF) + 0.7152 * lin((c shr 8) and 0xFF) + 0.0722 * lin(c and 0xFF)
    }
}
