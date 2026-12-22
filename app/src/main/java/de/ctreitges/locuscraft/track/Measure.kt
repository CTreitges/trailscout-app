package de.ctreitges.locuscraft.track

/**
 * Zahl und Einheit stehen in der Anzeige nie getrennt in zwei Zeilen (map-screen.md §2.5): Alle Formatierer der Laufzeile
 * und der Leisten setzen Werte mit [of] zusammen. Feste Texte in `strings.xml` nutzen dafür `\u00A0`.
 */
object Measure {
    const val SPACE = '\u00A0'

    fun of(number: Any, unit: String): String = "$number$SPACE$unit"

    /** Für alles, was die Anzeige verlässt (geteiltes Bild, gespeicherte Namen, Export): normale Leerzeichen. */
    fun plain(text: String): String = text.replace(SPACE, ' ')
}
