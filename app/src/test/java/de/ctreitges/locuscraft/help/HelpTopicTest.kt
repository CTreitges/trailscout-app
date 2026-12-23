package de.ctreitges.locuscraft.help

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hilfeseiten, wie der Nutzer sie liest: Texte aus strings.xml mit eingesetzten Knopfnamen, Zuordnung aus
 * HelpContent.kt. Läuft ohne Android; dass die App dieselben Texte zeigt, prüft HelpScreenTest.
 */
class HelpTopicTest {
    private class Page(val title: String, val steps: List<String>, val notes: List<String>, val trouble: List<String>) {
        val all get() = steps + notes + trouble
    }

    private val strings: Map<String, String> = Regex("<string name=\"([^\"]+)\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        .findAll(source("src/main/res/values/strings.xml").readText())
        .associate { it.groupValues[1] to it.groupValues[2].replace("&amp;", "&") }

    private val content = source("src/main/java/de/ctreitges/locuscraft/help/HelpContent.kt").readText().substringBefore("fun HelpTopic.icon()")

    /** Blöcke „HelpTopic.X -> HelpPage(…)“ der Datei. */
    private val blocks: Map<String, String> = content.split(Regex("""\n {4}HelpTopic\.(?=[A-Z_]+ -> )""")).drop(1)
        .associate { it.substringBefore(" -> ") to it.substringAfter(" -> ") }

    private val pages: Map<String, Page> = blocks.mapValues { (_, block) ->
        Page(
            title = text(Regex("""\btitle = R\.string\.(\w+)""").find(block)!!.groupValues[1]),
            steps = lines(block, "steps"),
            notes = lines(block, "notes"),
            trouble = lines(block, "trouble"),
        )
    }

    private fun text(name: String) = strings[name] ?: throw AssertionError("Text fehlt: $name")

    /** Zeilen der Liste [name]: `step(…)`, `material(…)` und `plain(…)`, Text mit eingesetzten Knopfnamen. */
    private fun lines(block: String, name: String): List<String> {
        val start = Regex("""\b$name = listOf\(""").find(block)?.range?.last ?: return emptyList()
        var depth = 0
        val end = (start until block.length).first { i ->
            if (block[i] == '(') depth++ else if (block[i] == ')') depth--
            depth == 0
        }
        return Regex("""\b(?:step|material|plain)\(([^)]*)\)""").findAll(block.substring(start, end)).map { call ->
            val names = Regex("""R\.string\.(\w+)""").findAll(call.groupValues[1]).map { it.groupValues[1] }.toList()
            fill(names.first(), names.drop(1).map(::text))
        }.toList()
    }

    private fun fill(name: String, labels: List<String>): String {
        val used = Regex("""%(\d+)\\?\${'$'}s""").findAll(text(name)).map { it.groupValues[1].toInt() }.toSet()
        assertEquals("Platzhalter und Knopfnamen in $name", (1..labels.size).toSet(), used)
        return labels.foldIndexed(text(name)) { i, t, label -> t.replace("%${i + 1}${'$'}s", label) }
    }

    private fun source(path: String): File = listOf(File(path), File("app/$path")).first { it.exists() }

    @Test
    fun everyTopicHasTitleStepsAndCauses() {
        assertEquals(HelpTopic.entries.map { it.name }, pages.keys.toList())
        assertEquals("13 verschiedene Titel", 13, pages.values.map { it.title }.toSet().size)
        pages.forEach { (topic, page) ->
            assertTrue("$topic: ${page.steps.size} Schritte", page.steps.size in 3..6)
            assertTrue("$topic: ${page.trouble.size} Ursachen", page.trouble.size in 2..3)
        }
    }

    @Test
    fun everyTopicIsReachedFromSomewhere() {
        assertEquals(HelpTopic.entries.toSet(), HelpPlace.entries.map { it.topic }.toSet())
    }

    @Test
    fun noSentenceIsTooLong() {
        val long = pages.flatMap { (topic, page) -> page.all.filter { it.length > 160 }.map { "$topic (${it.length}): $it" } }
        assertTrue("Über 160 Zeichen:\n" + long.joinToString("\n"), long.isEmpty())
    }

    /** Fachwörter außerhalb von Knopfnamen und Titeln brauchen auf derselben Seite eine Erklärung in Klammern. */
    @Test
    fun technicalWordsAreExplained() {
        val missing = pages.flatMap { (topic, page) ->
            val free = page.all.joinToString("\n").replace(Regex("„[^“]*“"), "„…“")
            listOf("GPS", "GPX", "ZIP", "Koordinaten", "Track", "Routing").filter { word ->
                Regex("\\b$word\\b").containsMatchIn(free) && !Regex("\\b$word\\b[^.?!\\n]*\\(").containsMatchIn(free)
            }.map { "$topic: $it" }
        }
        assertTrue("Nicht erklärt: $missing", missing.isEmpty())
    }

    @Test
    fun textsSpeakPlainlyToTheReader() {
        pages.forEach { (topic, page) ->
            page.all.forEach { line ->
                assertTrue("$topic: „bitte“ in: $line", !line.contains("bitte", ignoreCase = true))
                assertTrue("$topic: Anrede in: $line", !Regex("""\b(Sie haben|Ihr|Ihre|Ihnen)\b(?! Name| Zeichen)""").containsMatchIn(line))
                assertTrue("$topic: Satzende fehlt: $line", line.last() in ".?!")
            }
        }
    }

    /** Vorgaben aus dem Bauplan, die nicht verloren gehen dürfen. */
    @Test
    fun decidedStepsAreExplained() {
        fun says(topic: HelpTopic, vararg words: String) = words.forEach { word ->
            assertTrue("$topic nennt „$word“ nicht", pages.getValue(topic.name).all.any { word in it })
        }
        says(HelpTopic.MAP, "Hohl:", "Gefüllt:", "Gestrichelt:")
        says(HelpTopic.MAP, "Dreieck: „Norden oben“", "zwei Punkte: „Gehrichtung oben“", "Fächer: „Blickrichtung oben“", "Von Hand gedreht", "nur als Umriss: Die Karte folgt dir gerade nicht")
        says(HelpTopic.POINTS, "„Punkt hier“", "lange auf die Karte", "„Punkt auf der Karte“", "Kreuz", "„Liegt richtig“", "„Verschieben“")
        says(HelpTopic.RECORDING, "sofort gespeichert", "„Name ändern“", "„Weiter aufzeichnen“", "„Verwerfen“")
        says(HelpTopic.RECORDING, "„Große Anzeige“", "Tempo")
        says(HelpTopic.POINTS, "nur grob")
        says(HelpTopic.FIRST_STEPS, "Fragezeichen")
        says(HelpTopic.GUIDANCE, "„Track folgen“", "nur an, wenn")
        says(HelpTopic.INTERNET, "11 mal 7 Kilometer", "api.brightsky.dev", "photon.komoot.io")
        says(HelpTopic.GUIDANCE, "„Einstellungen“, „Navigation“")
        says(HelpTopic.TROUBLE, "„Einstellungen“, „Navigation“")
        says(HelpTopic.BACKUP, "Danach kannst du die Datei mit „Sicherung verschicken“ weitergeben.")
    }

    /** Wunsch des Besitzers, 22.12.2026: keine Notfall-Seite. Kein Text der App nennt sie noch. */
    @Test
    fun noTextOffersAnAlarmPage() {
        val found = strings.filterValues { Regex("""\b(Notfall|Notruf|112 anrufen)\b""").containsMatchIn(it) }.keys
        assertTrue("$found", found.isEmpty())
    }

    /** Auch die Kompassnadel kann eine Pfeilspitze zeigen: Wer tippen soll, erfährt, welche gemeint ist. */
    @Test
    fun arrowToTapIsUnambiguous() {
        val taps = pages.flatMap { (topic, page) -> page.all.filter { Regex("auf die (hohle )?Pfeilspitze").containsMatchIn(it) }.map { "$topic: $it" } }
        assertTrue("Stellen: $taps", taps.size >= 5)
        val unclear = taps.filter { Regex("auf die (hohle )?Pfeilspitze(?! unten rechts)").containsMatchIn(it) }
        assertTrue("Welche Pfeilspitze?\n" + unclear.joinToString("\n"), unclear.isEmpty())
    }

    @Test
    fun noHelpTextIsOrphaned() {
        val code = source("src/main/java").walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        val orphans = strings.keys.filter { it.startsWith("help_") && !Regex("""R\.string\.$it\b""").containsMatchIn(code) }
        assertTrue("Ungenutzt: $orphans", orphans.isEmpty())
    }
}
