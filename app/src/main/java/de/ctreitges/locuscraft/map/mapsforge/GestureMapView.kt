package de.ctreitges.locuscraft.map.mapsforge

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.model.MapViewPosition
import org.mapsforge.map.view.InputListener
import kotlin.math.pow

/**
 * Mapsforge-Kartenansicht, die Gesten des Nutzers unterscheidet (Goal 2026-12-08-trailscout-mapsforge, Teil 4):
 * Verschieben beendet das Folgen, die Zwei-Finger-Drehung macht aus dem Drehmodus „frei gedreht“, Zoomen ändert beides
 * nicht — auch nicht ein kurzer Griff mit zwei Fingern, der weder zoomt noch dreht. Mapsforge meldet nur „Verschieben
 * beginnt“ und „Zoomen beginnt“ ([InputListener]) — auch ein Zoom meldet zuerst ein Verschieben, und die Drehung
 * meldet nichts. Darum wird je Berührungs-Ereignis ausgewertet, was die Gestenerkennung von Mapsforge daraus gemacht
 * hat.
 */
// Context7: Mapsforge (/mapsforge/mapsforge) — Signaturen aus mapsforge-map-android 0.25.0-sources.jar:
// MapView.onTouchEvent ruft TouchGestureHandler (Drehung: MapView.rotate, ohne InputListener), onScroll →
// onMoveEvent, onScaleBegin und Doppeltippen → onMoveEvent + onZoomEvent; getTouchGestureHandler().setRotationEnabled.
internal class GestureMapView(context: Context) : MapView(context) {
    /** Der Nutzer verschiebt die Karte mit einem Finger. */
    var onPan: () -> Unit = {}

    /** Der Nutzer dreht die Karte mit zwei Fingern. */
    var onRotate: () -> Unit = {}

    /** Alle Finger sind wieder oben. */
    var onTouchEnd: () -> Unit = {}

    private var moved = false
    private var zoomed = false

    /** In der laufenden Berührung lag schon ein zweiter Finger auf der Karte. */
    private var secondFinger = false

    init {
        model.mapViewPosition.stopScaleAtZoomLevelMax()
        touchGestureHandler.isRotationEnabled = true
        addInputListener(object : InputListener {
            override fun onMoveEvent() {
                moved = true
            }

            override fun onZoomEvent() {
                zoomed = true
            }
        })
    }

    @SuppressLint("ClickableViewAccessibility") // Tippen behandelt Mapsforge (TapLayer); performClick gibt es hier nicht
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> secondFinger = false
            MotionEvent.ACTION_POINTER_DOWN -> secondFinger = true
        }
        moved = false
        zoomed = false
        val before = mapRotation?.degrees ?: 0f
        val handled = super.onTouchEvent(event)
        if ((mapRotation?.degrees ?: 0f) != before) onRotate()
        if (isPan(moved, zoomed, event.pointerCount, secondFinger)) onPan()
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) onTouchEnd()
        return handled
    }

    /**
     * Schwung eines Wischers anhalten: Mapsforge beendet ihn sonst erst bei der nächsten Berührung und schöbe die Karte
     * nach „Folgen“ wieder vom Standort weg (/code-review PR #42). `destroy()` nimmt dort nur die anstehenden
     * Schwung-Schritte aus der Warteschlange (TouchGestureHandler.java, 0.25.0); der Handler bleibt benutzbar.
     */
    fun stopFling() = touchGestureHandler.destroy()
}

/**
 * Zwei-Finger-Zoom endet an der größten Zoomstufe (Todo 01a25a74-0228, ZoomLimitTest). Mapsforge vergrößert beim
 * Ziehen das Kartenbild ohne Grenze — `TouchGestureHandler.onScale` → `setScaleFactorAdjustment`, `setScaleFactor`
 * klemmt nur nach unten — und springt erst beim Loslassen auf `zoomLevelMax` zurück. Darum den Maßstab nach jeder
 * Änderung bei 2^zoomLevelMax festhalten; das erneute Melden sieht den geklemmten Wert und tut nichts mehr.
 */
// Context7: Mapsforge (/mapsforge/mapsforge, 0.25.0) — Signaturen aus mapsforge-map(-android)-0.25.0-sources.jar:
// MapViewPosition.getScaleFactor/setScaleFactor, getZoomLevelMax, Observable.addObserver (CopyOnWriteArrayList).
internal fun MapViewPosition.stopScaleAtZoomLevelMax() = addObserver {
    val max = 2.0.pow(zoomLevelMax.toInt())
    if (scaleFactor > max) scaleFactor = max
}

/**
 * Verschieben mit einem Finger: Mapsforge meldete in diesem Berührungs-Ereignis ein Verschieben, aber kein Zoomen
 * (Zoomen mit zwei Fingern und Doppeltippen melden beides). Lag in dieser Berührung schon ein zweiter Finger auf der
 * Karte ([secondFinger]), zählt es nicht: Unterhalb der Schwellen für Zoom (20 %) und Drehung (15°) verschiebt der
 * letzte Finger beim Abheben die Karte um wenige Bildpunkte — sie kommt beim Folgen mit „Finger oben“ zurück.
 */
internal fun isPan(moved: Boolean, zoomed: Boolean, pointers: Int, secondFinger: Boolean): Boolean =
    moved && !zoomed && pointers == 1 && !secondFinger
