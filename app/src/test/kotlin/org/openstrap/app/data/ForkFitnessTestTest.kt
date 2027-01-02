package org.openstrap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.data.ForkFitnessTest.Verdict
import org.openstrap.app.data.db.AppWorkout
import org.openstrap.app.data.db.AppWorkoutHeartRate
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneOffset

/** The fork's monthly fitness test: reading a workout as one, comparing tests, and the marks kept. */
class ForkFitnessTestTest {
    private val start = 1_766_840_400L
    private val zone = ZoneOffset.UTC

    /** A 12-minute test: 3 min warm-up at 120, 7 at [effort], then rest falling [drop] bpm in the first minute. */
    private fun test(effort: Int, drop: Int, minutes: Long = 12): Pair<AppWorkout, List<AppWorkoutHeartRate>> {
        val end = start + minutes * 60
        val effortEnd = end - ForkFitnessTest.REST_SECONDS
        val hr = (start until end).map { t ->
            val bpm = when {
                t < start + 180 -> 120
                t < effortEnd -> effort
                else -> effort - (drop * minOf(1f, (t - effortEnd) / 60f)).toInt()
            }
            AppWorkoutHeartRate(start, t, bpm)
        }
        return AppWorkout(start, end, 47) to hr
    }

    @Test fun `a test reads the effort's last 3 minutes and the first minute's fall`() {
        val (w, hr) = test(150, 30)
        val r = ForkFitnessTest.analyse(w, hr, zone)!!
        assertEquals(150, r.effortHr)
        assertTrue(r.recovery!! in 29..31)
        assertEquals(LocalDate.of(2025, 12, 27), r.date)
    }

    @Test fun `too short, paused or without heart rate is no test`() {
        val (short, hr) = test(150, 30, minutes = 8)
        assertNull(ForkFitnessTest.analyse(short, hr, zone))
        val (w, full) = test(150, 30)
        assertFalse(ForkFitnessTest.fits(w.copy(pauses = "${start + 60}-${start + 90}")))
        assertNull(ForkFitnessTest.analyse(w, full.filter { it.timestamp < start + 300 }, zone))
    }

    @Test fun `the effort's heart rate decides, the recovery when it is the same`() {
        fun r(effort: Int, recovery: Int?) = ForkFitnessTest.Result(0, LocalDate.of(2026, 12, 1), 47, effort, recovery)
        assertEquals(Verdict.Fitter, ForkFitnessTest.compare(r(145, 30), r(150, 30)).verdict)
        assertEquals(Verdict.LessFit, ForkFitnessTest.compare(r(154, 40), r(150, 30)).verdict)
        assertEquals(Verdict.Fitter, ForkFitnessTest.compare(r(149, 37), r(150, 30)).verdict)
        assertEquals(Verdict.Same, ForkFitnessTest.compare(r(149, 32), r(150, 30)).verdict)
    }

    @Test fun `tests compare only with the same sport, and the next is due 4 weeks on`() {
        val a = ForkFitnessTest.Result(1, LocalDate.of(2026, 11, 1), 47, 150, 30)
        val b = ForkFitnessTest.Result(2, LocalDate.of(2026, 11, 20), 1, 140, 30)
        val c = ForkFitnessTest.Result(3, LocalDate.of(2026, 12, 1), 47, 146, 30)
        val tests = ForkFitnessTest.Tests(listOf(a, b, c), emptyList(), emptySet(), ForkFitnessTest.due(listOf(a, b, c)))
        assertEquals(a, tests.comparison!!.before)
        assertEquals(listOf(a, c), tests.sameSport)
        assertEquals(LocalDate.of(2026, 12, 29), tests.due)
        assertNull(ForkFitnessTest.Tests(listOf(a, b), emptyList(), emptySet(), null).comparison)
    }

    @Test fun `a marked workout that can't be read says so`() {
        val c = ForkFitnessTest.Candidate(5, LocalDate.of(2026, 12, 1), 23, 12)
        assertTrue(ForkFitnessTest.Tests(emptyList(), listOf(c), setOf(5L), null).unread)
        assertFalse(ForkFitnessTest.Tests(emptyList(), listOf(c), emptySet(), null).unread)
        val read = ForkFitnessTest.Result(5, c.date, 23, 150, 30)
        assertFalse(ForkFitnessTest.Tests(listOf(read), listOf(c), setOf(5L), null).unread)
    }

    @Test fun `a test the app ended at the last movement is read from there, when it kept recording`() {
        val (w, hr) = test(150, 30)
        val end = requireNotNull(w.end)
        val auto = w.copy(end = end - ForkFitnessTest.REST_SECONDS, endReason = AppWorkout.END_AUTO, recordedEnd = end)
        assertEquals(ForkFitnessTest.analyse(w, hr, zone), ForkFitnessTest.analyse(auto, hr, zone))
        assertNull(ForkFitnessTest.analyse(auto.copy(recordedEnd = null), hr, zone))
    }

    @Test fun `marks toggle and keep`() {
        val dir = Files.createTempDirectory("tests").toFile()
        val file = File(dir, ForkFitnessTest.Marks.FILE)
        assertEquals(setOf(5L), ForkFitnessTest.Marks.toggle(file, 5L))
        assertEquals(setOf(5L, 7L), ForkFitnessTest.Marks.toggle(file, 7L))
        assertEquals(setOf(7L), ForkFitnessTest.Marks.toggle(file, 5L))
        assertTrue(7L in ForkFitnessTest.Marks.read(file))
        dir.deleteRecursively()
    }
}
