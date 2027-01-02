package org.openstrap.app.data

import org.openstrap.app.data.db.AppWorkout
import org.openstrap.app.data.db.Workout
import java.time.Instant
import java.time.ZoneId

/**
 * What the fork (jptorres-emp/openstrap) adds to Habit Age's strength input ([HealthspanEngine]), which reads only the
 * strap's own workouts and only two sports:
 * - workouts recorded in the app count as well, in place of the strap's record of them ([Workouts.sameWorkout]);
 * - mixed sessions (cross-training, which is CrossFit here, Hyrox and hybrid) count half as strength ([MIXED_SHARE]).
 *
 * It works on a map of minutes, so no minute is counted twice. The half share is a design choice
 * (docs/algorithms/healthspan.md, "The fork's inputs"). Effort isn't turned into steps: Paluch 2022 scored plain steps,
 * so there is no sourced ratio for it. Pure, so it's unit tested.
 */
object ForkHabitAge {
    private const val CROSS_TRAINING = 130
    /** Sessions that mix lifting and conditioning. */
    val MIXED_SPORTS = setOf(CROSS_TRAINING, SportTypes.HYROX_TRAINING, SportTypes.HYBRID_TRAINING)
    /** The part of a mixed session that counts as strength. */
    const val MIXED_SHARE = 0.5f
    private const val MINUTE = 60L

    /** The share of a minute of [sport] that counts as strength. */
    fun strengthShare(sport: Int): Float = when (sport) {
        in Healthspan.STRENGTH_SPORTS -> 1f
        in MIXED_SPORTS -> MIXED_SHARE
        else -> 0f
    }

    /**
     * The sport of every minute trained, by minute start: the strap's workouts that aren't its record of one of the
     * app's, then the app's over them as shown, so minutes trimmed or paused don't count, whoever recorded them.
     */
    fun minutes(strap: List<Workout>, phone: List<AppWorkout>): Map<Long, Int> {
        val out = HashMap<Long, Int>()
        for (w in strap.filter { Workouts.phoneTwin(it, phone, it.end) == null }) {
            val end = w.exerciseSeconds?.let { minOf(w.end, w.start + it) } ?: w.end
            starts(w.start, end).forEach { out[it] = w.sportType }
        }
        for (w in phone) {
            val end = w.end ?: continue
            starts(w.start, w.recordedEnd ?: end).forEach(out::remove)
            val pauses = w.pauseRanges
            starts(w.from, end).filter { m -> pauses.none { m in it } }.forEach { out[it] = w.sportType }
        }
        return out
    }

    /** Strength minutes by local day's start. */
    fun strength(strap: List<Workout>, phone: List<AppWorkout>, zone: ZoneId): Map<Long, Float> =
        minutes(strap, phone).entries
            .groupBy { DayWindow.of(Instant.ofEpochSecond(it.key).atZone(zone).toLocalDate(), zone).from }
            .mapValues { (_, day) -> day.map { strengthShare(it.value) }.sum() }.filterValues { it > 0f }

    /** The minutes from [from] to [to], each end to its nearest minute. */
    private fun starts(from: Long, to: Long): LongProgression = nearest(from) until nearest(to) step MINUTE

    private fun nearest(t: Long): Long = (t + MINUTE / 2) / MINUTE * MINUTE
}
