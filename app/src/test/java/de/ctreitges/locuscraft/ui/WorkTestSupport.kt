package de.ctreitges.locuscraft.ui

import android.view.View
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import de.ctreitges.locuscraft.R

/** Kartenbildschirm mit einer Arbeit in der Leiste, sonst in Ruhe. */
@Composable
internal fun MapWithWork(work: BarWork?) {
    val context = LocalContext.current
    MapScreen(
        mapView = remember { View(context) },
        state = MapScreenState(hasMap = true, follow = FollowState.OFF),
        actions = MapScreenActions({}),
        work = work,
    )
}

/** Platzhalter-Arbeit für Tests, in denen nur zählt, dass gerade gearbeitet wird. */
internal fun sampleWork(name: String, details: String = "") = BarWork(
    id = "work-$name",
    left = BarPlace(R.drawable.ic_check, "Links"),
    middle = BarPlace(R.drawable.ic_check, "Mitte"),
    right = BarPlace(R.drawable.ic_check, "Rechts"),
    line = { Text(name) },
    details = { if (details.isNotEmpty()) Text(details) },
)
