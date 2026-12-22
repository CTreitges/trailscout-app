package de.ctreitges.locuscraft.library

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

// Context7: Room 3.0 „Migrating database versions“ — Migration(start, end) mit suspend migrate(SQLiteConnection);
// SQL ausgeschrieben statt Konstanten, damit eine alte Migration auch nach späteren Änderungen gleich bleibt.
object Migrations {
    /**
     * 1 → 2 (Teil 2, Aufzeichnung): Ordner-Tabelle, Aufzeichnungszustand und Angaben am Track, Abschnitt je Punkt.
     * Nur hinzufügen, nichts umbauen: vorhandene Tracks gelten als gespeichert (SAVED), Gehen, ohne Ordner.
     */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `folder` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL)",
            )
            connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_folder_name` ON `folder` (`name`)")
            connection.execSQL("ALTER TABLE `track` ADD COLUMN `description` TEXT NOT NULL DEFAULT ''")
            connection.execSQL("ALTER TABLE `track` ADD COLUMN `activity` TEXT NOT NULL DEFAULT 'WALK'")
            connection.execSQL("ALTER TABLE `track` ADD COLUMN `state` TEXT NOT NULL DEFAULT 'SAVED'")
            connection.execSQL("ALTER TABLE `track` ADD COLUMN `folderId` INTEGER")
            connection.execSQL("ALTER TABLE `track` ADD COLUMN `activeMillis` INTEGER NOT NULL DEFAULT 0")
            connection.execSQL("ALTER TABLE `track` ADD COLUMN `resumedAtMillis` INTEGER")
            connection.execSQL("ALTER TABLE `track` ADD COLUMN `endedAtMillis` INTEGER")
            connection.execSQL("ALTER TABLE `track_point` ADD COLUMN `segment` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * 2 → 3 (Teil 3, Punkte und Bibliothek): Sichtbarkeit an Ordner und Track (alles bleibt sichtbar), neue Tabelle
     * `point` für eigene Punkte. Nur hinzufügen: vorhandene Tracks, Trackpunkte und Ordner bleiben unverändert.
     */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `folder` ADD COLUMN `visible` INTEGER NOT NULL DEFAULT 1")
            connection.execSQL("ALTER TABLE `track` ADD COLUMN `visible` INTEGER NOT NULL DEFAULT 1")
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `point` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                    "`lat` REAL NOT NULL, `lon` REAL NOT NULL, `symbol` TEXT NOT NULL, `note` TEXT NOT NULL, " +
                    "`folderId` INTEGER, `visible` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, " +
                    "FOREIGN KEY(`folderId`) REFERENCES `folder`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_point_folderId` ON `point` (`folderId`)")
        }
    }

    /**
     * 3 → 4 (M2a Teil 3, Routenplaner): Art des Tracks und Planwerte. Nur hinzufügen: vorhandene Tracks gelten als
     * TRACK ohne Planwerte; Trackpunkte, Punkte und Ordner bleiben unverändert.
     */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `track` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'TRACK'")
            connection.execSQL("ALTER TABLE `track` ADD COLUMN `plannedDurationS` INTEGER")
            connection.execSQL("ALTER TABLE `track` ADD COLUMN `plannedAscentM` INTEGER")
        }
    }

    /**
     * 4 → 5 (M3c Teil 3, Foto-Punkt): Spalte `photo` am Punkt (Dateiname, NULL = ohne Foto). Nur hinzufügen: vorhandene
     * Punkte bleiben ohne Foto; Tracks, Trackpunkte und Ordner bleiben unverändert.
     */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `point` ADD COLUMN `photo` TEXT")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
}
