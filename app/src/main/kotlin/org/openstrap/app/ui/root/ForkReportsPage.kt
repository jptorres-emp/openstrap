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
import org.openstrap.app.data.catching
import org.openstrap.app.data.settings.UserProfile
import org.openstrap.app.ui.device.JournalSheet
import org.openstrap.app.ui.device.JournalTicks
import org.openstrap.app.ui.glow.ReportsPage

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
    val report by produceState<ForkReports.Report?>(null, version, profile, sync.lastSuccess) {
        // A report that can't be worked out leaves the one on screen.
        catching { source.load(profile) }.onSuccess { value = it }
    }
    var journaling by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    ReportsPage(
        report, padding, onJournal = { journaling = true }, onBack = close, atProgress = atProgress,
        onToggleTest = { start ->
            scope.launch {
                source.toggleTest(start)
                version++
            }
        },
    )
    val shown = report
    if (journaling && shown != null) {
        JournalSheet(
            JournalTicks(shown.yesterday.orEmpty()),
            onSave = { habits ->
                journaling = false
                scope.launch {
                    Journal.save(dao, shown.today.minusDays(1), habits)
                    version++
                }
            },
            onDismiss = { journaling = false },
        )
    }
}
