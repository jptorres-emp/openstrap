package org.openstrap.app.ui.root

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.AppContainer
import org.openstrap.app.data.ForkFitnessTest
import org.openstrap.app.data.ForkProgressHistory
import org.openstrap.app.data.ForkReports
import org.openstrap.app.data.ForkReportsSource
import org.openstrap.app.data.Today
import org.openstrap.app.data.catching
import org.openstrap.app.data.settings.UserProfile
import java.io.File
import java.time.LocalDate

/**
 * The fork's report for Today's cards (jptorres-emp/openstrap): the Reports page's week and the physical progress,
 * worked out for today once the profile is read, again when the date moves ([Today.dates]) and after each sync that
 * ends well ([synced], when the last did). Null until then, or when it can't be worked out, which leaves the cards out.
 */
@Composable
internal fun rememberForkReport(container: AppContainer, synced: Long?): ForkReports.Report? {
    val profile by container.settings.profile.collectAsStateWithLifecycle(initialValue = null as UserProfile?)
    val today by remember { Today.dates() }.collectAsStateWithLifecycle(initialValue = null as LocalDate?)
    val source = remember(container) { forkReportsSource(container) }
    val report by produceState<ForkReports.Report?>(null, profile, today, synced) {
        val shown = profile ?: return@produceState
        val day = today ?: return@produceState
        value = catching { source.load(shown, clock = { day }) }.getOrNull()
    }
    return report?.takeIf { it.today == today }
}

/** The fork's reports from [container]'s data, keeping the progress history in the app's files. */
internal fun forkReportsSource(container: AppContainer): ForkReportsSource = ForkReportsSource(
    container.database.healthDao(), container.workouts, File(container.app.filesDir, ForkProgressHistory.FILE),
    forkTestMarks(container),
)

/** The file of the workouts marked as fitness tests. */
internal fun forkTestMarks(container: AppContainer): File = File(container.app.filesDir, ForkFitnessTest.Marks.FILE)
