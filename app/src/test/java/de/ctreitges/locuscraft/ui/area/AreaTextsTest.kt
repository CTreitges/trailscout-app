package de.ctreitges.locuscraft.ui.area

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.area.AreaSizes
import de.ctreitges.locuscraft.area.Closing
import de.ctreitges.locuscraft.area.ClosingSentence
import de.ctreitges.locuscraft.area.DataState
import de.ctreitges.locuscraft.area.LoadFailure
import de.ctreitges.locuscraft.area.LoadPlan
import de.ctreitges.locuscraft.area.LoadSize
import de.ctreitges.locuscraft.area.MapCase
import de.ctreitges.locuscraft.area.MapPart
import de.ctreitges.locuscraft.area.PartKind
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Was im Blatt „Daten für diese Gegend“ wörtlich steht und was TalkBack daraus vorliest (Entwurf A.3 bis A.5). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AreaTextsTest {
    private val texts = AreaTexts(ApplicationProvider.getApplicationContext<Context>().resources)
    private val march2025 = 1_741_000_000_000
    private val routes = AreaSizes.routing(listOf("E5_N50"))

    private fun routing(stand: RowStand, button: RowButton? = null) = texts.row(AreaRow(PartKind.ROUTING, stand, button, size = routes))
    private fun routing(state: DataState, sinceMs: Long? = null) = routing(RowStand.OnPhone(state, sinceMs))
    private fun map(case: MapCase, stand: RowStand, part: MapPart? = null, button: RowButton? = null) =
        texts.row(AreaRow(PartKind.MAP, stand, button, mapPart = part, mapCase = case))

    @Test
    fun everyStateOfTheFilesIsSaidInWords() {
        val expected = mapOf(
            DataState.PRESENT to "Ist da",
            DataState.MISSING to "Fehlt · etwa 183 MB",
            DataState.PARTIAL to "Ein Teil fehlt noch · etwa 183 MB",
            DataState.BROKEN to "Datei ist kaputt · etwa 183 MB",
            DataState.OLD to "Ist da · Stand: März 2025",
            DataState.UNAVAILABLE to "Gibt es für diese Gegend nicht",
        )
        assertEquals(DataState.entries.toSet(), expected.keys)
        expected.forEach { (state, words) -> assertEquals("$state", words, routing(state, march2025).status) }
        assertEquals("Neu laden nennt vorher seine Größe", listOf("Neu laden: etwa 183 MB"), routing(DataState.OLD, march2025).details)
    }

    @Test
    fun waitingAndLoadingAreSaidInWords() {
        val progress = DownloadProgress("E5_N50", 45_900_000, 182_938_623)
        assertEquals("45 von 183 MB", routing(RowStand.Loading(progress)).status)
        assertEquals("Verbindung wird aufgebaut …", routing(RowStand.Loading(null)).status)
        assertEquals("45 MB geladen", routing(RowStand.Loading(progress.copy(expectedBytes = null))).status)
        assertEquals("Kommt gleich dran", routing(RowStand.Next).status)
        assertEquals("Wartet auf WLAN", routing(RowStand.WaitsForWifi).status)
        assertEquals("Wartet auf Internet", routing(RowStand.WaitsForInternet).status)
    }

    @Test
    fun aForeignDownloadSaysWhoLoads() {
        fun details(owner: DownloadOwner?) = routing(RowStand.Loading(DownloadProgress("E5_N50", 1, 2), owner)).details
        assertEquals(emptyList<String>(), details(null))
        assertEquals(listOf("Lädt schon für die Route."), details(DownloadOwner.PLANNER))
        assertEquals(listOf("Lädt schon für die Route."), details(DownloadOwner.ROUND))
        assertEquals(listOf("Lädt schon über „Karten und Daten“."), details(DownloadOwner.SETTINGS))
    }

    @Test
    fun everyFailureHasItsOwnSentence() {
        val expected = mapOf(
            LoadFailure.NoInternet to "Keine Internetverbindung. Schalte WLAN oder mobile Daten ein und lade noch einmal.",
            LoadFailure.ServerSilent to "Der Server antwortet gerade nicht. Versuche es später noch einmal.",
            LoadFailure.ServerError to "Der Server hat gerade ein Problem. Versuche es später noch einmal.",
            LoadFailure.MapGone to "Diese Karte liegt nicht mehr an ihrem Platz. Hole sie im Browser.",
            LoadFailure.Interrupted to "Die Verbindung ist abgerissen.",
            LoadFailure.WriteFailed to "Das Speichern hat nicht geklappt. Prüfe, ob auf dem Handy noch Platz ist.",
            LoadFailure.Damaged to "Die Datei kam kaputt an.",
            // Nötiges auf-, Freies abgerundet: Sonst stünde da „4,0 GB nötig, 4,0 GB frei“.
            LoadFailure.NoSpace(3_990_000_000, 3_960_000_000) to "Zu wenig Speicher: 4,0 GB nötig, 3,9 GB frei. Schaffe Platz und lade noch einmal.",
        )
        expected.forEach { (failure, sentence) ->
            val row = routing(RowStand.Failed(failure), RowButton.AGAIN)
            assertEquals("$failure", listOf("Nicht geladen", sentence, "Noch einmal"), listOf(row.status) + row.details + row.button)
        }
    }

    @Test
    fun theMapNamesItsPartItsSizeAndTheSpaceItNeeds() {
        val missing = RowStand.OnPhone(DataState.MISSING)
        val size = listOf("1,7 GB laden · braucht 4,0 GB Platz", "Am besten im WLAN.")
        val needed = listOf("Du brauchst den Teil Mitte (Germany-Mid).") + size
        assertEquals(needed, map(MapCase.MISSING, missing, MapPart.MID).details)
        assertEquals("Fehlt", map(MapCase.MISSING, missing, MapPart.MID).status)
        assertEquals(needed, map(MapCase.PARTIAL, RowStand.ShowsPart, MapPart.MID).details)
        assertEquals(needed, map(MapCase.BROKEN, RowStand.OnPhone(DataState.BROKEN), MapPart.MID).details)
        assertEquals(
            listOf("Zum Laden gibt es hier nur den deutschen Teil.", "Teil Mitte (Germany-Mid)") + size, map(MapCase.GERMAN_EDGE, missing, MapPart.MID).details,
        )
        val old = map(MapCase.SHOWN, RowStand.OnPhone(DataState.OLD, march2025), MapPart.MID)
        assertEquals("Zu einer alten Karte rät die App nicht", "Teil Mitte (Germany-Mid)", old.details.first())
        assertEquals("Ohne Teil gibt es nichts zu holen", emptyList<String>(), map(MapCase.SHOWN, RowStand.OnPhone(DataState.OLD, march2025)).details)
        assertEquals("Ist da, aber nicht ausgewählt", map(MapCase.NOT_CHOSEN, RowStand.NotChosen).status)
        assertEquals("Zeigt nur einen Teil dieser Gegend", map(MapCase.PARTIAL_ONLY, RowStand.ShowsPart).status)
        assertEquals("Diese Gegend liegt nicht in Deutschland.", map(MapCase.ABROAD, RowStand.Abroad).status)
    }

    @Test
    fun talkBackHearsOneSentencePerRowWithWholeWords() {
        assertEquals("Offline-Routen, fehlt, etwa 183 Megabyte", routing(DataState.MISSING).spoken)
        assertEquals("Offline-Routen, Datei ist kaputt, etwa 183 Megabyte", routing(DataState.BROKEN).spoken)
        assertEquals("Offline-Routen, nicht geladen. Die Verbindung ist abgerissen", routing(RowStand.Failed(LoadFailure.Interrupted)).spoken)
        assertEquals(
            "Karte, fehlt. Du brauchst den Teil Mitte (Germany-Mid). 1,7 Gigabyte laden, braucht 4,0 Gigabyte Platz. Am besten im WLAN",
            map(MapCase.MISSING, RowStand.OnPhone(DataState.MISSING), MapPart.MID).spoken,
        )
        assertEquals("Offline-Routen laden", routing(RowStand.OnPhone(DataState.MISSING), RowButton.LOAD).spokenButton)
        assertEquals("Offline-Routen neu laden", routing(RowStand.OnPhone(DataState.OLD), RowButton.RELOAD).spokenButton)
        assertEquals("Trotzdem laden", routing(RowStand.WaitsForWifi, RowButton.ANYWAY).spokenButton)
    }

    /** Der Satz ist ein Bereich, den TalkBack bei jeder Änderung vorliest: 183 Megabyte in kleinen Schritten wären Dauergerede. */
    @Test
    fun progressIsSpokenOnlyEveryQuarter() {
        val heard = (0..183L).map { routing(RowStand.Loading(DownloadProgress("E5_N50", it, 183))).spoken }
        assertEquals(
            listOf("lädt", "lädt, 25 Prozent", "lädt, 50 Prozent", "lädt, 75 Prozent", "lädt, 100 Prozent").map { "Offline-Routen, $it" }, heard.distinct(),
        )
        assertEquals("Offline-Routen, lädt", routing(RowStand.Loading(null)).spoken)
    }

    @Test
    fun sizesAreHonestAboutWhatIsOnlyKnownRoughly() {
        assertEquals("etwa 183 MB", texts.size(routes))
        assertEquals("etwa 5 bis 10 MB", texts.size(AreaSizes.elevation(listOf("N50E006"))))
        assertEquals("etwa 100 bis 450 MB", texts.size(AreaSizes.routing(listOf("W5_N45"))))
        assertEquals("eine kleine Spanne wird die größere Zahl", "etwa 193 MB", texts.size(routes + AreaSizes.elevation(listOf("N50E006"))))
        assertEquals("aufgerundet", "etwa 4,7 GB", texts.size(LoadSize(4_610_000_000)))
    }

    @Test
    fun theButtonBelowNamesWhatItLoadsAndHowMuch() {
        fun label(label: AllLabel) = texts.loadAll(AreaFooter.LoadAll(LoadPlan(emptyList(), listOf("E5_N50"), null), label))
        assertEquals("Alles laden · etwa 183 MB", label(AllLabel.ALL))
        assertEquals("Routen und Höhen laden · etwa 183 MB", label(AllLabel.ROUTES_AND_ELEVATION))
        assertEquals("Offline-Routen laden · etwa 183 MB", label(AllLabel.ROUTES))
        assertEquals("Höhendaten laden · etwa 183 MB", label(AllLabel.ELEVATION))
    }

    @Test
    fun theClosingSentenceSaysWhatIsHereAndNamesTheButtonThatIsReallyThere() {
        fun closing(sentence: ClosingSentence, button: RowButton? = null) = texts.closing(Closing(sentence, routingIsHere = true, elevationIsHere = true), button)
        val both = "Routen und Höhen sind da. "
        assertEquals("Für diese Gegend ist alles da.", texts.closing(Closing(ClosingSentence.ALL_HERE), null))
        assertEquals("Mehr gibt es für diese Gegend nicht.", texts.closing(Closing(ClosingSentence.NOTHING_MORE), null))
        assertEquals(both + "Die Karte fehlt noch. Tippe bei „Karte“ auf „Karte holen“.", closing(ClosingSentence.MAP_MISSING, RowButton.GET_MAP))
        assertEquals(both + "Die Karte ist kaputt. Tippe bei „Karte“ auf „Karte holen“.", closing(ClosingSentence.MAP_BROKEN, RowButton.GET_MAP))
        assertEquals(both + "Die Karte fehlt noch. Tippe bei „Karte“ auf „Karte im Browser holen“.", closing(ClosingSentence.MAP_ABROAD, RowButton.BROWSER))
        assertEquals(
            both + "Die Karte zeigt nur einen Teil dieser Gegend. Fehlt dir etwas, tippe bei „Karte“ auf „Karte holen“.",
            closing(ClosingSentence.MAP_PARTIAL, RowButton.GET_MAP),
        )
        assertEquals(both + "Die Karte zeigt nur einen Teil dieser Gegend.", closing(ClosingSentence.MAP_PARTIAL_ONLY))
        assertEquals(
            both + "Die Karte fehlt noch. Für den deutschen Teil tippe bei „Karte“ auf „Laden“.", closing(ClosingSentence.MAP_GERMAN_EDGE, RowButton.LOAD),
        )
        val onlyRoutes = texts.closing(Closing(ClosingSentence.MAP_MISSING, routingIsHere = true), RowButton.GET_MAP)
        assertTrue(onlyRoutes, onlyRoutes.startsWith("Die Offline-Routen sind da. Die Karte fehlt noch."))
        val onlyElevation = texts.closing(Closing(ClosingSentence.MAP_MISSING, elevationIsHere = true), RowButton.GET_MAP)
        assertTrue(onlyElevation, onlyElevation.startsWith("Die Höhendaten sind da. Die Karte fehlt noch."))
    }
}
