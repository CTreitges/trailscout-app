package de.ctreitges.locuscraft.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens
import java.io.IOException

/** Quellen und Lizenzen der Fremdbestandteile aus `assets/licenses/NOTICE.txt`. */
object AppNotice {
    private const val PATH = "licenses/NOTICE.txt"

    fun read(context: Context): String = try {
        context.assets.open(PATH).bufferedReader().use { it.readText() }
    } catch (e: IOException) {
        ""
    }

    /** Ein Absatz je Bestandteil: eingerückte Zeilen gehören zur Zeile davor, damit große Schrift sauber umbricht. */
    fun paragraphs(text: String): List<String> = text.lines().fold(emptyList()) { done, line ->
        when {
            line.isBlank() -> done
            line.first().isWhitespace() && done.isNotEmpty() -> done.dropLast(1) + (done.last() + " " + line.trim())
            else -> done + line.trim()
        }
    }
}

/** Seite „Über TrailScout“: Version, darunter Quellen und Lizenzen. Leere Angaben ergeben keine leere Zeile. */
internal fun LazyListScope.aboutSection(version: String, notice: String, onCrashReport: (() -> Unit)? = null) {
    if (version.isNotEmpty()) {
        item(key = "version") {
            Text(version, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = TsDimens.screenPadding))
        }
    }
    if (onCrashReport != null) {
        item(key = "crash-report") {
            TsSecondaryButton(
                stringResource(R.string.first_crash_title),
                onCrashReport,
                Modifier.padding(horizontal = TsDimens.screenPadding),
            )
        }
    }
    val paragraphs = AppNotice.paragraphs(notice)
    if (paragraphs.isEmpty()) return
    item(key = "sources") {
        Text(
            stringResource(R.string.set_about_sources),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = TsDimens.screenPadding).semantics { heading() },
        )
    }
    items(paragraphs) {
        Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = TsDimens.screenPadding))
    }
}
