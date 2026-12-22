package de.ctreitges.locuscraft.guide

import androidx.annotation.StringRes
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.routing.RouteMatch

/** Satz beim „Track folgen“, warum es für eine gespeicherte Linie keine Abbiege-Ansagen gibt. */
@StringRes
fun RouteMatch.Reason.text(): Int = when (this) {
    RouteMatch.Reason.NO_DATA -> R.string.match_no_data
    RouteMatch.Reason.DIFFERENT_WAY -> R.string.match_different_way
    RouteMatch.Reason.NOT_COMPUTED -> R.string.match_not_computed
}
