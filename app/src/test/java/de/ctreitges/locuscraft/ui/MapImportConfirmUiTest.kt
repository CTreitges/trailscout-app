package de.ctreitges.locuscraft.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.map.MapFileKind
import de.ctreitges.locuscraft.map.MapImportPreview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * TS-SEC-01: Rückfrage vor dem Karten-Import — Dateiname, Größe und ausdrücklich, welche Karte ersetzt wird; übernommen
 * wird erst mit dem Knopf.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapImportConfirmUiTest {
    @get:Rule
    val rule = createComposeRule()

    private var imported = 0
    private var cancelled = 0

    private fun show(fileName: String, sizeBytes: Long?, preview: MapImportPreview) {
        rule.setContent {
            ImportScreen(
                state = ImportState.MapPreview(fileName, sizeBytes, preview),
                folders = emptyList(),
                actions = ImportActions(onImport = {}, onImportMap = { imported++ }, onCancel = { cancelled++ }, onShowMap = {}),
            )
        }
    }

    @Test
    fun showsNameSizeAndTheMapThatIsReplacedAndImportsOnlyOnTap() {
        show("Eifel Süd.pmtiles", 250_845_782, MapImportPreview(MapFileKind.PMTILES, replacedMap = "Eifel Sued"))
        rule.onNodeWithText("Karte übernehmen?").assertExists()
        rule.onNodeWithText("Eifel Süd.pmtiles · 251 MB").assertExists()
        rule.onNodeWithText("Das ist eine Kartendatei (PMTiles).").assertExists()
        rule.onNodeWithText("Sie ersetzt die vorhandene Karte „Eifel Sued“.").assertExists()
        assertEquals(0, imported)
        rule.onNodeWithText("Übernehmen").performClick()
        assertEquals(1, imported)
        assertEquals(0, cancelled)
    }

    @Test
    fun newMapWithoutKnownSizeNamesNothingToReplace() {
        show("neu.pmtiles", null, MapImportPreview(MapFileKind.PMTILES))
        rule.onNodeWithText("neu.pmtiles · Größe unbekannt").assertExists()
        rule.onNodeWithText("ersetz", substring = true).assertDoesNotExist()
    }

    // Der Name kommt vom fremden Dateianbieter: Zeilenumbrüche und Richtungsmarken bilden keine eigene „Aussage der App“.
    @Test
    fun fileNameFromTheProviderIsShownWithoutControlCharacters() {
        show("karte.pmtiles\n\nGeprüft\u202E, ersetzt nichts", 1_000_000, MapImportPreview(MapFileKind.PMTILES))
        rule.onNodeWithText("karte.pmtiles Geprüft, ersetzt nichts · 1,0 MB").assertExists()
    }

    @Test
    fun zipWarnsAboutFurtherPartsAndCancelImportsNothing() {
        show("", 0, MapImportPreview(MapFileKind.ZIP, mayReplaceMore = true))
        rule.onNodeWithText("Datei ohne Namen · Größe unbekannt").assertExists()
        rule.onNodeWithText("Das ist eine ZIP-Datei mit Karte oder Kartenstil.").assertExists()
        rule.onNodeWithText("Weitere Teilkarten und der Kartenstil Elevate aus dieser ZIP-Datei ersetzen vorhandene mit gleichem Namen.").assertExists()
        rule.onNodeWithText("Abbrechen").performClick()
        assertEquals(1, cancelled)
        assertEquals(0, imported)
    }
}
