package de.ctreitges.locuscraft.map.maplibre

import android.content.Context
import android.view.View
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.maps.UiSettings
import org.robolectric.annotation.Config

/** Abnahme F3: Das „i“ von MapLibre (21 dp, englischer Vorlesetext) lag neben der eigenen Quellenangabe auf der Karte. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MapLibreControlsTest {
    /** Die echten Einstellungen von MapLibre; Karte und native Bibliothek braucht es für diese Schalter nicht. */
    private fun settings(): UiSettings {
        val create = UiSettings::class.java.declaredConstructors.single().apply { isAccessible = true }
        val settings = create.newInstance(*create.parameterTypes.map { if (it == Float::class.javaPrimitiveType) 1f else null }.toTypedArray()) as UiSettings
        // Ohne ihre Ansichten melden die Einstellungen immer „aus“.
        UiSettings::class.java.declaredFields.filter { it.type == ImageView::class.java }.forEach {
            it.isAccessible = true
            it.set(settings, ImageView(ApplicationProvider.getApplicationContext()))
        }
        return settings
    }

    @Test
    fun onlyTheOwnControlsLieOnTheMapAndTheMapSpeaksGerman() {
        val settings = settings()
        assertTrue("von sich aus zeigt MapLibre das i", settings.isAttributionEnabled)
        val view = View(ApplicationProvider.getApplicationContext<Context>()).apply { contentDescription = "Showing a Map created with MapLibre." }

        useOwnControls(view, settings)

        assertFalse(settings.isAttributionEnabled)
        assertFalse(settings.isCompassEnabled)
        assertEquals("Karte", view.contentDescription)
    }
}
