package org.openstrap.app.ui.root

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.openstrap.app.data.ForkReports
import org.openstrap.app.data.Journal
import org.openstrap.app.data.Today
import org.openstrap.app.data.catching
import org.openstrap.app.data.settings.UserProfile
import org.openstrap.app.ui.device.JournalSheet
import org.openstrap.app.ui.device.JournalTicks
import org.openstrap.app.ui.glow.ReportsPage
import java.time.LocalDate

/**
 * The fork's Reports page (jptorres-emp/openstrap), worked out as it opens and again after a sync or a save there
 * ([org.openstrap.app.data.ForkReportsSource]). It lives apart from [PagesOverTab], which opens it, so the original's file
 * keeps its own size.
 */
@Composable
internal fun ReportsPageHost(
    hooks: PageHooks, profile: UserProfile, padding: PaddingValues, close: () -> Unit,
    /** Opens at the physical progress, as its Today card does. */
    atProgress: Boolean = false,
) {
    val container = hooks.container
    val dao = container.database.healthDao()
    val source = remember { forkReportsSource(container) }
    var version by remember { mutableIntStateOf(0) }
    val sync by container.strap.syncRecord.collectAsStateWithLifecycle()
    val date by remember { Today.dates() }.collectAsStateWithLifecycle(initialValue = null as LocalDate?)
    val report by produceState<ForkReports.Report?>(null, version, profile, sync.lastSuccess, date) {
        val today = date ?: return@produceState
        // A report that can't be worked out leaves the one on screen.
        catching { source.load(profile, clock = { today }) }.onSuccess { value = it }
    }
    // The day the journal was opened for, which midnight doesn't move.
    var journaling by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    // What changes here shows at once, before the report is worked out again.
    var answered by remember(report) { mutableStateOf(report?.yesterday) }
    var tests by remember(report) { mutableStateOf(report?.tests) }
    val scope = rememberCoroutineScope()
    ReportsPage(
        report?.copy(yesterday = answered, tests = tests), padding, onJournal = { journaling = report?.today?.minusDays(1) },
        onBack = close, atProgress = atProgress,
        onToggleTest = { start ->
            report?.today?.let { today -> scope.launch { tests = source.toggleTest(start, today) } }
        },
    )
    val shown = report
    val day = journaling
    if (day != null && shown != null) {
        JournalSheet(
            JournalTicks(answered.takeIf { day == shown.today.minusDays(1) }.orEmpty()),
            onSave = { habits ->
                journaling = null
                if (day == shown.today.minusDays(1)) answered = habits
                scope.launch {
                    Journal.save(dao, day, habits)
                    version++
                }
            },
            onDismiss = { journaling = null },
        )
    }
}
