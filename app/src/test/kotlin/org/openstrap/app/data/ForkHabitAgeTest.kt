package org.openstrap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.data.db.AppWorkout
import org.openstrap.app.data.db.Workout
import java.time.ZoneOffset

/** What the fork adds to Habit Age: the app's workouts, mixed sessions as half strength, and effort as steps. */
class ForkHabitAgeTest {
    private val zone = ZoneOffset.UTC
    private val day = 1_766_793_600L
    private val start = day + 19 * 3600
    private val effort = ForkHabitAge.Effort(68f, 184f)

    private fun strap(from: Long, minutes: Long, sport: Int) =
        Workout(from, from + minutes * 60, sport, null, null, null, null, null, null, null, null, null, null)

    @Test fun `a workout the app and the strap both have counts once, as the app's sport`() {
        val minutes = ForkHabitAge.minutes(listOf(strap(start, 60, 223)), listOf(AppWorkout(start, start + 3600, 130)))
        assertEquals(60, minutes.size)
        assertEquals(mapOf(day to 30f), ForkHabitAge.strength(minutes, zone))
    }

    @Test fun `strength counts in full, football not at all, and pauses are left out`() {
        val paused = AppWorkout(start, start + 3600, 52, pauses = "${start + 600}-${start + 1199}")
        assertEquals(mapOf(day to 50f), ForkHabitAge.strength(ForkHabitAge.minutes(emptyList(), listOf(paused)), zone))
        assertTrue(ForkHabitAge.strength(ForkHabitAge.minutes(listOf(strap(start, 60, 191)), emptyList()), zone).isEmpty())
    }

    @Test fun `hard minutes are worth the steps of an equal effort`() {
        assertEquals(0, ForkHabitAge.equivalent(110, effort))
        assertEquals(100, ForkHabitAge.equivalent(120, effort))
        assertEquals(130, ForkHabitAge.equivalent(150, effort))
    }

    @Test fun `effort adds only what the steps missed, less the strength share`() {
        fun extra(sport: Int, had: Int): Map<Long, Int> {
            val minutes = ForkHabitAge.minutes(emptyList(), listOf(AppWorkout(start, start + 600, sport)))
            return ForkHabitAge.extraSteps(minutes, minutes.mapValues { 150 }, minutes.mapValues { had }, effort, zone)
        }
        assertEquals(mapOf(day to 300), extra(191, 100))
        assertEquals(mapOf(day to 500), extra(130, 30))
        assertTrue(extra(52, 0).isEmpty())
        assertTrue(extra(SportTypes.OUTDOOR_RUN, 0).isEmpty())
        assertTrue(extra(191, 160).isEmpty())
    }
}
