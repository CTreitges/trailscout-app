package de.ctreitges.locuscraft.ui.area

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import de.ctreitges.locuscraft.R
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

/** Farbe des Zeichens vor dem Stand; das Wort daneben sagt dasselbe. */
enum class StandTone { GOOD, NEUTRAL, WARNING, ERROR, QUIET }

/** Eine Zeile in Worten. [details] stehen unter dem Stand, [spoken] ist der eine Satz für TalkBack. */
data class RowTexts(
    val name: String,
    val use: String,
    @param:DrawableRes val icon: Int,
    val tone: StandTone,
    val status: String,
    val details: List<String>,
    val spoken: String,
    val button: String?,
    /** Der Knopf allein vorgelesen: „Offline-Routen laden“. */
    val spokenButton: String?,
)

/** Die Sätze des Blatts „Daten für diese Gegend“ (`docs/design/data-and-guides.md` A.3 bis A.5). */
class AreaTexts(private val resources: Resources) {
    private fun text(@StringRes id: Int, vararg values: Any) = resources.getString(id, *values)

    fun row(row: AreaRow): RowTexts {
        val name = text(NAMES.getValue(row.kind))
        val (icon, tone, status) = stand(row)
        val details = details(row)
        val heard = (row.stand as? RowStand.Loading)?.let { heardProgress(it.progress) } ?: heardStatus(status)
        return RowTexts(
            name, text(USES.getValue(row.kind)), icon, tone, status, details,
            spoken = (listOf("$name, $heard") + details).joinToString(". ") { it.removeSuffix(".") }.let(::spelledOut),
            button = row.button?.let { text(label(it)) },
            spokenButton = when (row.button) {
                null -> null
                RowButton.LOAD -> text(R.string.areasheet_spoken_load, name)
                RowButton.RELOAD -> text(R.string.areasheet_spoken_reload, name)
                else -> text(label(row.button))
            },
        )
    }

    private data class Stand(@param:DrawableRes val icon: Int, val tone: StandTone, val status: String)

    private fun stand(row: AreaRow): Stand = when (val stand = row.stand) {
        is RowStand.OnPhone -> when (stand.state) {
            DataState.PRESENT -> Stand(R.drawable.ic_check_circle, StandTone.GOOD, text(R.string.areasheet_here))
            DataState.OLD -> Stand(
                R.drawable.ic_check_circle, StandTone.GOOD,
                stand.sinceMs?.let { text(R.string.areasheet_here_since, AreaFormat.month(it)) } ?: text(R.string.areasheet_here),
            )
            DataState.MISSING -> Stand(R.drawable.ic_download, StandTone.NEUTRAL, sized(R.string.areasheet_missing, row))
            DataState.PARTIAL -> Stand(R.drawable.ic_info, StandTone.WARNING, sized(R.string.areasheet_part_missing, row))
            DataState.BROKEN -> Stand(R.drawable.ic_warning, StandTone.ERROR, sized(R.string.areasheet_broken, row))
            DataState.UNAVAILABLE -> Stand(R.drawable.ic_remove, StandTone.QUIET, text(R.string.areasheet_unavailable))
        }
        RowStand.NotChosen -> Stand(R.drawable.ic_info, StandTone.NEUTRAL, text(R.string.areasheet_not_chosen))
        RowStand.ShowsPart -> Stand(R.drawable.ic_info, StandTone.WARNING, text(R.string.areasheet_shows_part))
        RowStand.Abroad -> Stand(R.drawable.ic_download, StandTone.NEUTRAL, text(R.string.areasheet_abroad))
        is RowStand.Loading -> Stand(R.drawable.ic_download, StandTone.QUIET, progress(stand.progress))
        RowStand.Next -> Stand(R.drawable.ic_pause, StandTone.QUIET, text(R.string.areasheet_next))
        RowStand.WaitsForWifi -> Stand(R.drawable.ic_pause, StandTone.QUIET, text(R.string.areasheet_waits_wifi))
        RowStand.WaitsForInternet -> Stand(R.drawable.ic_pause, StandTone.QUIET, text(R.string.areasheet_waits_internet))
        is RowStand.Failed -> Stand(R.drawable.ic_error, StandTone.ERROR, text(R.string.routing_tile_missing))
    }

