package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.elevation.DemDownload
import de.ctreitges.locuscraft.routing.files.TileDownload

/** Warum die Schlange steht (`docs/design/data-and-guides.md` A.4, „Wenn es nicht klappt“). Die Sätze gehören dem Blatt. */
sealed interface LoadFailure {
    /** Das Handy hat gerade kein Internet. */
    data object NoInternet : LoadFailure

    /** „Der Server antwortet gerade nicht.“ */
    data object ServerSilent : LoadFailure

    /** „Der Server hat gerade ein Problem.“: Serverfehler, Umleitung oder eine andere unerwartete Antwort. */
    data object ServerError : LoadFailure

    /** Die Karte liegt nicht mehr an ihrem Platz (404). Bei Offline-Routen und Höhendaten ist 404 kein Fehler ([AreaDownloads.unavailable]). */
    data object MapGone : LoadFailure

    /** „Die Verbindung ist abgerissen.“ */
    data object Interrupted : LoadFailure

    /** „Das Speichern hat nicht geklappt.“ */
    data object WriteFailed : LoadFailure

    /** „Die Datei kam kaputt an.“ */
    data object Damaged : LoadFailure

    /** Die Datei ist größer als erwartet, oder der Platz wurde unterwegs knapp. */
    data class NoSpace(val neededBytes: Long, val freeBytes: Long) : LoadFailure
}

/** Ergebnis eines Teils. */
sealed interface PartResult {
    data object Done : PartResult

    /** Der Server hat die Datei nicht (404). */
    data object NotAvailable : PartResult
    data object Cancelled : PartResult
    data class Failed(val failure: LoadFailure) : PartResult
}

internal fun TileDownload.asPart(): PartResult = when (this) {
    is TileDownload.Done -> PartResult.Done
    TileDownload.NotAvailable -> PartResult.NotAvailable
    TileDownload.Cancelled -> PartResult.Cancelled
    is TileDownload.NoSpace -> PartResult.Failed(LoadFailure.NoSpace(neededBytes, freeBytes))
    is TileDownload.NoConnection -> PartResult.Failed(LoadFailure.ServerSilent)
    is TileDownload.Interrupted -> PartResult.Failed(LoadFailure.Interrupted)
    is TileDownload.BadSize, is TileDownload.HttpError -> PartResult.Failed(LoadFailure.ServerError)
    is TileDownload.WriteFailed -> PartResult.Failed(LoadFailure.WriteFailed)
}

internal fun DemDownload.asPart(): PartResult = when (this) {
    is DemDownload.Done -> PartResult.Done
    DemDownload.NotAvailable -> PartResult.NotAvailable
    DemDownload.Cancelled -> PartResult.Cancelled
    is DemDownload.NoSpace -> PartResult.Failed(LoadFailure.NoSpace(neededBytes, freeBytes))
    is DemDownload.NoConnection -> PartResult.Failed(LoadFailure.ServerSilent)
    is DemDownload.Interrupted -> PartResult.Failed(LoadFailure.Interrupted)
    is DemDownload.Damaged -> PartResult.Failed(LoadFailure.Damaged)
    is DemDownload.BadSize, is DemDownload.HttpError -> PartResult.Failed(LoadFailure.ServerError)
    is DemDownload.WriteFailed -> PartResult.Failed(LoadFailure.WriteFailed)
}
