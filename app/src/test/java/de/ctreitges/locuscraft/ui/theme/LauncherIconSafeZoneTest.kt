package de.ctreitges.locuscraft.ui.theme

import de.ctreitges.locuscraft.ui.theme.PaletteContrastTest.Companion.resFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/**
 * Launcher- und Teilen-Ziel-Icon liegen ganz in der Safe-Zone (Kreis Radius 33 dp um 54/54 im 108er-Viewport,
 * https://developer.android.com/develop/ui/views/launch/icon_design_adaptive): jeder Pfadpunkt (auch Kontrollpunkte
 * von Kurven, die Kurve liegt in ihrer Hülle) plus halbe Strichstärke. Das Benachrichtigungs-Symbol hält 2 dp Rand.
 */
class LauncherIconSafeZoneTest {

    @Test
    fun adaptiveLayersStayInsideSafeZone() {
        val files = listOf(
            "ic_launcher_foreground", "ic_launcher_monochrome", "ic_share_foreground", "ic_share_monochrome",
        )
        files.forEach { name ->
            val far = VectorPaths.read(resFile("src/main/res/drawable/$name.xml"))
                .maxOf { p -> hypot(p.x - 54.0, p.y - 54.0) + p.halfStroke }
            println("Safe-Zone $name: weitester Punkt ${"%.1f".format(far)} dp von der Mitte (Grenze 33)")
            assertTrue("$name: $far dp > 33", far <= SAFE_RADIUS)
        }
    }

    @Test
    fun pointOutsideTheZoneIsReported() {
        // Ecke (20,20) liegt 48 dp von der Mitte: der Test muss sie finden.
        val xml = """<vector><path android:pathData="M20,20 L54,54 Z"/></vector>"""
        val far = VectorPaths.parse(xml).maxOf { hypot(it.x - 54.0, it.y - 54.0) + it.halfStroke }
        assertTrue(far > SAFE_RADIUS)
    }

    @Test
    fun strokeAndCurvesCount() {
        val xml = """<vector><path android:strokeWidth="4" android:pathData="M10,10 C20,0 30,0 40,10 H50 V60 L70,70 Z"/></vector>"""
        val points = VectorPaths.parse(xml)
        assertEquals(listOf(10.0 to 10.0, 20.0 to 0.0, 30.0 to 0.0, 40.0 to 10.0, 50.0 to 10.0, 50.0 to 60.0, 70.0 to 70.0), points.map { it.x to it.y })
        assertTrue(points.all { it.halfStroke == 2.0 })
    }

    @Test
    fun notificationIconKeepsTwoDpMargin() {
        val points = VectorPaths.read(resFile("src/main/res/drawable/ic_stat_trailscout.xml"))
        points.forEach { p ->
            assertTrue("$p zu nah am Rand", p.x - p.halfStroke >= 2.0 && p.x + p.halfStroke <= 22.0)
            assertTrue("$p zu nah am Rand", p.y - p.halfStroke >= 2.0 && p.y + p.halfStroke <= 22.0)
        }
    }

    private companion object {
        const val SAFE_RADIUS = 33.0
    }
}

/** Punkte aus VectorDrawable-Pfaden; nur absolute Befehle M, L, H, V, C, Z (so sind die eigenen Icons geschrieben). */
object VectorPaths {
    data class Point(val x: Double, val y: Double, val halfStroke: Double)

    fun read(file: java.io.File) = parse(file.readText())

    fun parse(xml: String): List<Point> = Regex("<path\\b[^>]*>").findAll(xml).flatMap { tag ->
        val attrs = tag.value
        val data = Regex("android:pathData=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1).orEmpty()
        val stroke = Regex("android:strokeWidth=\"([0-9.]+)\"").find(attrs)?.groupValues?.get(1)?.toDouble() ?: 0.0
        points(data, stroke / 2)
    }.toList()

    private fun points(data: String, half: Double): List<Point> {
        val tokens = Regex("[A-Za-z]|-?[0-9]*\\.?[0-9]+").findAll(data).map { it.value }.toList()
        val out = mutableListOf<Point>()
        var x = 0.0
        var y = 0.0
        var cmd = ""
        var i = 0
        fun num() = tokens[i++].toDouble()
        while (i < tokens.size) {
            if (tokens[i][0].isLetter()) {
                cmd = tokens[i++]
                require(cmd in setOf("M", "L", "H", "V", "C", "Z")) { "Befehl $cmd nicht unterstützt (nur absolute M L H V C Z)" }
                if (cmd == "Z") continue
            }
            when (cmd) {
                "M", "L" -> { x = num(); y = num(); out += Point(x, y, half) }
                "H" -> { x = num(); out += Point(x, y, half) }
                "V" -> { y = num(); out += Point(x, y, half) }
                "C" -> repeat(3) { x = num(); y = num(); out += Point(x, y, half) }
                else -> error("Zahl ohne Befehl in $data")
            }
        }
        return out
    }
}