    /** Die Karte nennt ihre Größe darunter, samt Platz. */
    private fun sized(@StringRes status: Int, row: AreaRow): String =
        if (row.kind == PartKind.MAP) text(status) else text(R.string.areasheet_with_size, text(status), size(row.size))

    private fun details(row: AreaRow): List<String> = when (val stand = row.stand) {
        is RowStand.Failed -> listOf(failure(stand.failure))
        is RowStand.Loading -> listOfNotNull(
            stand.foreign?.let { text(if (it == DownloadOwner.SETTINGS) R.string.areasheet_foreign_settings else R.string.areasheet_foreign_route) },
        )
        RowStand.Next, RowStand.WaitsForWifi, RowStand.WaitsForInternet, RowStand.NotChosen, RowStand.Abroad -> emptyList()
        RowStand.ShowsPart -> mapDetails(row)
        is RowStand.OnPhone -> when {
            row.kind == PartKind.MAP -> mapDetails(row)
            stand.state == DataState.OLD -> listOf(text(R.string.areasheet_reload_size, size(row.size)))
            else -> emptyList()
        }
    }

    /** Welcher Teil zum Holen gemeint ist, wie groß er ist und wie viel Platz er braucht. */
    private fun mapDetails(row: AreaRow): List<String> {
        val part = row.mapPart ?: return emptyList()
        val plain = text(R.string.areasheet_map_part, partName(part), part.fileName)
        val which = when {
            row.mapCase == MapCase.GERMAN_EDGE -> listOf(text(R.string.areasheet_map_german_edge), plain)
            // Zu einer alten Karte rät die App nicht, sie nennt nur, was „Neu laden“ holt.
            row.mapCase == MapCase.SHOWN -> listOf(plain)
            else -> listOf(text(R.string.areasheet_map_part_needed, partName(part), part.fileName))
        }
        val space = LoadPlan(emptyList(), emptyList(), part).spaceBytes
        return which + text(R.string.areasheet_map_size, AreaFormat.needed(part.zipBytes), AreaFormat.needed(space)) + text(R.string.areasheet_best_wifi)
    }

    private fun partName(part: MapPart) = text(
        when (part) {
            MapPart.NORTH -> R.string.areasheet_part_north
            MapPart.MID -> R.string.areasheet_part_mid
            MapPart.SOUTH -> R.string.areasheet_part_south
        },
    )

    private fun failure(failure: LoadFailure): String = when (failure) {
        LoadFailure.NoInternet -> text(R.string.routing_no_connection)
        LoadFailure.ServerSilent -> text(R.string.areasheet_server_silent)
        LoadFailure.ServerError -> text(R.string.areasheet_server_error)
        LoadFailure.MapGone -> text(R.string.areasheet_map_gone)
        LoadFailure.Interrupted -> text(R.string.areasheet_interrupted)
        LoadFailure.WriteFailed -> text(R.string.areasheet_write_failed)
        LoadFailure.Damaged -> text(R.string.areasheet_damaged)
        is LoadFailure.NoSpace -> text(R.string.routing_no_space, AreaFormat.needed(failure.neededBytes), AreaFormat.free(failure.freeBytes))
    }

    /** „etwa 183 MB“; ist die Größe nur grob bekannt, „etwa 5 bis 10 MB“. Eine kleine Spanne lohnt keine zwei Zahlen. */
    fun size(size: LoadSize): String {
        val most = AreaFormat.needed(size.maxBytes)
        if (size.maxBytes - size.minBytes <= size.maxBytes / 5) return text(R.string.areasheet_size, most)
        val (least, all) = AreaFormat.pair(AreaFormat.needed(size.minBytes), most)
        return text(R.string.areasheet_size_range, least, all)
    }

    private fun progress(progress: DownloadProgress?): String {
        if (progress == null) return text(R.string.routing_progress_start)
        val received = AreaFormat.free(progress.receivedBytes)
        val expected = progress.expectedBytes ?: return text(R.string.areasheet_loading_start, received)
        val (part, all) = AreaFormat.pair(received, AreaFormat.needed(expected))
        return text(R.string.areasheet_loading, part, all)
    }

