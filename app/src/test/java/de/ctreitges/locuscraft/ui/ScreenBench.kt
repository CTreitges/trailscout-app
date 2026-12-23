package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import de.ctreitges.locuscraft.OpenMenu
import de.ctreitges.locuscraft.guide.Announcer
import de.ctreitges.locuscraft.help.HelpController
import de.ctreitges.locuscraft.help.HelpReader
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.navigation.Announcement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestScope
import java.io.File
import java.time.Instant

/** Alle Bildschirme über der Karte und das Menü, verdrahtet wie in `MainActivity`; Karte und Arbeiten kommen aus [WorkBench]. */
internal class ScreenBench {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    val bench = WorkBench()
    val library = LibraryController(context, TestScope(), MemoryLibraryDao()) {}
    val compass = CompassController()
    val ride = RideController()
    val help = newHelp()
    val weather = WeatherController(
        CoroutineScope(Dispatchers.Unconfined), last = { null }, refresh = { error("kein Abruf erwartet") }, online = { false },
        attempts = WeatherAttempts(File.createTempFile("attempts", ".txt").apply { deleteOnExit() }) { Instant.EPOCH },
        io = Dispatchers.Unconfined, now = { Instant.EPOCH },
    )
    val covers = mapCovers(
        library, bench.planner, bench.coords, bench.search, bench.nearby, compass, ride, help, weather, bench.parking,
    )

    /** Was das Menü außerhalb dieser Klassen auslöst: Blätter, Dateiwähler, Navigation. */
    val called = mutableListOf<String>()

    val menu = MenuTargets(
        bench.search, bench.nearby, bench.coords, bench.works, bench.mapPoint, weather, bench.parking, compass, ride, library, help,
        weatherSpot = { null },
        clearMessage = {},
        onSheet = { sheet: OpenMenu -> called += "Blatt $sheet" },
        onPlanRoute = bench::planRoute,
        onImportFile = { called += "Dateiwähler" },
        onBackToStart = { called += "Zurück zum Start" },
    )

    /** Namen der offenen Bildschirme, wie sie in [mapCovers] heißen. */
    fun open(): List<String> = covers.all.filter { it.isOpen() }.map { it.name }

    companion object {
        fun newHelp(): HelpController {
            val app = object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry(this)
            }
            return HelpController(
                HelpReader(app.lifecycle) { _, _ ->
                    object : Announcer {
                        override fun say(announcements: List<Announcement>) = Unit
                        override fun shutdown() = Unit
                    }
                },
            )
        }
    }
}
