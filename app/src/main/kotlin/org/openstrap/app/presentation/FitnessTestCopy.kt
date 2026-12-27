package org.openstrap.app.presentation

import org.openstrap.app.R
import org.openstrap.app.data.ForkFitnessTest
import org.openstrap.app.data.ForkProgress
import org.openstrap.app.data.Workouts
import org.openstrap.app.i18n.Strings
import java.time.LocalDate
import java.util.Locale

/**
 * The words of the fork's monthly fitness test ([ForkFitnessTest]) and of the progress's certainty, as plain Kotlin for
 * the tests.
 */
object FitnessTestCopy {
    /** The progress verdict's certainty: "high certainty". */
    fun certainty(c: ForkProgress.Certainty, strings: Strings = Strings.app): String = strings.get(
        when (c) {
            ForkProgress.Certainty.High -> R.string.fork_progress_certainty_high
            ForkProgress.Certainty.Medium -> R.string.fork_progress_certainty_medium
            ForkProgress.Certainty.Low -> R.string.fork_progress_certainty_low
        },
    )

    /** The test's verdict in a few words. */
    fun verdict(v: ForkFitnessTest.Verdict, strings: Strings = Strings.app): String = strings.get(
        when (v) {
            ForkFitnessTest.Verdict.Fitter -> R.string.fork_test_fitter
            ForkFitnessTest.Verdict.Same -> R.string.fork_test_same
            ForkFitnessTest.Verdict.LessFit -> R.string.fork_test_less_fit
        },
    )

    /**
     * What the tests say: the last against the one before of its sport, effort and recovery, or the first alone. Null
     * before any test.
     */
    fun result(tests: ForkFitnessTest.Tests, locale: Locale = Locale.getDefault(), strings: Strings = Strings.app): String? {
        val last = tests.results.lastOrNull() ?: return null
        val c = tests.comparison
        val effort = if (c == null) {
            strings.format(R.string.fork_test_first, last.effortHr)
        } else {
            val delta = ProgressCopy.signed(c.effortDelta.toFloat(), 0, locale)
            strings.format(R.string.fork_test_effort, last.effortHr, delta, DayWords.dayMonth(c.before.date, locale))
        }
        val recovery = last.recovery?.let { r ->
            c?.recoveryDelta?.let { strings.format(R.string.fork_test_recovery, r, ProgressCopy.signed(it.toFloat(), 0, locale)) }
                ?: strings.format(R.string.fork_test_recovery_alone, r)
        }
        return listOfNotNull(effort, recovery).joinToString(" ")
    }

    /** When the next test is due: "Next from 24 Jan", "Time for your next test", or none before the first. */
    fun due(
        tests: ForkFitnessTest.Tests, today: LocalDate, locale: Locale = Locale.getDefault(), strings: Strings = Strings.app,
    ): String =
        when (val d = tests.due) {
            null -> strings.get(R.string.fork_test_none_yet)
            else -> if (d <= today) {
                strings.get(R.string.fork_test_due_now)
            } else {
                strings.format(R.string.fork_test_due, DayWords.dayMonth(d, locale))
            }
        }

    /** A workout that could be a test: "Rowing, 12 min, 20 Dec". */
    fun candidate(c: ForkFitnessTest.Candidate, locale: Locale = Locale.getDefault(), strings: Strings = Strings.app): String =
        strings.format(R.string.fork_test_candidate, Workouts.sportName(c.sport, strings), c.minutes, DayWords.dayMonth(c.date, locale))
}
