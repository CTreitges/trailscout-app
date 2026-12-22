package de.ctreitges.locuscraft.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Jede SQL-Abfrage gibt es nur einmal (Todo 01a23196-f08a): TrackDao bedient nur die laufende Aufzeichnung, Ordner
 * und gespeicherte Tracks liest allein LibraryDao. Liest die Quelltexte, weil Rooms @Query zur Laufzeit fehlt.
 */
class DaoQueriesTest {
    private val dir = File("src/main/java/de/ctreitges/locuscraft/library")

    /**
     * SQL-Texte aller @Query-Annotationen einer Datei, Teilstrings ("…" + "…") zusammengesetzt, mit Art der Rückgabe:
     * dieselbe Abfrage einmal einmalig (suspend) und einmal laufend (Flow) ist kein Doppel.
     */
    private fun queries(file: File): List<String> {
        val text = file.readText()
        val found = Regex("""@Query\((.*?)\)\s*\n\s*(?:abstract |open )?(?:suspend )?fun ([^\n]*)\n""", RegexOption.DOT_MATCHES_ALL)
            .findAll(text)
            .map { m ->
                val sql = Regex("\"([^\"]*)\"").findAll(m.groupValues[1]).joinToString("") { it.groupValues[1] }
                val kind = if ("Flow<" in m.groupValues[2]) "Flow" else "einmal"
                "$kind: " + sql.replace(Regex("\\s+"), " ").trim()
            }
            .toList()
        // Jede @Query muss einzeln erkannt sein; sonst klebten zwei SQL-Texte zusammen und ein Doppel fiele durch (Review PR #31).
        assertEquals("${file.name}: @Query einzeln erkannt", Regex("""@Query\(""").findAll(text).count(), found.size)
        return found
    }

    @Test
    fun everyQueryExistsOnlyOnce() {
        val track = queries(File(dir, "AppDatabase.kt"))
        val library = queries(File(dir, "LibraryDao.kt"))
        assertTrue("Abfragen nicht gefunden: $track / ${library.size}", track.size >= 5 && library.size >= 20)
        val doubled = (track + library).groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        assertEquals(emptySet<String>(), doubled)
    }

    @Test
    fun trackDaoHasNoFolderQueries() {
        val track = queries(File(dir, "AppDatabase.kt"))
        assertEquals(emptyList<String>(), track.filter { "folder" in it })
    }
}
