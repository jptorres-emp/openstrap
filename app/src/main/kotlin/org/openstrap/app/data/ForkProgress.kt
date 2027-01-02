package org.openstrap.app.data

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * The fork's physical progress (jptorres-emp/openstrap): resting heart rate and HRV over the last 4 weeks against the 4
 * before ([progress]), the VO2 max estimate beside them, and week by week over the history kept ([ForkProgressHistory]).
 * Pure, so it's unit tested; [ForkReportsSource] reads the nights.
 *
 * Reviewed by a coach's eye (Plews 2012–2014, Buchheit 2014, Hopkins 2000, Le Meur 2013):
 * - Only resting heart rate and HRV vote. The VO2 max estimate (Jurca) moves only with them and with your weight, so it
 *   is shown, with where its change came from, but never counted twice.
 * - Each window is a 10% trimmed mean (a few nights of illness or alcohol don't swing it); HRV is read in its log.
 * - A change counts past T = max(floor, half your night-to-night spread, 1.5 × the standard error of the difference),
 *   the error allowing for nights that follow each other being alike ([ForkStats.threshold]).
 * - A worse signal that is fine without the last 7 nights is a recent dip, not a trend; resting heart rate down with HRV
 *   down is fatigue when the Load is high, mixed otherwise.
 */
object ForkProgress {
    /** Each window: the last 4 weeks, and the 4 before. */
    const val WINDOW_DAYS = 28
    /** The line under the card and the default view: 12 weeks, about 3 months. */
    const val LINE_WEEKS = 12
    /** Valid nights a window needs before a change is read from it. */
    const val MIN_NIGHTS = 14
    /** Valid nights each week of a window needs, so a window stands for all 4 of its weeks. */
    const val MIN_NIGHTS_A_WEEK = 2
    /** Valid nights the last 7 days need for a verdict on now. */
    const val MIN_RECENT_NIGHTS = 3
    /** Valid nights a week needs to be a point of the line. */
    const val MIN_WEEK_NIGHTS = 3
    const val WEEK_DAYS = 7

    /** The weeks' first day, fixed whatever the app's setting, so the history's weeks never overlap. */
    val FIRST_DAY: DayOfWeek = DayOfWeek.MONDAY

    /** The smallest worthwhile change: this share of your night-to-night spread. */
    const val SWC_SHARE = 0.5f
    /** How many standard errors of the difference a change must pass, so noise alone rarely counts. */
    const val SE_TIMES = 1.5f
    /** Floors: 1 bpm, and 0.04 in HRV's log (about 4%). */
    const val RHR_FLOOR = 1f
    const val HRV_LN_FLOOR = 0.04f
    /** The share of each end a window's trimmed mean drops. */
    const val TRIM = 0.1f
    /** The day-to-day likeness allowed for, at most. */
    const val MAX_LAG_CORRELATION = 0.7f
    /** A VO2 max estimate change under this reads as the same (ml/kg/min). */
    const val VO2_SAME = 1f
    /** A moved verdict's strongest change past its threshold this many times is high certainty, or medium. */
    const val HIGH_CERTAINTY = 2f
    const val MEDIUM_CERTAINTY = 1.4f
    private val MOVED = setOf(Verdict.Improving, Verdict.Declining, Verdict.Mixed, Verdict.Fatigue)

    /** Load is high when the last week's runs this far over your usual, or your usual rose this much over the windows. */
    const val HIGH_LOAD = 1.1f

    /** A night's values that count ([Recovery.Night.valid]): resting heart rate (bpm) and HRV (ms). */
    data class Night(val date: LocalDate, val restingHr: Float?, val hrv: Float?)

    /**
     * A week from [start], in figures: its valid [nights], their mean resting heart rate, HRV as the mean of its log back
     * in ms, the VO2 max estimate at its end and the weight in force then, each null without data.
     */
    data class Week(
        val start: LocalDate,
        val nights: Int,
        val restingHr: Float?,
        val hrv: Float?,
        val vo2max: Float?,
        val kg: Float? = null,
    )

    enum class Direction { Better, Steady, Worse }

    /**
     * A signal over the last 4 weeks ([now]) against the 4 before ([before]), which way it moved for you, and the
     * [threshold] it had to pass (in HRV's log for HRV).
     */
    data class Change(val now: Float, val before: Float, val direction: Direction, val threshold: Float = 0f, val strength: Float = 0f) {
        val delta: Float get() = now - before
        /** The change in percent of [before]. */
        val percent: Float get() = if (before == 0f) 0f else (now / before - 1f) * PERCENT
    }

    /** The VO2 max estimate at a moment, with the resting heart rate it used. */
    data class Vo2(val value: Float, val restingHr: Float)

    /**
     * The VO2 max estimate now against 4 weeks ago, with your age and activity answer held as they are now: the part of
     * its change from the resting heart rate, and the rest, from your weight.
     */
    data class Vo2Change(val now: Float, val before: Float, val fromHeart: Float) {
        val delta: Float get() = now - before
        val same: Boolean get() = abs(delta) < VO2_SAME
        val fromWeight: Float get() = delta - fromHeart
    }

    /**
     * How sure a verdict that moved is, from how far its strongest signal is past its threshold ([Change.strength]): at
     * least twice it is high, 1.4 times medium, less low.
     */
    enum class Certainty { High, Medium, Low }

    enum class Verdict {
        /** One signal better and the other not worse. */
        Improving,
        /** Neither past its threshold. */
        Steady,
        /** One signal worse and the other not better, beyond the last week. */
        Declining,
        /** The two point different ways. */
        Mixed,
        /** Resting heart rate down but HRV down too, with high Load: fatigue building up (Le Meur 2013). */
        Fatigue,
        /** A signal worse only because of the last 7 nights: illness, alcohol, travel, poor sleep. */
        RecentDip,
        /** A window lacks the nights. */
        Learning,
        /** Fewer than [MIN_RECENT_NIGHTS] valid nights in the last 7. */
        NoRecent,
    }

    /**
     * The card and the Progress view: the [verdict], each signal's change (null while a window lacks the nights), the
     * VO2 max estimate now and its change, the valid nights in each window, whether the Load is high, and the [weeks]
     * kept, oldest first.
     */
    data class Progress(
        val today: LocalDate,
        val verdict: Verdict,
        val restingHr: Change?,
        val hrv: Change?,
        val vo2maxNow: Float?,
        val vo2max: Vo2Change?,
        val nightsNow: Int,
        val nightsBefore: Int,
        val highLoad: Boolean,
        val weeks: List<Week>,
    ) {
        /** How sure the verdict is; null for one that didn't move (steady, learning, no recent data, a recent dip). */
        val certainty: Certainty?
            get() {
                if (verdict !in MOVED) return null
                val strongest = listOfNotNull(restingHr, hrv).filter { it.direction != Direction.Steady }.maxOfOrNull { it.strength }
                return when {
                    strongest == null -> null
                    strongest >= HIGH_CERTAINTY -> Certainty.High
                    strongest >= MEDIUM_CERTAINTY -> Certainty.Medium
                    else -> Certainty.Low
                }
            }

        /** The weeks of the last [LINE_WEEKS], for the card's line and the default view. */
        val recentWeeks: List<Week> get() = since(LINE_WEEKS.toLong())

        /** The weeks of the last [count], or all with null, one without data in the place of each missing. */
        fun since(count: Long?): List<Week> = spaced(if (count == null) weeks else weeks.filter { it.start > today.minusWeeks(count) })
    }

    /**
     * The weeks of [nights] that start on [firstDay], each a point once it has [MIN_WEEK_NIGHTS]: [vo2] gives the VO2 max
     * estimate at the end of a week (midnight after its last day), [kg] the weight in force on its last day.
     */
    fun weeks(
        nights: List<Night>,
        firstDay: DayOfWeek,
        vo2: (LocalDate) -> Float? = { null },
        kg: (LocalDate) -> Float? = { null },
    ): List<Week> = nights.groupBy { Weeks.start(it.date, firstDay) }.toSortedMap().mapNotNull { (start, week) ->
        val counted = week.filter { it.restingHr != null || it.hrv != null }
        if (counted.size < MIN_WEEK_NIGHTS) return@mapNotNull null
        val end = start.plusDays(WEEK_DAYS.toLong())
        val rhr = counted.mapNotNull { it.restingHr }.averageOrNull()
        Week(start, counted.size, rhr, logs(counted).averageOrNull()?.let(::exp), vo2(end), kg(end.minusDays(1)))
    }

    /** [weeks] with an empty one wherever some are missing between two, so a chart spaces them by time. */
    fun spaced(weeks: List<Week>): List<Week> = weeks.flatMapIndexed { i, w ->
        val next = weeks.getOrNull(i + 1)?.start ?: w.start
        val gaps = generateSequence(w.start.plusWeeks(1)) { it.plusWeeks(1) }.takeWhile { it < next }
        listOf(w) + gaps.map { Week(it, 0, null, null, null) }
    }

    /**
     * Progress on [today] from the valid [nights] (any order, the last 8 weeks at least), the VO2 max estimate now and 4
     * weeks ago ([vo2Now], [vo2Before], same age and activity answer), whether the Load is high, and the [weeks] kept.
     */
    @Suppress("LongParameterList")
    fun progress(
        nights: List<Night>, today: LocalDate, vo2Now: Vo2?, vo2Before: Vo2?, highLoad: Boolean, weeks: List<Week>,
    ): Progress {
        val recentFrom = today.minusDays(WINDOW_DAYS - 1L)
        val beforeFrom = recentFrom.minusDays(WINDOW_DAYS.toLong())
        val recent = nights.filter { it.date in recentFrom..today }.sortedBy { it.date }
        val before = nights.filter { it.date >= beforeFrom && it.date < recentFrom }.sortedBy { it.date }
        val enough = covered(recent, recentFrom) && covered(before, beforeFrom)
        val lastWeek = today.minusDays(WEEK_DAYS - 1L)
        val rhr = if (enough) signal(before, recent, lastWeek, RHR_FLOOR, lowerIsBetter = true) { it.restingHr } else null
        val hrvLn = if (enough) signal(before, recent, lastWeek, HRV_LN_FLOOR, lowerIsBetter = false) { n -> log(n) } else null
        // HRV is shown in ms: its change is read in its log, where the threshold is.
        val hrv = hrvLn?.let { s -> s.copy(change = s.change.copy(now = exp(s.change.now), before = exp(s.change.before))) }
        val vo2 = if (vo2Now != null && vo2Before != null) {
            val fromHeart = -Vo2max.RHR_COEF * Vo2max.ML_PER_MET * (vo2Now.restingHr - vo2Before.restingHr)
            Vo2Change(vo2Now.value, vo2Before.value, fromHeart)
        } else {
            null
        }
        val verdict = when {
            !enough -> Verdict.Learning
            count(recent.filter { it.date >= lastWeek }) < MIN_RECENT_NIGHTS -> Verdict.NoRecent
            else -> verdict(rhr, hrv, highLoad)
        }
        return Progress(today, verdict, rhr?.change, hrv?.change, vo2Now?.value, vo2, count(recent), count(before), highLoad, weeks)
    }

    /** A signal's change, and whether its being worse comes from the last 7 nights alone. */
    data class Signal(val change: Change, val recentDip: Boolean)

    /** The verdict from the two signals (spec: the coach's table). */
    fun verdict(rhr: Signal?, hrv: Signal?, highLoad: Boolean): Verdict {
        val r = rhr?.change?.direction ?: Direction.Steady
        val h = hrv?.change?.direction ?: Direction.Steady
        val worse = listOfNotNull(rhr, hrv).filter { it.change.direction == Direction.Worse }
        return when {
            worse.isNotEmpty() && worse.all { it.recentDip } -> Verdict.RecentDip
            r == Direction.Better && h == Direction.Worse -> if (highLoad) Verdict.Fatigue else Verdict.Mixed
            r == Direction.Worse && h == Direction.Better -> Verdict.Mixed
            r == Direction.Worse || h == Direction.Worse -> Verdict.Declining
            r == Direction.Better || h == Direction.Better -> Verdict.Improving
            else -> Verdict.Steady
        }
    }

    /**
     * The change in [value] from [before] to [recent], against its [threshold]; a worse one is a recent dip when the
     * recent window without its last 7 nights (from [lastWeek]) is no longer worse.
     */
    private fun signal(
        before: List<Night>, recent: List<Night>, lastWeek: LocalDate, floor: Float, lowerIsBetter: Boolean,
        value: (Night) -> Float?,
    ): Signal? {
        val b = before.mapNotNull { n -> value(n)?.let { n.date to it } }
        val r = recent.mapNotNull { n -> value(n)?.let { n.date to it } }
        if (b.size < 2 || r.size < 2) return null
        val t = ForkStats.threshold(b, r, floor)
        val bMean = ForkStats.trimmedMean(b.map { it.second })
        val change = classify(ForkStats.trimmedMean(r.map { it.second }), bMean, t, lowerIsBetter)
        val older = r.filter { it.first < lastWeek }.map { it.second }
        val dip = change.direction == Direction.Worse &&
            (older.isEmpty() || classify(ForkStats.trimmedMean(older), bMean, t, lowerIsBetter).direction != Direction.Worse)
        return Signal(change, dip)
    }

    private fun classify(now: Float, before: Float, threshold: Float, lowerIsBetter: Boolean): Change {
        val delta = now - before
        val direction = when {
            abs(delta) < threshold -> Direction.Steady
            (delta < 0) == lowerIsBetter -> Direction.Better
            else -> Direction.Worse
        }
        return Change(now, before, direction, threshold, if (threshold > 0) abs(delta) / threshold else 0f)
    }

    /** Whether a window from [from] has [MIN_NIGHTS] and [MIN_NIGHTS_A_WEEK] in each of its 4 weeks. */
    private fun covered(nights: List<Night>, from: LocalDate): Boolean {
        val counted = nights.filter { it.restingHr != null || it.hrv != null }
        if (counted.size < MIN_NIGHTS) return false
        return (0 until WINDOW_DAYS / WEEK_DAYS).all { w ->
            val start = from.plusDays(w * WEEK_DAYS.toLong())
            counted.count { it.date >= start && it.date < start.plusDays(WEEK_DAYS.toLong()) } >= MIN_NIGHTS_A_WEEK
        }
    }

    private fun count(nights: List<Night>) = nights.count { it.restingHr != null || it.hrv != null }

    private fun log(n: Night): Float? = n.hrv?.takeIf { it > 0 }?.let(::ln)

    private fun logs(nights: List<Night>): List<Float> = nights.mapNotNull(::log)

    private const val PERCENT = 100f
}
