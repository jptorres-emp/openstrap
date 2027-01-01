package org.openstrap.app.presentation

import org.openstrap.app.R
import org.openstrap.app.data.ForkProgress
import org.openstrap.app.i18n.Strings
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The words of the fork's physical progress (jptorres-emp/openstrap), as plain Kotlin for the tests: the verdict and
 * what it means, the Today card's line, each signal's line and where the VO2 max estimate's change came from.
 */
object ProgressCopy {
    /** The verdict in a word or two. */
    fun verdict(v: ForkProgress.Verdict, strings: Strings = Strings.app): String = strings.get(
        when (v) {
            ForkProgress.Verdict.Improving -> R.string.fork_progress_improving
            ForkProgress.Verdict.Steady -> R.string.fork_progress_steady
            ForkProgress.Verdict.Declining -> R.string.fork_progress_declining
            ForkProgress.Verdict.Mixed -> R.string.fork_progress_mixed
            ForkProgress.Verdict.Fatigue -> R.string.fork_progress_fatigue
            ForkProgress.Verdict.RecentDip -> R.string.fork_progress_dip
            ForkProgress.Verdict.Learning -> R.string.fork_progress_learning
            ForkProgress.Verdict.NoRecent -> R.string.fork_progress_no_recent
        },
    )

    /** The sentence under the verdict on the page: what it means, and a hint of fatigue when improving on high Load. */
    fun meaning(p: ForkProgress.Progress, strings: Strings = Strings.app): String = when (p.verdict) {
        ForkProgress.Verdict.Improving -> strings.get(R.string.fork_progress_improving_text) +
            (if (p.highLoad) " " + strings.get(R.string.fork_progress_high_load_hint) else "")
        ForkProgress.Verdict.Steady -> strings.get(R.string.fork_progress_steady_text)
        ForkProgress.Verdict.Declining -> strings.get(R.string.fork_progress_declining_text)
        ForkProgress.Verdict.Mixed -> strings.get(R.string.fork_progress_mixed_text)
        ForkProgress.Verdict.Fatigue -> strings.get(R.string.fork_progress_fatigue_text)
        ForkProgress.Verdict.RecentDip -> strings.get(R.string.fork_progress_dip_text)
        ForkProgress.Verdict.Learning -> nightsShort(p)?.let { strings.plural(R.plurals.fork_progress_learning_nights, it, it) }
            ?: strings.get(R.string.fork_progress_learning_spread)
        ForkProgress.Verdict.NoRecent -> strings.get(R.string.fork_progress_no_recent_text)
    }

    /**
     * Today's card: the VO2 max estimate now as its value (null without one), and the line under it, the verdict and
     * the heart's changes: "Improving. Resting HR −1.4 bpm, HRV +7%", "≈" for one within its threshold.
     */
    fun card(p: ForkProgress.Progress, locale: Locale = Locale.getDefault(), strings: Strings = Strings.app): Pair<String?, String> {
        val value = p.vo2maxNow?.roundToInt()?.toString()
        if (p.verdict == ForkProgress.Verdict.Learning) {
            val short = nightsShort(p)
            return value to (short?.let { strings.format(R.string.fork_progress_card_learning, it) } ?: verdict(p.verdict, strings))
        }
        val changes = listOfNotNull(
            p.restingHr?.let { strings.format(R.string.fork_progress_card_rhr, rhrChange(it, locale, strings)) },
            p.hrv?.let { strings.format(R.string.fork_progress_card_hrv, hrvChange(it, locale, strings)) },
        )
        val word = verdict(p.verdict, strings) + p.certainty?.let { ", " + FitnessTestCopy.certainty(it, strings) }.orEmpty()
        return value to if (changes.isEmpty()) word else "$word. ${changes.joinToString(", ")}"
    }

    /** Resting heart rate's change: "−1.4 bpm", or "≈" within its threshold. */
    fun rhrChange(c: ForkProgress.Change, locale: Locale = Locale.getDefault(), strings: Strings = Strings.app): String =
        if (c.direction == ForkProgress.Direction.Steady) {
            SAME
        } else {
            strings.format(R.string.fork_progress_bpm, signed(c.delta, 1, locale))
        }

    /** HRV's change: "+7%", or "≈" within its threshold. */
    fun hrvChange(c: ForkProgress.Change, locale: Locale = Locale.getDefault(), strings: Strings = Strings.app): String =
        if (c.direction == ForkProgress.Direction.Steady) {
            SAME
        } else {
            strings.format(R.string.fork_progress_percent, signed(c.percent, 0, locale))
        }

    /** A signal's line on its chart: "52 bpm now, 54 before, better", or that a window lacks the nights. */
    fun signal(
        c: ForkProgress.Change?, places: Int, unit: String, locale: Locale = Locale.getDefault(), strings: Strings = Strings.app,
    ): String =
        if (c == null) {
            strings.get(R.string.fork_progress_signal_none)
        } else {
            strings.format(
                R.string.fork_progress_signal, Units.decimal(c.now, places, locale), unit, Units.decimal(c.before, places, locale),
                direction(c.direction, strings),
            )
        }

    /**
     * The VO2 max estimate's line: "+1.2 on 4 weeks ago, mostly from your weight", "about the same", or none while it
     * can't be worked out.
     */
    fun vo2(c: ForkProgress.Vo2Change?, locale: Locale = Locale.getDefault(), strings: Strings = Strings.app): String = when {
        c == null -> strings.get(R.string.fork_progress_signal_none)
        c.same -> strings.get(R.string.fork_progress_vo2_same)
        else -> strings.format(
            R.string.fork_progress_vo2_change, signed(c.delta, 1, locale),
            strings.get(if (abs(c.fromWeight) > abs(c.fromHeart)) R.string.fork_progress_vo2_weight else R.string.fork_progress_vo2_heart),
        )
    }

    /** How a signal moved for you: better, about the same, worse. */
    fun direction(d: ForkProgress.Direction, strings: Strings = Strings.app): String = strings.get(
        when (d) {
            ForkProgress.Direction.Better -> R.string.fork_progress_better
            ForkProgress.Direction.Steady -> R.string.fork_progress_same
            ForkProgress.Direction.Worse -> R.string.fork_progress_worse
        },
    )

    /** "+0.6", "−2", "0": a change with its sign, the minus a true minus. */
    fun signed(v: Float, places: Int, locale: Locale = Locale.getDefault()): String {
        val text = Units.decimal(abs(v), places, locale)
        val zero = Units.decimal(0f, places, locale)
        return when {
            text == zero -> zero
            v > 0 -> "+$text"
            else -> "\u2212$text"
        }
    }

    /** The valid nights still missing from the shorter window; null when both have enough, only not spread over their weeks. */
    private fun nightsShort(p: ForkProgress.Progress): Int? =
        (ForkProgress.MIN_NIGHTS - minOf(p.nightsNow, p.nightsBefore)).takeIf { it > 0 }

    private const val SAME = "\u2248"
}
