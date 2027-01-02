package org.openstrap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.data.db.AppWorkout
import org.openstrap.app.data.db.Workout
import java.time.ZoneOffset

/** What the fork adds to Habit Age's strength: the app's workouts as shown, and mixed sessions by half. */
class ForkHabitAgeTest {
    private val day = 1_766_793_600L
    private val start = day + 19 * 3600

    private fun strap(from: Long, minutes: Long, sport: Int) =
        Workout(from, from + minutes * 60, sport, null, null, null, null, null, null, null, null, null, null)

    private fun strength(strap: List<Workout>, phone: List<AppWorkout>) = ForkHabitAge.strength(strap, phone, ZoneOffset.UTC)

    @Test fun `a workout the app and the strap both have counts once, as the app's sport`() {
        assertEquals(mapOf(day to 30f), strength(listOf(strap(start, 60, 223)), listOf(AppWorkout(start, start + 3600, 130))))
    }

    @Test fun `minutes trimmed in the app don't come back from the strap's record`() {
        val trimmed = AppWorkout(start, start + 1800, 52, recordedEnd = start + 3600)
        assertEquals(mapOf(day to 30f), strength(listOf(strap(start, 60, 52)), listOf(trimmed)))
    }

    @Test fun `strength counts in full, football not at all, and pauses are left out`() {
        val paused = AppWorkout(start, start + 3600, 52, pauses = "${start + 600}-${start + 1199}")
        assertEquals(mapOf(day to 50f), strength(emptyList(), listOf(paused)))
        assertTrue(strength(listOf(strap(start, 60, 191)), emptyList()).isEmpty())
    }

    @Test fun `a strap workout of its own still counts`() {
        val other = AppWorkout(start + 7200, start + 9000, 130)
        assertEquals(mapOf(day to 75f), strength(listOf(strap(start, 60, 52)), listOf(other)))
    }
}
