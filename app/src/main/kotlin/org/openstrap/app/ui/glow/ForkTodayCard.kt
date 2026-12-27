package org.openstrap.app.ui.glow

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.openstrap.app.R
import org.openstrap.app.data.ForkProgress
import org.openstrap.app.data.ForkReports
import org.openstrap.app.presentation.ProgressCopy
import org.openstrap.app.presentation.ReportsCopy
import org.openstrap.app.ui.glow.pictures.DayBars
import org.openstrap.app.ui.glow.pictures.DayLine
import org.openstrap.app.ui.glow.pictures.PictureSize
import org.openstrap.app.ui.theme.MetricColors

/**
 * The fork's weekly report on Today (jptorres-emp/openstrap), as the old fork's week card had it: the last 7 days'
 * Recovery as columns of dots, today's lit, their average and how it stands against the 3 weeks before. It opens the
 * Reports page; on Mondays it comes right under the hero ([org.openstrap.app.ui.dashboard.todayCards]).
 */
@Composable
internal fun ForkReportCard(week: ForkReports.Stretch, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val (value, line) = remember(week) { ReportsCopy.weekCard(week) }
    val days = remember(week) { week.days.map { it.recovery?.toFloat() } }
    TodayPictureCard(
        stringResource(R.string.fork_today_report), PictureSize.Wide, value, unit = null, tag = null,
        status = line, modifier = modifier, note = stringResource(R.string.fork_today_report_note), onClick = onClick,
        picture = { m -> DayBars(days, MetricColors.readiness, PictureSize.Wide, m) },
    )
}

/**
 * The fork's physical progress on Today: the VO2 max estimate now, the verdict on the last 4 weeks against the 4 before
 * with the resting heart rate's and HRV's changes, and a point a week over the last 12 (VO2 max, or the resting heart
 * rate without it). It opens the Reports page at the progress.
 */
@Composable
internal fun ForkProgressCard(progress: ForkProgress.Progress, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val (value, line) = remember(progress) { ProgressCopy.card(progress) }
    val points = remember(progress) {
        val weeks = progress.recentWeeks
        if (weeks.any { it.vo2max != null }) weeks.map { it.vo2max } else weeks.map { it.restingHr }
    }
    TodayPictureCard(
        stringResource(R.string.fork_progress_title), PictureSize.Wide, value,
        unit = value?.let { stringResource(R.string.glow_activity_vo2max_unit) }, tag = null, status = line, modifier = modifier,
        note = stringResource(R.string.fork_progress_note), onClick = onClick,
        picture = { m -> DayLine(points, null, MetricColors.heart, PictureSize.Wide, m) },
    )
}
