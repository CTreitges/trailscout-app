package de.ctreitges.locuscraft.coordinates

import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.share.LocationShare
import de.ctreitges.locuscraft.track.GeoPoint

/** Die ganze Fehlerklasse aus der Prüfung von TF-FIND: Texte mit einer Position und Suchtexte, die nur so ähnlich aussehen. */
internal object PositionTexts {
    val HERE = GeoPoint(50.3467, 6.9534)

    /** Vorlage wie `share_location_text`: der Text, den die App selbst unter „Mein Standort“ teilt. */
    val SHARED = LocationShare.text(
        LocationFix(HERE, 8f, 1_700_000_000_000),
        "Mein Standort:\n%1\$s\n%2\$s\nGenauigkeit %3\$s, gemessen %4\$s\nKarte: %5\$s\n%6\$s", "unbekannt",
    )

    /** Mit Zusätzen, aber eindeutig [HERE]. */
    val READABLE = listOf(
        "50.3467, 6.9534", "50,3467,6,9534", "50.3467\u00A06.9534",
        LocationShare.geoUri(HERE), "geo:50.3467,6.9534", "geo:0,0?q=50.3467,6.9534", LocationShare.osmLink(HERE),
        "https://maps.google.com/?q=50.3467,6.9534", "https://maps.google.com/?q=50.3467%2C6.9534", "50%2E3467%2c%206%2E9534", "50.3467%C2%B0N 6.9534%C2%B0E",
        "https://www.google.com/maps/@50.3467,6.9534,17z",
        "(50.3467, 6.9534)", "[50.3467; 6.9534]", "50.3467, 6.9534.", "50.3467, 6.9534,", "\u200E50.3467, 6.9534", "50.3467, 6.9534\uFEFF",
        "50.34\u200B67, 6.9534", "５０.３４６７, ６.９５３４", "50.3467\n6.9534", "50.3467,\n6.9534\n",
        "Koordinaten: 50.3467, 6.9534", "50.3467, 6.9534 Nürburg", "Nürburg 50,3467 6,9534",
        "Breite 50.3467 Länge 6.9534", "Länge: 6,9534 Breite: 50,3467", "lat=50.3467 lon=6.9534", "Latitude 50.3467, Longitude 6.9534",
        "50.3467 Nord, 6.9534 Ost", "50.3467 north 6.9534 east", "50,3467° nördlicher Breite, 6,9534° östlicher Länge",
        "Breite 50.3467° N, Länge 6.9534° O", "Parkplatz N 50.3467 E 6.9534",
        "50° 20' 48,12\" Nord, 6° 57' 12,24\" Ost", "50 Grad 20,802 Minuten Nord 6 Grad 57,204 Minuten Ost", "Cache: N50 20.802 E6 57.204",
        "Treffpunkt 50° 20.802' 6° 57.204'", "Treffpunkt 50° 20' 48.12, 6° 57' 12.24",
        SHARED, SHARED.replace("\n", " "), *SHARED.lines().filter { "Gen" !in it && "Mein" !in it }.toTypedArray(),
    )

    /** Position darin, aber nicht sicher lesbar oder nicht möglich. */
    val UNREADABLE = listOf(
        "32U 354321 5578901", "32 U 354321 5578901 Nürburg", "UTM 32N E 354321 N 5578901", "354321 5578901", "32ULB5432178901", "32U LB 54321 78901",
        "9F29VXW2+MJ", "https://maps.app.goo.gl/AbCdEf", "///apfel.birne.kirsche",
        "95.1234, 200.5678", "Punkt 95.1234, 200.5678", "100, 200", "N 95 E 200", "N 50° 75' E 6° 80'",
        "O 6.9534, 50.3467", "6.9534, 50.3467 N", "50.3467 N 6.9534", "50.3467 und 6.9534", "50.3467-6.9534 Nürburg", "50.3467",
        "50.3467, 7 Nürburg", "Start 50.3467, 6.9534 Ziel 50.3829, 6.9306", "Punkt 50 23 10 7 0 40", "50:23:10 / 7:00:40", "50d20m48s 6d57m12s",
        // Leerzeichen am Dezimalzeichen (Prüfung 2 von TF-FIND)
        "50, 3467 6, 9534", "50. 3467, 6. 9534", "50, 3467, 6, 9534 Nürburg", "Nürburg 50, 3467 6, 9534", "50 ,3467 6 ,9534", "50, 3467 6,9534 Nürburg",
        "50, 3467 und 6, 9534", "N 50, 3467 E 6, 9534", "50, 3467 Nord 6, 9534 Ost", "50, 3467° N, 6, 9534° O", "Breite 50, 3467 Länge 6, 9534",
        "Breite: 50, 3467; Länge: 6, 9534 Nürburg", "-33, 8568 -70, 6693", "Parkplatz 50,\u00A03467 / 6,\u00A09534",
        "https://www.google.com/maps/place/x/@50.3,6.9,12z/data=!3d50.3467!4d6.9534",
    )

    /** Gewöhnliche Suchtexte: Sie dürfen weiter ins Internet. */
    val SEARCHES = listOf(
        "Hauptstraße 12, 53520 Adenau", "Hauptstraße 12,53520 Adenau", "Hauptstrasse 12,8000 Zürich", "Hauptstraße 12-14, 53520 Adenau", "12-14",
        "Hauptstraße 12 e, 53520 Adenau", "B 257", "L 10, Adenau", "L 10 / B 257", "A 61", "A 61 Nord", "S 3 Ost", "Haus 3 Nord", "Eifelsteig Etappe 7",
        "Eifelsteig km 12,5", "Straße des 17. Juni 135, 10623 Berlin", "Breite Straße 5, 53520 Adenau", "Lange Straße 3", "St. Goar", "Nürburg",
        "Nord-Ostsee-Kanal", "Westerwald", "360° Panorama", "100 % Natur", "Q 7, 24 Mannheim", "53520", "Adenau-Ost 5", "Café Nr. 1", "Höhe 747 m",
        "Hauptstraße 12, 53520 Adenau, Bahnhofstraße 3, 53518 Adenau", "Hauptstraße 10, 12, 14, 53520 Adenau", "Hauptstrasse 12, 8000 Zürich",
        "Hauptstraße 12, 53520 Adenau, 2. Stock", "Ringstraße 5, 1010 Wien und Hauptstraße 7, 8010 Graz", "Fest am 24. 12. 2026", "Q 7, 24, 68161 Mannheim",
    )
}
