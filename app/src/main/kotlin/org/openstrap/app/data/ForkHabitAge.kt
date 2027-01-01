package org.openstrap.app.data

import org.openstrap.app.data.db.AppWorkout
import org.openstrap.app.data.db.Workout
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the fork (jptorres-emp/openstrap) adds to Habit Age's inputs ([HealthspanEngine]), which read only the strap's
 * own workouts and only two sports as strength:
 * - workouts recorded in the app count as well, over the strap's record of the same minutes;
 * - mixed sessions (cross-training, which is CrossFit here, Hyrox and hybrid) count half as strength ([MIXED_SHARE]);
 * - hard minutes the step count misses, as on a bike or under a barbell, count as the steps of an equal effort
 *   ([equivalent]), less the share already counted as strength.
 *
 * It works on a map of minutes, so no minute is ever counted twice. The half share and the step equivalents are design
 * choices (docs/algorithms/healthspan.md, "The fork's inputs"). Pure, so it's unit tested.
 */
object ForkHabitAge {
    private const val CROSS_TRAINING = 130
    /** Sessions that mix lifting and conditioning. */
    val MIXED_SPORTS = setOf(CROSS_TRAINING, SportTypes.HYROX_TRAINING, SportTypes.HYBRID_TRAINING)
    /** The part of a mixed session that counts as strength; the rest counts as effort. */
    const val MIXED_SHARE = 0.5f

    /** Steps a minute of moderate and vigorous walking, 3 and 6 METs (Tudor-Locke 2019, adults 21 to 40). */
    const val MODERATE_STEPS = 100
    const val VIGOROUS_STEPS = 130
    /** Where moderate and vigorous start, of the heart rate reserve (ACSM). */
    const val MODERATE_RESERVE = 0.4f
    const val VIGOROUS_RESERVE = 0.6f
    /** A minute over this is bad data, as in the day's steps. */
    private const val MAX_MINUTE_STEPS = 250
    private const val MINUTE = 60L

    /** The share of a minute of [sport] that counts as strength. */
    fun strengthShare(sport: Int): Float = when (sport) {
        in Healthspan.STRENGTH_SPORTS -> 1f
        in MIXED_SPORTS -> MIXED_SHARE
        else -> 0f
    }

    /** The sport of every minute trained, by minute start: the strap's workouts, then the app's over them, less pauses. */
    fun minutes(strap: List<Workout>, phone: List<AppWorkout>): Map<Long, Int> {
        val out = HashMap<Long, Int>()
        for (w in strap) {
            val end = w.exerciseSeconds?.let { minOf(w.end, w.start + it) } ?: w.end
            starts(w.start, end).forEach { out[it] = w.sportType }
        }
        for (w in phone) {
            val end = w.end ?: continue
            val pauses = w.pauseRanges
            starts(w.from, end).forEach { m -> if (pauses.none { m in it }) out[m] = w.sportType else out.remove(m) }
        }
        return out
    }

    /** Strength minutes by local day's start. */
    fun strength(minutes: Map<Long, Int>, zone: ZoneId): Map<Long, Float> =
        minutes.entries.groupBy { dayOf(it.key, zone) }
            .mapValues { (_, day) -> day.map { strengthShare(it.value) }.sum() }.filterValues { it > 0f }

    /** The heart rates where effort turns moderate and vigorous, from the seated [resting] and the [max]. */
    data class Effort(val resting: Float, val max: Float) {
        val moderate: Float get() = resting + MODERATE_RESERVE * (max - resting)
        val vigorous: Float get() = resting + VIGOROUS_RESERVE * (max - resting)
    }

    /** The steps a minute at [bpm] is worth; 0 below moderate. */
    fun equivalent(bpm: Int, effort: Effort): Int = when {
        bpm >= effort.vigorous -> VIGOROUS_STEPS
        bpm >= effort.moderate -> MODERATE_STEPS
        else -> 0
    }

    /**
     * The steps to add to each local day, by its start: for every trained minute, what its effort is worth over the steps
     * it had, less its strength share. Sports on foot add nothing, as their steps are counted already.
     */
    fun extraSteps(
        minutes: Map<Long, Int>, heartRate: Map<Long, Int>, steps: Map<Long, Int>, effort: Effort, zone: ZoneId,
    ): Map<Long, Int> {
        val out = HashMap<Long, Float>()
        for ((m, sport) in minutes) {
            val bpm = heartRate[m]?.takeIf { sport !in SportTypes.ON_FOOT } ?: continue
            val had = steps[m]?.takeIf { it in 0..MAX_MINUTE_STEPS } ?: 0
            val extra = (equivalent(bpm, effort) - had).coerceAtLeast(0) * (1 - strengthShare(sport))
            if (extra > 0f) out.merge(dayOf(m, zone), extra, Float::plus)
        }
        return out.mapValues { Math.round(it.value) }
    }

    /** The minutes from [from] to [to], each end to its nearest minute. */
    private fun starts(from: Long, to: Long): LongProgression = nearest(from) until nearest(to) step MINUTE

    private fun nearest(t: Long): Long = (t + MINUTE / 2) / MINUTE * MINUTE

    private fun dayOf(t: Long, zone: ZoneId): Long {
        val date: LocalDate = Instant.ofEpochSecond(t).atZone(zone).toLocalDate()
        return DayWindow.of(date, zone).from
    }
}
