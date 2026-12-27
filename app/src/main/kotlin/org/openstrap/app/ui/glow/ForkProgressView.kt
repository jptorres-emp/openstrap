package org.openstrap.app.ui.glow

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import org.openstrap.app.R
import org.openstrap.app.data.ForkProgress
import org.openstrap.app.presentation.DayWords
import org.openstrap.app.presentation.ProgressCopy
import org.openstrap.app.presentation.Units
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.Space
import kotlin.math.roundToInt

/**
 * The Reports page's Progress view (jptorres-emp/openstrap): the verdict on the last 4 weeks against the 4 before and
 * what it means, then resting heart rate, HRV, the VO2 max estimate and your weight week by week over the [range]
 * picked (3 months, a year or all the history kept, [ForkProgressHistory][org.openstrap.app.data.ForkProgressHistory]),
 * each with its change.
 */
internal fun LazyListScope.progressItems(progress: ForkProgress.Progress?, range: Int, onRange: (Int) -> Unit) {
    if (progress == null || progress.weeks.isEmpty()) {
        item(key = "progressEmpty") { DetailEmpty(stringResource(R.string.fork_progress_empty)) }
        return
    }
    item(key = "progressHero") { ProgressHero(progress) }
    item(key = "progressMeaning") { DetailSentence(remember(progress) { ProgressCopy.meaning(progress) }) }
    item(key = "progressRange") {
        val ranges = listOf(
            stringResource(R.string.fork_progress_range_3m), stringResource(R.string.fork_progress_range_1y),
            stringResource(R.string.fork_progress_range_all),
        )
        GlowSegments(ranges, range, onRange, role = Role.Tab, size = SegmentSize.Compact)
    }
    val weeks = when (range) {
        RANGE_3M -> progress.recentWeeks
        RANGE_1Y -> progress.weeks.filter { it.start > progress.today.minusWeeks(YEAR_WEEKS) }
        else -> progress.weeks
    }
    item(key = "progressRhr") {
        SignalChart(
            stringResource(R.string.fork_progress_rhr), weeks.map { it.restingHr }, weeks.map { it.start }, MetricColors.heart, 0,
            ProgressCopy.signal(progress.restingHr, 1, stringResource(R.string.core_unit_bpm)),
        )
    }
    item(key = "progressHrv") {
        SignalChart(
            stringResource(R.string.fork_progress_hrv), weeks.map { it.hrv }, weeks.map { it.start }, MetricColors.hrv, 0,
            ProgressCopy.signal(progress.hrv, 0, stringResource(R.string.core_unit_ms)),
        )
    }
    item(key = "progressVo2") {
        SignalChart(
            stringResource(R.string.fork_progress_vo2_title), weeks.map { it.vo2max }, weeks.map { it.start }, MetricColors.heart, 1,
            ProgressCopy.vo2(progress.vo2max),
        )
    }
    if (weeks.any { it.kg != null }) {
        item(key = "progressKg") {
            SignalChart(
                stringResource(R.string.fork_progress_weight), weeks.map { it.kg }, weeks.map { it.start }, MetricColors.weight, 1, null,
            )
        }
    }
}

/** The verdict, the page's one big word, and what it compares. */
@Composable
private fun ProgressHero(progress: ForkProgress.Progress) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
        Text(ProgressCopy.verdict(progress.verdict), color = MetricColors.heart, style = GlowType.verdict)
        Text(
            stringResource(R.string.fork_progress_hero_note, progress.nightsNow, progress.nightsBefore),
            color = GlowType.noteColor, style = GlowType.secondary,
        )
    }
}

/** One signal week by week ([values], a point a week from [starts]) in [color], under its title and [note]. */
@Composable
// The weeks arrive whole with each report and never change in place.
@Suppress("ComposeUnstableCollections")
private fun SignalChart(
    title: String, values: List<Float?>, starts: List<java.time.LocalDate>, color: Color, places: Int, note: String?,
) {
    val labels = remember(starts) {
        if (starts.isEmpty()) {
            emptyList()
        } else {
            LABEL_AT.map { f -> DayWords.dayMonth(starts[((starts.size - 1) * f).roundToInt()]) }.distinct()
        }
    }
    HaloCard(title = { HaloTitle(title, note = note) }) {
        if (values.all { it == null }) {
            DetailEmpty(stringResource(R.string.fork_progress_signal_none))
        } else {
            DetailLineChart(values, color, labels, format = { Units.decimal(it, places) })
        }
    }
}

/** The range segments: the last 3 months, the last year and all the history kept. */
internal const val RANGE_3M = 0
internal const val RANGE_1Y = 1
private const val YEAR_WEEKS = 52L

/** Where the chart names its weeks: the first, two between and the last. */
private val LABEL_AT = listOf(0f, 1 / 3f, 2 / 3f, 1f)
