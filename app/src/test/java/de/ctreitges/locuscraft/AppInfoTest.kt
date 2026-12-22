package de.ctreitges.locuscraft

import de.ctreitges.locuscraft.io.GeoWriter
import org.junit.Assert.assertEquals
import org.junit.Test

class AppInfoTest {
    @Test
    fun greetingContainsNameAndVersion() {
        assertEquals("TrailScout 0.1.0", AppInfo.greeting("0.1.0"))
    }

    @Test
    fun greetingUsesGivenVersion() {
        assertEquals("TrailScout dev", AppInfo.greeting("dev"))
    }

    @Test
    fun exportCreatorIsAppName() {
        // GPX-Kennung „creator“ zeigt anderen Apps, woher die Datei kommt: derselbe Name wie im Launcher.
        assertEquals(AppInfo.NAME, GeoWriter.CREATOR)
    }
}