    /** Nur in Schritten von 25 %: TalkBack meldet jede Änderung dieses Satzes. */
    private fun heardProgress(progress: DownloadProgress?): String {
        val expected = progress?.expectedBytes?.takeIf { it > 0 } ?: return text(R.string.areasheet_spoken_loading)
        val step = (progress.receivedBytes * 100 / expected / 25 * 25).coerceIn(0, 100).toInt()
        return if (step == 0) text(R.string.areasheet_spoken_loading) else text(R.string.areasheet_spoken_percent, step)
    }

    /** „Fehlt · etwa 183 MB“ steht im Satz als „fehlt, etwa 183 MB“; ein Hauptwort am Anfang bleibt groß. */
    private fun heardStatus(status: String): String {
        val heard = status.replace(" · ", ", ")
        return if (heard.startsWith(text(R.string.areasheet_broken))) heard else heard.replaceFirstChar(Char::lowercase)
    }

    private fun spelledOut(sentence: String) = sentence.replace(" · ", ", ").replace(MEGABYTE, "Megabyte").replace(GIGABYTE, "Gigabyte")

    @StringRes
    private fun label(button: RowButton): Int = when (button) {
        RowButton.LOAD -> R.string.routing_download
        RowButton.RELOAD -> R.string.areasheet_reload
        RowButton.AGAIN -> R.string.areasheet_again
        RowButton.ANYWAY -> R.string.areasheet_anyway
        RowButton.GET_MAP -> R.string.first_map_get
        RowButton.SHOW_MAP -> R.string.areasheet_show_map
        RowButton.BROWSER -> R.string.areasheet_browser
    }

    /** „Alles laden · etwa 200 MB“ */
    fun loadAll(footer: AreaFooter.LoadAll): String {
        val label = when (footer.label) {
            AllLabel.ALL -> text(R.string.areasheet_all)
            AllLabel.ROUTES_AND_ELEVATION -> text(R.string.areasheet_routes_and_elevation)
            AllLabel.ROUTES -> text(R.string.areasheet_spoken_load, text(R.string.routing_data))
            AllLabel.ELEVATION -> text(R.string.areasheet_spoken_load, text(R.string.view_dem_title))
        }
        return text(R.string.areasheet_with_size, label, size(footer.plan.size))
    }

    /** Der Satz, wenn nichts mehr zu laden ist. [mapButton] = der Knopf der Zeile „Karte“, auf den er zeigt. */
    fun closing(closing: Closing, mapButton: RowButton?): String {
        val button = text(label(mapButton ?: RowButton.GET_MAP))
        val sentence = when (closing.sentence) {
            ClosingSentence.ALL_HERE -> text(R.string.areasheet_all_here)
            ClosingSentence.NOTHING_MORE -> text(R.string.areasheet_nothing_more)
            ClosingSentence.MAP_BROKEN -> text(R.string.areasheet_closing_broken, button)
            ClosingSentence.MAP_PARTIAL -> text(R.string.areasheet_closing_part, button)
            ClosingSentence.MAP_PARTIAL_ONLY -> text(R.string.areasheet_closing_part_only)
            ClosingSentence.MAP_MISSING, ClosingSentence.MAP_ABROAD -> text(R.string.areasheet_closing_missing, button)
            ClosingSentence.MAP_GERMAN_EDGE -> text(R.string.areasheet_closing_edge, button)
        }
        val here = when {
            closing.routingIsHere && closing.elevationIsHere -> R.string.areasheet_both_here
            closing.routingIsHere -> R.string.areasheet_routes_here
            closing.elevationIsHere -> R.string.areasheet_elevation_here
            else -> return sentence
        }
        return "${text(here)} $sentence"
    }

    private companion object {
        val NAMES = mapOf(PartKind.MAP to R.string.shell_group_map, PartKind.ROUTING to R.string.routing_data, PartKind.ELEVATION to R.string.view_dem_title)
        val USES = mapOf(
            PartKind.MAP to R.string.areasheet_map_use, PartKind.ROUTING to R.string.areasheet_routing_use,
            PartKind.ELEVATION to R.string.areasheet_elevation_use,
        )
        val MEGABYTE = Regex("""\bMB\b""")
        val GIGABYTE = Regex("""\bGB\b""")
    }
}
