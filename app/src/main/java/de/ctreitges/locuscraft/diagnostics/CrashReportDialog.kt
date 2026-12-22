package de.ctreitges.locuscraft.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.ui.components.TsConfirmDialog

/** Nach einem Absturz, beim nächsten Öffnen einmal: sagen, dass es einen Bericht gibt. */
@Composable
fun CrashNoticeDialog(onOpen: () -> Unit, onDismiss: () -> Unit) = TsConfirmDialog(
    title = stringResource(R.string.first_crash_notice_title),
    text = stringResource(R.string.first_crash_notice_text),
    confirmLabel = stringResource(R.string.first_crash_open),
    onConfirm = onOpen,
    onDismiss = onDismiss,
    dismissLabel = stringResource(R.string.first_not_now),
)

/** Der ganze Bericht, so wie er geteilt wird: erst ansehen, dann entscheiden. */
@Composable
fun CrashReportDialog(report: String, onShare: () -> Unit, onDismiss: () -> Unit) = TsConfirmDialog(
    title = stringResource(R.string.first_crash_title),
    text = report,
    confirmLabel = stringResource(R.string.first_crash_share),
    onConfirm = onShare,
    onDismiss = onDismiss,
    dismissLabel = stringResource(R.string.location_close),
)
