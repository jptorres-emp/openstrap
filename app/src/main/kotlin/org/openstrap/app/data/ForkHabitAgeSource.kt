package org.openstrap.app.data

import org.openstrap.app.data.db.AppWorkout
import org.openstrap.app.data.db.HealthDao
import org.openstrap.app.data.settings.UserProfile
import java.time.ZoneId

/** Reads what [ForkHabitAge] needs and puts it into Habit Age's daily inputs, for [HealthspanEngine]. */
class ForkHabitAgeSource(private val dao: HealthDao) {
    /** [d] with the training of the [phone]'s workouts and the strap's: its strength, and its effort in the days' steps. */
    suspend fun add(d: Healthspan.Daily, phone: List<AppWorkout>, profile: UserProfile, age: Int?, zone: ZoneId): Healthspan.Daily {
        val from = d.asOf - (Healthspan.WINDOW_DAYS + 1) * DAY
        val minutes = ForkHabitAge.minutes(dao.workoutsOnce(from, d.asOf - 1), phone).filterKeys { it < d.asOf }
        val strength = ForkHabitAge.strength(minutes, zone)
        val resting = Recovery.percentile(d.restingHr.values.toList(), 0.5f)
        if (minutes.isEmpty() || resting == null || age == null) return d.copy(strength = strength)
        val heartRate = HashMap<Long, Int>()
        val steps = HashMap<Long, Int>()
        for ((first, last) in stretches(minutes.filterValues { it !in SportTypes.ON_FOOT }.keys)) {
            val activity = dao.activityOnce(first, last + MINUTE - 1)
            activity.forEach { steps[it.timestamp / MINUTE * MINUTE] = it.steps }
            val series = Summaries.heartRateSeries(dao.heartRateOnce(first, last + MINUTE - 1), activity)
            heartRate += Summaries.bucketAverage(series, MINUTE)
        }
        // Your own maximum, else Tanaka's, raised to the highest minute you reached in a workout.
        val highest = heartRate.values.maxOrNull()?.toFloat() ?: 0f
        val max = profile.maxHeartRate?.toFloat() ?: maxOf(TANAKA_BASE - TANAKA_SLOPE * age, highest)
        val effort = ForkHabitAge.Effort(resting + Healthspan.SEATED_OFFSET_BPM, max)
        val extra = ForkHabitAge.extraSteps(minutes, heartRate, steps, effort, zone)
        return d.copy(strength = strength, steps = d.steps.mapValues { (day, n) -> n + (extra[day] ?: 0) })
    }

    /** [minutes] as runs of minutes that follow each other, first and last, so each workout is one read. */
    private fun stretches(minutes: Set<Long>): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        for (m in minutes.sorted()) {
            val last = out.lastOrNull()
            if (last != null && m - last.second <= MINUTE) out[out.size - 1] = last.first to m else out += m to m
        }
        return out
    }

    private companion object {
        const val MINUTE = 60L
        const val DAY = 86_400L
        const val TANAKA_BASE = 208f
        const val TANAKA_SLOPE = 0.7f
    }
}
