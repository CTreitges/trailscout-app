package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.map.MapRotation
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.ts
import kotlin.math.roundToInt

/**
 * Runde Nadel, 56 dp: rote Spitze und „N“ zeigen nach Norden, Antippen richtet nach Norden aus (F12). [bearing] wird erst
 * beim Zeichnen gelesen: Dreht die Karte, zeichnet nur die Nadel neu. Für Vorleser sagt der Zustand, ob Norden oben ist.
 * Kein MapLibre-Kompass: der ist klein und verschwindet bei Norden oben (Entscheidungs-Log 02.12.).
 */
@Composable
internal fun CompassNeedle(bearing: () -> Float, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val currentBearing by rememberUpdatedState(bearing)
    val degrees by remember { derivedStateOf { MapRotation.normalize(currentBearing().toDouble()).roundToInt() % 360 } }
    val description = stringResource(R.string.rotation_needle)
    val state = if (degrees == 0) stringResource(R.string.rotation_needle_north) else stringResource(R.string.rotation_needle_turned, degrees)
    val north = MaterialTheme.ts.recording
    val south = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 4.dp,
        modifier = modifier
            .size(TsDimens.buttonHeight)
            .testTag(NEEDLE_TAG)
            .semantics {
                contentDescription = description
                stateDescription = state
            },
    ) {
        // Karte um b° gedreht → Norden liegt b° gegen den Uhrzeigersinn.
        Box(modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = -bearing() }) {
            Text(
                text = "N",
                // In dp: Teil des Zeichens, sonst läge das „N“ bei großer Systemschrift über der Nadel (M8).
                fontSize = with(LocalDensity.current) { 13.dp.toSp() },
                lineHeight = with(LocalDensity.current) { 14.dp.toSp() },
                fontWeight = FontWeight.Bold,
                color = north,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 3.dp),
            )
            Canvas(modifier = Modifier.fillMaxSize().padding(top = 18.dp, bottom = 8.dp)) {
                val cx = size.width / 2
                val cy = size.height / 2
                val half = size.height / 2
                val width = size.width * 0.13f
                drawPath(Path().apply { moveTo(cx, cy - half); lineTo(cx - width, cy); lineTo(cx + width, cy); close() }, north)
                drawPath(Path().apply { moveTo(cx, cy + half); lineTo(cx - width, cy); lineTo(cx + width, cy); close() }, south)
                drawCircle(south, radius = width * 0.5f, center = Offset(cx, cy))
            }
        }
    }
}

internal const val NEEDLE_TAG = "rotation_needle"
