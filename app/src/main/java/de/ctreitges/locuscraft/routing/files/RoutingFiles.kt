package de.ctreitges.locuscraft.routing.files

import android.content.Context
import de.ctreitges.locuscraft.routing.BRouterEngine
import java.io.File

/**
 * Android-Seite des Routings: Ordner im App-Speicher und Profile aus den Assets. BRouter liest Profile und
 * `lookups.dat` nur als Dateien, deshalb kopiert [engine] sie aus den Assets (nur wenn sie sich unterscheiden —
 * nach einem App-Update kommt so die neue Fassung an).
 */
object RoutingFiles {
    private const val ASSET_DIR = "brouter/profiles2"

    /** Ordner der Routing-Kacheln (`.rd5`); Teil 2 lädt sie dorthin. */
    fun segmentDir(context: Context): File = File(context.filesDir, "brouter/segments4").apply { mkdirs() }

    fun profileDir(context: Context): File = File(context.filesDir, "brouter/profiles2").apply { mkdirs() }

    /**
     * Engine mit aktuellen Profilen; im Hintergrund aufrufen (liest Assets). Synchronisiert: zwei Berechnungen nach
     * einem App-Update dürfen sich beim Kopieren nicht in die Quere kommen (Review PR #13).
     */
    @Synchronized
    fun engine(context: Context): BRouterEngine {
        val dir = profileDir(context)
        val assets = context.assets
        for (name in assets.list(ASSET_DIR).orEmpty()) {
            val bytes = assets.open("$ASSET_DIR/$name").use { it.readBytes() }
            val target = File(dir, name)
            if (!target.exists() || !target.readBytes().contentEquals(bytes)) {
                val tmp = File.createTempFile(name, ".tmp", dir)
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) {
                    tmp.delete()
                    error("Profil $name nicht gespeichert")
                }
            }
        }
        return BRouterEngine(segmentDir(context), dir)
    }
}
