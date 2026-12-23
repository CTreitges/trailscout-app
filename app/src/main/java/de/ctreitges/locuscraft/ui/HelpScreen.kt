package de.ctreitges.locuscraft.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpController
import de.ctreitges.locuscraft.help.HelpLine
import de.ctreitges.locuscraft.help.HelpPage
import de.ctreitges.locuscraft.help.HelpReader
import de.ctreitges.locuscraft.help.HelpTopic
import de.ctreitges.locuscraft.help.icon
import de.ctreitges.locuscraft.help.page
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.TsTopBar
import de.ctreitges.locuscraft.ui.theme.TsDimens

/**
 * Fließtext: Ein Wort, das allein in eine Zeile passt, wird nie getrennt, nur ein zu langes bekommt den Trennstrich.
 * [LineBreak.Paragraph] gleicht dagegen den ganzen Absatz aus und trennt dafür auch passende Wörter („Ver-schiebst“).
 */
internal fun TextStyle.wholeWords() = hyphenated().copy(lineBreak = LineBreak.Simple)

/**
 * Hilfe: Übersicht oder eine Seite. [navigating]: Während der Führung wird nicht vorgelesen, sonst müssten Ansagen
 * warten, bis die Seite zu Ende gesprochen ist.
 */
@Composable
fun HelpScreen(help: HelpController, navigating: Boolean, modifier: Modifier = Modifier) {
    BackHandler(onBack = help::back)
    DisposableEffect(Unit) { onDispose { help.reader.stop() } }
    LaunchedEffect(navigating) { if (navigating) help.reader.stop() }
    // Vor der Verzweigung: Aus einer Seite zurück steht die Übersicht wieder an derselben Stelle.
    val overviewScroll = rememberScrollState()
    val topic = help.topic
    if (topic == null) {
        HelpOverview(overviewScroll, onChoose = help::choose, onBack = help::back, modifier = modifier)
    } else {
        key(topic) { HelpPageContent(topic.page(), help.reader, navigating, onBack = help::back, modifier = modifier) }
    }
}

@Composable
private fun HelpOverview(scroll: ScrollState, onChoose: (HelpTopic) -> Unit, onBack: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxSize()) {
        TsTopBar(stringResource(R.string.help_open), onBack)
        Column(Modifier.weight(1f).fillMaxWidth().scrollbar(scroll).verticalScroll(scroll)) {
            Text(
                stringResource(R.string.help_intro),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = TsDimens.screenPadding, vertical = 8.dp),
            )
            HelpTopic.entries.forEach { topic ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp)
                        .clickable(role = Role.Button) { onChoose(topic) }
                        .padding(horizontal = TsDimens.screenPadding, vertical = 8.dp),
                ) {
                    Icon(painterResource(topic.icon()), contentDescription = null, tint = Color.Unspecified, modifier = Modifier.size(32.dp))
                    Text(stringResource(topic.page().title), style = MaterialTheme.typography.titleLarge.wholeWords(), modifier = Modifier.weight(1f))
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun HelpPageContent(page: HelpPage, reader: HelpReader, navigating: Boolean, onBack: () -> Unit, modifier: Modifier) {
    val scroll = rememberScrollState()
    Column(modifier.fillMaxSize()) {
        TsTopBar(stringResource(page.title), onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().scrollbar(scroll).verticalScroll(scroll)
                .padding(horizontal = TsDimens.screenPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(TsDimens.itemSpacing),
        ) {
            ReadAloud(page, reader, navigating)
            page.steps.forEachIndexed { i, line -> HelpLineRow(line, number = if (page.numbered) i + 1 else null) }
            page.notesTitle?.let { SectionTitle(it) }
            page.notes.forEach { HelpLineRow(it, number = null) }
            HorizontalDivider()
            SectionTitle(R.string.help_trouble)
            page.trouble.forEach { HelpLineRow(it, number = null) }
        }
    }
}

@Composable
private fun SectionTitle(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.titleLarge.wholeWords(), modifier = Modifier.semantics { heading() })
}

@Composable
private fun ReadAloud(page: HelpPage, reader: HelpReader, navigating: Boolean) {
    val resources = LocalResources.current
    val busy = reader.state == HelpReader.State.STARTING || reader.state == HelpReader.State.READING
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TsSecondaryButton(
            text = stringResource(if (busy) R.string.help_read_stop else R.string.help_read),
            onClick = { if (busy) reader.stop() else reader.read(page.spoken(resources)) },
            icon = if (busy) R.drawable.ic_stop else R.drawable.ic_volume_up,
            enabled = !navigating,
            modifier = Modifier.fillMaxWidth(),
        )
        val hint = when {
            navigating -> R.string.help_read_navigating
            reader.state == HelpReader.State.STARTING -> R.string.help_read_starting
            reader.state == HelpReader.State.MISSING -> R.string.help_read_missing
            else -> null
        }
        if (hint != null) {
            Text(
                stringResource(hint),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** Links Nummer und Zeichen des Knopfs, rechts der Satz. Ohne beides steht der Satz am Rand. Ein Element für Vorleser. */
@Composable
private fun HelpLineRow(line: HelpLine, number: Int?) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        if (number != null || line.icon != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.width(48.dp),
            ) {
                if (number != null) Text("$number.", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                line.icon?.let { ButtonSign(it, line.tinted) }
            }
        }
        Text(line.resolve(LocalResources.current), style = MaterialTheme.typography.bodyLarge.wholeWords(), modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ButtonSign(icon: Int, tinted: Boolean) {
    val colors = MaterialTheme.colorScheme
    // Das Menü-Zeichen ist dunkel und nur auf der Knopffarbe zu sehen (map-screen.md §5.1).
    val ground = if (icon == R.drawable.ic_ts_menu) colors.primary else colors.surfaceContainer
    Box(Modifier.background(ground, RoundedCornerShape(12.dp)).padding(8.dp)) {
        Icon(painterResource(icon), contentDescription = null, tint = if (tinted) colors.onSurface else Color.Unspecified, modifier = Modifier.size(32.dp))
    }
}
