package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitNote
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import com.hydrogen.ai.R
import com.hydrogen.ai.data.CrashReports
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.theme.OrbitCodeSmall
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitTheme

private const val REPORT_TITLE = "Pagoda for Android closed unexpectedly"
private const val REPORT_EMAIL = "orcaonmars@gmail.com"

internal fun crashIssueIntent(report: String): Intent = Intent(
    Intent.ACTION_VIEW,
    "https://github.com/orcaonmars/Orbit/issues/new".toUri().buildUpon()
        .appendQueryParameter("title", REPORT_TITLE)
        .appendQueryParameter("body", "**What were you doing?** (This issue is public.)\n\n\n**Report**\n```\n$report\n```")
        .build()
).addCategory(Intent.CATEGORY_BROWSABLE)

internal fun crashEmailIntent(report: String): Intent = Intent(
    Intent.ACTION_SENDTO,
    ("mailto:$REPORT_EMAIL?subject=" + Uri.encode(REPORT_TITLE) +
        "&body=" + Uri.encode("What were you doing?\n\n\nReport\n$report")).toUri()
)

/** Shows the whole report. Both ways of sending open another app, where the person can still edit or drop it. */
@Composable
internal fun CrashReportDialog(reports: CrashReports) {
    val report = reports.pending ?: return
    val context = LocalContext.current
    var noApp by remember { mutableStateOf(false) }
    fun open(intent: Intent) {
        try {
            context.startActivity(intent)
            reports.clear()
        } catch (_: ActivityNotFoundException) {
            noApp = true
        }
    }
    // Three fixed buttons can leave no space to read what would be shared.
    val short = LocalWindowInfo.current.containerDpSize.height / LocalDensity.current.fontScale.coerceAtLeast(1f) < 340.dp
    val actions: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
            if (noApp) OrbitProblem(stringResource(R.string.crash_report_no_app))
            OrbitButton(stringResource(R.string.crash_report_github), { open(crashIssueIntent(report)) },
                Modifier.fillMaxWidth(), OrbitButtonStyle.Secondary)
            OrbitButton(stringResource(R.string.crash_report_email), { open(crashEmailIntent(report)) },
                Modifier.fillMaxWidth(), OrbitButtonStyle.Secondary)
            OrbitButton(stringResource(R.string.crash_report_delete), reports::clear,
                Modifier.fillMaxWidth(), OrbitButtonStyle.Secondary)
        }
    }
    OrbitDialog(
        title = stringResource(R.string.crash_report_title),
        onDismiss = reports::clear,
        properties = DialogProperties(dismissOnClickOutside = false),
        buttons = if (short) null else actions
    ) {
        OrbitNote(stringResource(R.string.crash_report_body), stringResource(R.string.crash_report_body_details), style = OrbitTheme.type.bodyMedium)
        SelectionContainer {
            Text(report, style = OrbitCodeSmall, color = OrbitTheme.colors.muted)
        }
        if (short) actions()
    }
}
