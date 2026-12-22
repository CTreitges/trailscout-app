package de.ctreitges.locuscraft.points

import java.util.UUID

/**
 * Regeln für Punkt-Fotos ohne Android (Unit-Test): eigene Dateinamen und Zielgröße. Fotos liegen nur im App-eigenen
 * Ordner; ein Name aus der Datenbank wird nur benutzt, wenn er genau so aussieht wie ein selbst vergebener — nie ein
 * Pfad (Bedrohungsmodell: keine fremden Dateien lesen oder löschen).
 */
object PhotoRules {
    /** Längste Kante des gespeicherten Fotos: scharf genug fürs Handy, ≈ 0,5–1 MB statt 5–10 MB. */
    const val MAX_EDGE = 2048

    /** JPEG-Qualität beim Speichern. */
    const val QUALITY = 85

    private val OWN_NAME = Regex("^pt-[0-9a-f]{32}\\.jpg$")

    fun newName(): String = "pt-" + UUID.randomUUID().toString().replace("-", "") + ".jpg"

    fun isOwnName(name: String?): Boolean = name != null && OWN_NAME.matches(name)

    /** Größe nach dem Verkleinern: Seitenverhältnis bleibt, nie vergrößern, mindestens 1 px. */
    fun targetSize(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= maxEdge) return width to height
        val scale = maxEdge.toDouble() / longest
        return maxOf(1, Math.round(width * scale).toInt()) to maxOf(1, Math.round(height * scale).toInt())
    }
}
