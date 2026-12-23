package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.LibraryQuery
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackSort
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Abnahme F20: Quer und bei großer Schrift fehlten in Dialogen mit eigener Knopfspalte ganze Knöpfe. Die übrigen: [MoreDialogButtonsTest]. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DialogButtonsTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)

    private val cancel = text(R.string.point_cancel)
    private val sorts = mapOf(
        TrackSort.NAME to text(R.string.library_sort_name_long),
        TrackSort.DATE to text(R.string.library_sort_date_long),
        TrackSort.LENGTH to text(R.string.library_sort_length_long),
    )

    private fun filterLabel(query: LibraryQuery) = when {
        query.onlyVisible -> text(R.string.library_only_visible)
        query.activity == TrackActivity.WALK -> text(R.string.activity_walk)
        query.activity == TrackActivity.BIKE -> text(R.string.activity_bike)
        else -> text(R.string.library_filter_all)
    }

    internal val cases = listOf(
        DialogCase(
            "Geplante Route verwerfen", listOf(text(R.string.planner_keep), text(R.string.planner_save), text(R.string.planner_discard)),
        ) { done ->
            PlannerCloseDialog(
                canSave = true,
                onSave = { done(text(R.string.planner_save)) },
                onDiscard = { done(text(R.string.planner_discard)) },
                onKeep = { done(text(R.string.planner_keep)) },
            )
        },
        DialogCase(
            "Als welche Datei teilen",
            listOf(text(R.string.share_gpx), text(R.string.share_kml), text(R.string.share_kmz), text(R.string.share_image), cancel),
        ) { done ->
            ShareFormatDialog(
                onPick = { format -> done(text(mapOf("GPX" to R.string.share_gpx, "KML" to R.string.share_kml, "KMZ" to R.string.share_kmz).getValue(format.name))) },
                onDismiss = { done(cancel) },
                onImage = { done(text(R.string.share_image)) },
            )
        },
        DialogCase(
            "Sortieren nach", sorts.values.toList(), closing = listOf(cancel),
            open = text(R.string.library_sort_button, text(R.string.library_sort_date)),
        ) { done -> LibraryFilterBar(LibraryQuery(sort = TrackSort.DATE)) { done(sorts.getValue(it.sort)) } },
        DialogCase(
            "Filtern",
            listOf(R.string.library_filter_all, R.string.activity_walk, R.string.activity_bike, R.string.library_only_visible).map { text(it) },
            closing = listOf(text(R.string.library_filter_done)),
            open = text(R.string.library_filter_button_all),
        ) { done -> LibraryFilterBar(LibraryQuery()) { done(filterLabel(it)) } },
        DialogCase(
            "Wie bist du unterwegs",
            listOf(text(R.string.activity_walk), text(R.string.activity_bike), text(R.string.view_help), text(R.string.recording_cancel)),
        ) { done ->
            ProfileDialog(
                onPick = { done(text(if (it.name == "WALK") R.string.activity_walk else R.string.activity_bike)) },
                onDismiss = { done(text(R.string.recording_cancel)) },
            )
        },
    )

    @Test
    @Config(qualifiers = "w640dp-h360dp-land", fontScale = 1.3f)
    fun landscapeAt130Percent() = rule.assertEveryButtonWorks(cases)

    @Test
    @Config(qualifiers = "w640dp-h360dp-land", fontScale = 2f)
    fun landscapeAt200Percent() = rule.assertEveryButtonWorks(cases)

    @Test
    @Config(qualifiers = "w320dp-h645dp", fontScale = 2f)
    fun smallUprightAt200Percent() = rule.assertEveryButtonWorks(cases)
}
