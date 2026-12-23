package de.ctreitges.locuscraft.map

import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackFingerprint
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.location.MapLocation
import de.ctreitges.locuscraft.planner.OffRoad
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.share.ImagePoint
import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Kartenanzeige hinter einer fachlichen Schnittstelle (ADR 0001): Die App sagt, welche Karte, welche Linien und Punkte
 * und welcher Ausschnitt zu sehen sind. Wie das gezeichnet wird, weiß nur die Implementierung je Kartenmotor — MapLibre
 * für PMTiles-Karten unter `map/maplibre/`, Mapsforge für OpenAndroMaps unter `map/mapsforge/`. Außerhalb dieser Ordner
 * importiert die App keine Kartenbibliothek (Test `MapEnginePurityTest`). Ein Motor zeigt nur Karten seiner Art
 * ([MapSource.kind]); für die andere Art baut MainActivity die Ansicht mit dem anderen Motor neu.
 */
interface MapEngine {
    /** Android-Ansicht der Karte für den Kartenbildschirm. */
    val view: View

    /** Eigene Ebenen über der Grundkarte. */
    val layers: MapLayers

    /** Standort-Pfeil, Folgen und Drehen. */
    val location: MapLocation

    /** Welche Kartenart dieser Motor zeigt. */
    val kind: MapKind

    /**
     * Lädt die Karte [source] (Art [kind]; erneuter Aufruf ersetzt sie). [onMapLoaded] läuft, sobald die Grundkarte
     * steht (Kamera setzen: vorher gesetzt, ging sie beim Kaltstart verloren, N6); danach kommen die eigenen Ebenen und
     * der Standort-Pfeil, zuletzt [onReady].
     */
    fun showMap(source: MapSource, onMapLoaded: () -> Unit, onReady: () -> Unit)

    /** Mitte, Zoom und Drehung der Ansicht; null, solange die Karte noch nicht bereit ist. */
    fun position(): MapPosition?

    /** Was die Ansicht gerade zeigt, gedreht oder geneigt das umschließende Rechteck ([VisibleBox]); null, solange die Karte noch nicht bereit ist. */
    fun visibleBox(): GeoBox?

    /** Ansicht sofort auf [center] setzen: Norden oben, ohne Neigung. */
    fun moveTo(center: GeoPoint, zoom: Double)

    /** Ansicht sofort auf [position] setzen, mit Drehung (Wechsel des Kartenmotors, „Näher heran“). Neigung und Folgen bleiben. */
    fun setPosition(position: MapPosition)

    /** Zu einer Stelle gleiten. */
    fun easeTo(point: GeoPoint, zoom: Double, durationMs: Int)

    /**
     * So gleiten, dass alle [points] (mindestens zwei verschiedene) in [area] liegen, höchstens bis Zoom [closest]; die
     * Drehung bleibt. [area] wird erst gefragt, wenn es losgeht: Vorher hat die Ansicht womöglich noch keine Größe.
     */
    fun easeToAll(points: List<GeoPoint>, area: () -> MapArea, closest: Double, durationMs: Int)

    /** Um [steps] Stufen hinein- (+) oder herauszoomen (−), um die Bildmitte; „Folgen“ und die Drehung bleiben. */
    fun zoomBy(steps: Int)

    /**
     * Meldet auf dem UI-Thread, wie viele Meter ein Bildpunkt in der Bildmitte zeigt (für [ScaleBar]): einmal, sobald
     * die Karte bereit ist, danach bei jeder sichtbaren Änderung.
     */
    fun onMetersPerPixelChanged(listener: (Double) -> Unit)

    /** Meldet die Drehung der Karte in Grad: einmal sofort, danach bei jeder Kamerabewegung. */
    fun onBearingChanged(listener: (Float) -> Unit)

    /** Meldet, wenn der Nutzer beginnt, die Karte zu verschieben, zu zoomen oder zu drehen. */
    fun onUserGesture(listener: () -> Unit)

    /** Tippen und langes Tippen auf die Karte. */
    fun setTapListener(listener: MapTapListener)

    /** Kartenbild des Ausschnitts [region] von [source] für „Track als Bild“; null, wenn es nicht gelingt. */
    suspend fun image(source: MapSource, region: GeoBox): MapImage?

    // Lebenszyklus der Activity, unverändert weitergereicht.
    fun onStart()
    fun onResume()
    fun onPause()
    fun onStop()
    fun onLowMemory()
    fun onDestroy()
    fun onSaveInstanceState(outState: Bundle)
}

/**
 * Eigene Ebenen über der Grundkarte, von unten nach oben: gespeicherte Tracks, laufende Aufzeichnung, geführte Linie
 * (Navigation bzw. Track folgen), Punkte, Routenplaner, Markierung eingegebener Koordinaten. Der Standort-Pfeil liegt
 * über allem. Was gesetzt wird, bevor die Karte geladen ist, erscheint mit ihr.
 */
interface MapLayers {
    /**
     * Gespeicherte, sichtbare Tracks [ids] zeigen. [fingerprints] = Stand aller Tracks mit Punkten; damit erkennt der
     * Kartenmotor Linien, die er schon kennt. Nur für die übrigen ruft er einmal [readPoints] (auch mit leerer Liste).
     * Nicht nebenläufig aufrufen.
     */
    suspend fun showSavedTracks(
        ids: List<Long>,
        fingerprints: List<TrackFingerprint>,
        readPoints: suspend (missing: List<Long>) -> List<TrackPointEntity>,
    )

    /** Linie der laufenden Aufzeichnung; Abschnitte (Pausen) trennen die Linie. Leer = keine Linie. */
    fun showRecording(points: List<TrackPointEntity>)

    /** Geführte Linie der Navigation; null = keine. */
    fun showGuidedLine(line: List<GeoPoint>?)

    /** Eigene Punkte mit Symbol und Name. [selected] = der gewählte Punkt, nicht in [points]: liegt obenauf, und ein Tipp auf sein Symbol trifft ihn. */
    fun showPoints(points: List<PointEntity>, selected: PointEntity?)

    /** Routenplaner: berechnete Linie [route], Luftlinien [offRoad] abseits von Wegen und Planerpunkte ([plan] null = keine). */
    fun showPlan(route: List<GeoPoint>, offRoad: List<OffRoad>, plan: RoutePlan?)

    /** Markierung eingegebener Koordinaten; null = keine. */
    fun showTarget(point: GeoPoint?)
}

/** Ein Tippen auf die Karte: die Stelle und was dort liegt (den Treffer-Test macht der Kartenmotor). */
interface MapTap {
    val point: GeoPoint

    /** Index des Planerpunkts unter der Stelle (großzügig, für ältere Hände), sonst null. */
    fun plannerPointIndex(): Int?

    /** Id des eigenen Punkts unter der Stelle, sonst null. */
    fun pointId(): Long?
}

interface MapTapListener {
    fun onLongPress(point: GeoPoint)

    /** true = das Tippen ist verbraucht. */
    fun onTap(tap: MapTap): Boolean
}

/**
 * Kartenbild eines Ausschnitts; [kind] = Kartenart (bestimmt die Quellenangabe im Bild), [pixelOf] rechnet eine Stelle
 * (Breite, Länge) in Bildpunkte dieses Bildes um.
 */
class MapImage(val bitmap: Bitmap, val kind: MapKind, val pixelOf: (lat: Double, lon: Double) -> ImagePoint)
