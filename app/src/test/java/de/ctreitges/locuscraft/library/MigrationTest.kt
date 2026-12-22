package de.ctreitges.locuscraft.library

import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Migration 1 → 2 mit den eingecheckten Schemas (app/schemas): Room prüft danach Tabellen, Spalten und Indizes
 * gegen Version 2; vorhandene Tracks und Punkte aus Version 1 bleiben unverändert erhalten.
 */
// Context7: Room 3.0 „Test a single migration“ — MigrationTestHelper(instrumentation, file, driver, databaseClass).
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation = instrumentation,
        file = instrumentation.targetContext.getDatabasePath("migration-test"),
        driver = AndroidSQLiteDriver(),
        databaseClass = AppDatabase::class,
    )

    @Test
    fun migrate1To2() = runTest {
        helper.createDatabase(1).apply {
            execSQL("INSERT INTO track (id, name, startedAtMillis) VALUES (1, 'Alt', 1700000000000)")
            execSQL("INSERT INTO track_point (trackId, lat, lon, timeMillis, altitudeM) VALUES (1, 50.1, 6.9, 1700000001000, 420.5)")
            execSQL("INSERT INTO track_point (trackId, lat, lon, timeMillis, altitudeM) VALUES (1, 50.2, 7.0, 1700000002000, NULL)")
            close()
        }

        val db = helper.runMigrationsAndValidate(2, listOf(Migrations.MIGRATION_1_2))

        db.prepare(
            "SELECT name, startedAtMillis, description, activity, state, folderId, activeMillis, resumedAtMillis, endedAtMillis FROM track",
        ).use {
            it.step()
            assertEquals("Alt", it.getText(0))
            assertEquals(1700000000000L, it.getLong(1))
            assertEquals("", it.getText(2))
            assertEquals("WALK", it.getText(3))
            assertEquals("SAVED", it.getText(4))
            assertEquals(true, it.isNull(5))
            assertEquals(0L, it.getLong(6))
            assertEquals(true, it.isNull(7))
            assertEquals(true, it.isNull(8))
        }
        db.prepare("SELECT lat, lon, timeMillis, altitudeM, segment FROM track_point ORDER BY id").use {
            it.step()
            assertEquals(50.1, it.getDouble(0), 0.0)
            assertEquals(6.9, it.getDouble(1), 0.0)
            assertEquals(1700000001000L, it.getLong(2))
            assertEquals(420.5, it.getDouble(3), 0.0)
            assertEquals(0L, it.getLong(4))
            it.step()
            assertEquals(true, it.isNull(3))
        }
        db.prepare("SELECT COUNT(*) FROM folder").use {
            it.step()
            assertEquals(0L, it.getLong(0))
        }
        db.close()
    }

    /** Stand aus Teil 2 (Ordner, gespeicherter Track mit zwei Abschnitten) bleibt erhalten und ist danach sichtbar. */
    @Test
    fun migrate2To3() = runTest {
        helper.createDatabase(2).apply {
            execSQL("INSERT INTO folder (id, name) VALUES (1, 'Eifel')")
            execSQL(
                "INSERT INTO track (id, name, startedAtMillis, description, activity, state, folderId, activeMillis) " +
                    "VALUES (1, 'Runde', 1700000000000, 'schön', 'BIKE', 'SAVED', 1, 331000)",
            )
            execSQL("INSERT INTO track_point (trackId, lat, lon, timeMillis, altitudeM, segment) VALUES (1, 50.1, 6.9, 1700000001000, NULL, 0)")
            execSQL("INSERT INTO track_point (trackId, lat, lon, timeMillis, altitudeM, segment) VALUES (1, 50.2, 7.0, 1700000002000, 410.0, 1)")
            close()
        }

        val db = helper.runMigrationsAndValidate(3, listOf(Migrations.MIGRATION_2_3))

        db.prepare("SELECT name, visible FROM folder").use {
            it.step()
            assertEquals("Eifel", it.getText(0))
            assertEquals(1L, it.getLong(1))
        }
        db.prepare("SELECT name, description, activity, state, folderId, activeMillis, visible FROM track").use {
            it.step()
            assertEquals("Runde", it.getText(0))
            assertEquals("schön", it.getText(1))
            assertEquals("BIKE", it.getText(2))
            assertEquals("SAVED", it.getText(3))
            assertEquals(1L, it.getLong(4))
            assertEquals(331000L, it.getLong(5))
            assertEquals(1L, it.getLong(6))
        }
        db.prepare("SELECT COUNT(*), SUM(segment) FROM track_point").use {
            it.step()
            assertEquals(2L, it.getLong(0))
            assertEquals(1L, it.getLong(1))
        }
        db.prepare("SELECT COUNT(*) FROM point").use {
            it.step()
            assertEquals(0L, it.getLong(0))
        }
        // Neue Tabelle mit Fremdschlüssel: Ordner löschen nimmt seine Punkte mit
        db.execSQL("PRAGMA foreign_keys = ON")
        db.execSQL("INSERT INTO point (name, lat, lon, symbol, note, folderId, visible, createdAtMillis) VALUES ('Quelle', 50.0, 7.0, 'WATER', '', 1, 1, 1)")
        db.execSQL("DELETE FROM folder WHERE id = 1")
        db.prepare("SELECT COUNT(*) FROM point").use {
            it.step()
            assertEquals(0L, it.getLong(0))
        }
        db.close()
    }

    /** Daten aus PR #2 (Version 1) überstehen beide Schritte hintereinander. */
    @Test
    fun migrate1To3() = runTest {
        helper.createDatabase(1).apply {
            execSQL("INSERT INTO track (id, name, startedAtMillis) VALUES (1, 'Alt', 1700000000000)")
            execSQL("INSERT INTO track_point (trackId, lat, lon, timeMillis, altitudeM) VALUES (1, 50.1, 6.9, 1700000001000, 420.5)")
            close()
        }

        val db = helper.runMigrationsAndValidate(3, Migrations.ALL.toList())

        db.prepare("SELECT t.name, t.state, t.visible, COUNT(p.id) FROM track t JOIN track_point p ON p.trackId = t.id GROUP BY t.id").use {
            it.step()
            assertEquals("Alt", it.getText(0))
            assertEquals("SAVED", it.getText(1))
            assertEquals(1L, it.getLong(2))
            assertEquals(1L, it.getLong(3))
        }
        db.close()
    }

    /**
     * M2a Teil 3 (Routenplaner): Vorbestand aus Version 3 — Ordner, gespeicherter Track mit Trackpunkten, laufende
     * Aufzeichnung, eigener Punkt — bleibt Feld für Feld unverändert; alte Tracks sind danach Art TRACK ohne Planwerte.
     */
    @Test
    fun migrate3To4() = runTest {
        helper.createDatabase(3).apply {
            execSQL("INSERT INTO folder (id, name, visible) VALUES (1, 'Eifel', 0)")
            execSQL(
                "INSERT INTO track (id, name, startedAtMillis, description, activity, state, folderId, activeMillis, " +
                    "resumedAtMillis, endedAtMillis, visible) VALUES (1, 'Runde', 1700000000000, 'schön', 'BIKE', 'SAVED', 1, 331000, NULL, 1700000400000, 0)",
            )
            execSQL(
                "INSERT INTO track (id, name, startedAtMillis, description, activity, state, folderId, activeMillis, " +
                    "resumedAtMillis, endedAtMillis, visible) VALUES (2, 'Läuft', 1700001000000, '', 'WALK', 'RECORDING', NULL, 5000, 1700001005000, NULL, 1)",
            )
            execSQL("INSERT INTO track_point (trackId, lat, lon, timeMillis, altitudeM, segment) VALUES (1, 50.1, 6.9, 1700000001000, 412.5, 0)")
            execSQL("INSERT INTO track_point (trackId, lat, lon, timeMillis, altitudeM, segment) VALUES (1, 50.2, 7.0, 1700000002000, NULL, 1)")
            execSQL(
                "INSERT INTO point (id, name, lat, lon, symbol, note, folderId, visible, createdAtMillis) " +
                    "VALUES (1, 'Quelle', 50.3, 6.95, 'WATER', 'kalt', 1, 1, 1700000000500)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(4, listOf(Migrations.MIGRATION_3_4))

        db.prepare(
            "SELECT id, name, startedAtMillis, description, activity, state, folderId, activeMillis, resumedAtMillis, " +
                "endedAtMillis, visible, kind, plannedDurationS, plannedAscentM FROM track ORDER BY id",
        ).use {
            it.step()
            assertEquals(1L, it.getLong(0))
            assertEquals("Runde", it.getText(1))
            assertEquals(1700000000000L, it.getLong(2))
            assertEquals("schön", it.getText(3))
            assertEquals("BIKE", it.getText(4))
            assertEquals("SAVED", it.getText(5))
            assertEquals(1L, it.getLong(6))
            assertEquals(331000L, it.getLong(7))
            assertEquals(true, it.isNull(8))
            assertEquals(1700000400000L, it.getLong(9))
            assertEquals(0L, it.getLong(10))
            assertEquals("TRACK", it.getText(11))
            assertEquals(true, it.isNull(12))
            assertEquals(true, it.isNull(13))
            it.step()
            assertEquals("Läuft", it.getText(1))
            assertEquals("RECORDING", it.getText(5))
            assertEquals(1700001005000L, it.getLong(8))
            assertEquals("TRACK", it.getText(11))
        }
        db.prepare("SELECT trackId, lat, lon, timeMillis, altitudeM, segment FROM track_point ORDER BY id").use {
            it.step()
            assertEquals(1L, it.getLong(0))
            assertEquals(50.1, it.getDouble(1), 0.0)
            assertEquals(6.9, it.getDouble(2), 0.0)
            assertEquals(1700000001000L, it.getLong(3))
            assertEquals(412.5, it.getDouble(4), 0.0)
            assertEquals(0L, it.getLong(5))
            it.step()
            assertEquals(true, it.isNull(4))
            assertEquals(1L, it.getLong(5))
        }
        db.prepare("SELECT name, visible FROM folder").use {
            it.step()
            assertEquals("Eifel", it.getText(0))
            assertEquals(0L, it.getLong(1))
        }
        db.prepare("SELECT name, lat, lon, symbol, note, folderId, visible, createdAtMillis FROM point").use {
            it.step()
            assertEquals("Quelle", it.getText(0))
            assertEquals(50.3, it.getDouble(1), 0.0)
            assertEquals(6.95, it.getDouble(2), 0.0)
            assertEquals("WATER", it.getText(3))
            assertEquals("kalt", it.getText(4))
            assertEquals(1L, it.getLong(5))
            assertEquals(1L, it.getLong(6))
            assertEquals(1700000000500L, it.getLong(7))
        }
        db.close()
    }

    /** Daten aus PR #2 (Version 1) überstehen alle drei Schritte hintereinander. */
    @Test
    fun migrate1To4() = runTest {
        helper.createDatabase(1).apply {
            execSQL("INSERT INTO track (id, name, startedAtMillis) VALUES (1, 'Alt', 1700000000000)")
            execSQL("INSERT INTO track_point (trackId, lat, lon, timeMillis, altitudeM) VALUES (1, 50.1, 6.9, 1700000001000, 420.5)")
            close()
        }

        val db = helper.runMigrationsAndValidate(4, Migrations.ALL.toList())

        db.prepare("SELECT t.name, t.state, t.visible, t.kind, COUNT(p.id) FROM track t JOIN track_point p ON p.trackId = t.id GROUP BY t.id").use {
            it.step()
            assertEquals("Alt", it.getText(0))
            assertEquals("SAVED", it.getText(1))
            assertEquals(1L, it.getLong(2))
            assertEquals("TRACK", it.getText(3))
            assertEquals(1L, it.getLong(4))
        }
        db.close()
    }

    /**
     * M3c Teil 3 (Foto-Punkt): Vorbestand aus Version 4 — Ordner, Track mit Trackpunkten, geplante Route, zwei Punkte
     * (mit und ohne Ordner) — bleibt Feld für Feld unverändert; Punkte haben danach kein Foto, ein neues lässt sich setzen.
     */
    @Test
    fun migrate4To5() = runTest {
        helper.createDatabase(4).apply {
            execSQL("INSERT INTO folder (id, name, visible) VALUES (1, 'Eifel', 0)")
            execSQL(
                "INSERT INTO track (id, name, startedAtMillis, description, activity, state, folderId, activeMillis, " +
                    "resumedAtMillis, endedAtMillis, visible, kind, plannedDurationS, plannedAscentM) " +
                    "VALUES (1, 'Runde', 1700000000000, 'schön', 'BIKE', 'SAVED', 1, 331000, NULL, 1700000400000, 0, 'TRACK', NULL, NULL)",
            )
            execSQL(
                "INSERT INTO track (id, name, startedAtMillis, description, activity, state, folderId, activeMillis, " +
                    "resumedAtMillis, endedAtMillis, visible, kind, plannedDurationS, plannedAscentM) " +
                    "VALUES (2, 'Daun', 1700001000000, '', 'WALK', 'SAVED', NULL, 0, NULL, NULL, 1, 'ROUTE', 5400, 210)",
            )
            execSQL("INSERT INTO track_point (trackId, lat, lon, timeMillis, altitudeM, segment) VALUES (1, 50.1, 6.9, 1700000001000, 412.5, 0)")
            execSQL("INSERT INTO track_point (trackId, lat, lon, timeMillis, altitudeM, segment) VALUES (2, 50.2, 7.0, 0, NULL, 1)")
            execSQL(
                "INSERT INTO point (id, name, lat, lon, symbol, note, folderId, visible, createdAtMillis) " +
                    "VALUES (1, 'Quelle', 50.3, 6.95, 'WATER', 'kalt', 1, 1, 1700000000500)",
            )
            execSQL(
                "INSERT INTO point (id, name, lat, lon, symbol, note, folderId, visible, createdAtMillis) " +
                    "VALUES (2, 'Bank', 50.31, 6.96, 'PIN', '', NULL, 0, 1700000000600)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(5, listOf(Migrations.MIGRATION_4_5))

        db.prepare("SELECT id, name, lat, lon, symbol, note, folderId, visible, createdAtMillis, photo FROM point ORDER BY id").use {
            it.step()
            assertEquals(1L, it.getLong(0))
            assertEquals("Quelle", it.getText(1))
            assertEquals(50.3, it.getDouble(2), 0.0)
            assertEquals(6.95, it.getDouble(3), 0.0)
            assertEquals("WATER", it.getText(4))
            assertEquals("kalt", it.getText(5))
            assertEquals(1L, it.getLong(6))
            assertEquals(1L, it.getLong(7))
            assertEquals(1700000000500L, it.getLong(8))
            assertEquals(true, it.isNull(9))
            it.step()
            assertEquals("Bank", it.getText(1))
            assertEquals(true, it.isNull(6))
            assertEquals(0L, it.getLong(7))
            assertEquals(true, it.isNull(9))
        }
        db.prepare(
            "SELECT name, description, activity, state, folderId, activeMillis, endedAtMillis, visible, kind, plannedDurationS, " +
                "plannedAscentM FROM track ORDER BY id",
        ).use {
            it.step()
            assertEquals("Runde", it.getText(0))
            assertEquals("schön", it.getText(1))
            assertEquals("BIKE", it.getText(2))
            assertEquals("SAVED", it.getText(3))
            assertEquals(1L, it.getLong(4))
            assertEquals(331000L, it.getLong(5))
            assertEquals(1700000400000L, it.getLong(6))
            assertEquals(0L, it.getLong(7))
            assertEquals("TRACK", it.getText(8))
            it.step()
            assertEquals("Daun", it.getText(0))
            assertEquals("ROUTE", it.getText(8))
            assertEquals(5400L, it.getLong(9))
            assertEquals(210L, it.getLong(10))
        }
        db.prepare("SELECT trackId, lat, lon, timeMillis, altitudeM, segment FROM track_point ORDER BY id").use {
            it.step()
            assertEquals(1L, it.getLong(0))
            assertEquals(412.5, it.getDouble(4), 0.0)
            assertEquals(0L, it.getLong(5))
            it.step()
            assertEquals(2L, it.getLong(0))
            assertEquals(0L, it.getLong(3))
            assertEquals(true, it.isNull(4))
            assertEquals(1L, it.getLong(5))
        }
        db.prepare("SELECT name, visible FROM folder").use {
            it.step()
            assertEquals("Eifel", it.getText(0))
            assertEquals(0L, it.getLong(1))
        }
        // Neue Spalte nimmt einen Dateinamen auf
        db.execSQL("UPDATE point SET photo = 'pt-0123456789abcdef0123456789abcdef.jpg' WHERE id = 1")
        db.prepare("SELECT photo FROM point WHERE id = 1").use {
            it.step()
            assertEquals("pt-0123456789abcdef0123456789abcdef.jpg", it.getText(0))
        }
        db.close()
    }

    /** Daten aus PR #2 (Version 1) überstehen alle vier Schritte hintereinander. */
    @Test
    fun migrate1To5() = runTest {
        helper.createDatabase(1).apply {
            execSQL("INSERT INTO track (id, name, startedAtMillis) VALUES (1, 'Alt', 1700000000000)")
            execSQL("INSERT INTO track_point (trackId, lat, lon, timeMillis, altitudeM) VALUES (1, 50.1, 6.9, 1700000001000, 420.5)")
            close()
        }

        val db = helper.runMigrationsAndValidate(5, Migrations.ALL.toList())

        db.prepare("SELECT t.name, t.state, t.kind, COUNT(p.id) FROM track t JOIN track_point p ON p.trackId = t.id GROUP BY t.id").use {
            it.step()
            assertEquals("Alt", it.getText(0))
            assertEquals("SAVED", it.getText(1))
            assertEquals("TRACK", it.getText(2))
            assertEquals(1L, it.getLong(3))
        }
        db.prepare("SELECT COUNT(*) FROM point WHERE photo IS NOT NULL").use {
            it.step()
            assertEquals(0L, it.getLong(0))
        }
        db.close()
    }
}
