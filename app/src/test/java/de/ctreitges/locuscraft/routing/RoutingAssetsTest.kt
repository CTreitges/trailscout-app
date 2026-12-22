package de.ctreitges.locuscraft.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * Bedrohungsmodell R1/R2: BRouter-JAR und Profile sind genau die Dateien aus dem offiziellen Release 1.7.10
 * (Herkunft und ZIP-Digest: app/libs/README.md). Ändert sich eine Datei, wird dieser Test rot.
 */
class RoutingAssetsTest {
    private fun sha256(path: String): String =
        MessageDigest.getInstance("SHA-256").digest(File(path).readBytes()).joinToString("") { "%02x".format(it) }

    @Test
    fun jarMatchesPinnedChecksum() {
        assertEquals(
            "598b647f2384a22a43495de7aee44f31e037062ec9c317e3bcc58cf799dbd972",
            sha256("libs/brouter-1.7.10-ro.jar"),
        )
    }

    @Test
    fun profilesMatchPinnedChecksums() {
        val dir = "src/main/assets/brouter/profiles2"
        val pinned = mapOf(
            "hiking-mountain.brf" to "691299a5018726e58cd5a97a5f1f96deaa88c6780c9fb8d80d4a2454e58d29f1",
            "trekking.brf" to "00241f71fe9251d3e38571a4eb296352c7c2451d86eb34e656123820c27b315e",
            "lookups.dat" to "bf8fc3b2c052b7204e9c5a8d78e4d6ab6b125d3236a943f34583b838c477f419",
        )
        assertEquals("nur die drei Release-Dateien", pinned.keys, File(dir).list()!!.toSet())
        pinned.forEach { (name, hash) -> assertEquals(name, hash, sha256("$dir/$name")) }
        RoutingProfile.entries.forEach { assertTrue(it.fileName, it.fileName in pinned) }
    }

    @Test
    fun licenseIsShipped() {
        val license = File("src/main/assets/licenses/brouter-MIT.txt").readText()
        assertTrue(license.startsWith("The MIT License"))
        assertTrue("BRouter" in File("src/main/assets/licenses/NOTICE.txt").readText())
    }
}
