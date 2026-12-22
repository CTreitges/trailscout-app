package de.ctreitges.locuscraft.routing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.routing.files.RoutingFiles
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Profile kommen aus den Assets in den App-Speicher (BRouter liest nur Dateien); Review PR #13. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RoutingFilesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val names = listOf("hiking-mountain.brf", "trekking.brf", "lookups.dat")

    private fun asset(name: String) = context.assets.open("brouter/profiles2/$name").use { it.readBytes() }

    @Test
    fun copiesProfilesAndReplacesStaleOnes() {
        val dir = RoutingFiles.profileDir(context)
        File(dir, "lookups.dat").writeText("veraltet")
        RoutingFiles.engine(context)
        names.forEach { assertArrayEquals(it, asset(it), File(dir, it).readBytes()) }
        assertEquals("keine Temp-Reste", names.toSet(), dir.list()!!.toSet())
    }

    @Test
    fun unchangedProfileIsNotRewritten() {
        RoutingFiles.engine(context)
        val file = File(RoutingFiles.profileDir(context), "trekking.brf")
        assertTrue(file.setLastModified(1_000_000L))
        RoutingFiles.engine(context)
        assertEquals(1_000_000L, file.lastModified())
    }

    @Test
    fun concurrentCallsDoNotFail() { // Review PR #13: zwei Berechnungen gleichzeitig nach einem App-Update
        val dir = RoutingFiles.profileDir(context)
        val pool = Executors.newFixedThreadPool(8)
        try {
            repeat(20) {
                names.forEach { File(dir, it).writeText("veraltet") }
                pool.invokeAll(List(8) { Callable { RoutingFiles.engine(context) } }).forEach { it.get() }
                names.forEach { assertArrayEquals(it, asset(it), File(dir, it).readBytes()) }
            }
        } finally {
            pool.shutdown()
        }
    }
}
