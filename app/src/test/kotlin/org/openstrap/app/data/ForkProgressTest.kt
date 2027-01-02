package org.openstrap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.data.ForkProgress.Direction
import org.openstrap.app.data.ForkProgress.Night
import org.openstrap.app.data.ForkProgress.Verdict
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.math.abs

/** The fork's physical progress: the windows, the thresholds, the coach's verdict table and the history kept. */
class ForkProgressTest {
    private val today = LocalDate.of(2026, 12, 27)

    /** 56 nights to [today]: the 4 weeks before at [rhrBefore]/[hrvBefore], the last 4 at [rhrNow]/[hrvNow], a little noise. */
    private fun nights(
        rhrBefore: Float = 55f, rhrNow: Float = 55f, hrvBefore: Float = 50f, hrvNow: Float = 50f,
        lastWeek: ((Night) -> Night)? = null, amp: Float = 1f,
    ): List<Night> = (0 until 56).map { i ->
        val date = today.minusDays(55L - i)
        val recent = i >= 28
        val wobble = if (i % 2 == 0) 1f else -1f
        val hrv = (if (recent) hrvNow else hrvBefore) * (1 + wobble * 0.05f)
        val n = Night(date, (if (recent) rhrNow else rhrBefore) + wobble * amp, hrv)
        if (lastWeek != null && i >= 49) lastWeek(n) else n
    }

    private fun progress(nights: List<Night>, highLoad: Boolean = false) =
        ForkProgress.progress(nights, today, null, null, highLoad, emptyList())

    @Test fun `nothing past the threshold is steady`() {
        val p = progress(nights(rhrNow = 55.3f, hrvNow = 50.5f))
        assertEquals(Verdict.Steady, p.verdict)
        assertEquals(Direction.Steady, p.restingHr!!.direction)
        assertEquals(28, p.nightsNow)
    }

    @Test fun `resting heart rate down with HRV up is improving`() {
        val p = progress(nights(rhrNow = 52f, hrvNow = 58f))
        assertEquals(Verdict.Improving, p.verdict)
        assertEquals(-3f, p.restingHr!!.delta, 0.01f)
        assertEquals(Direction.Better, p.hrv!!.direction)
        assertTrue(abs(p.hrv!!.percent - 16f) < 1f)
    }

    @Test fun `a verdict that moved says how sure it is`() {
        assertEquals(ForkProgress.Certainty.High, progress(nights(rhrNow = 52f, hrvNow = 58f)).certainty)
        assertEquals(ForkProgress.Certainty.Low, progress(nights(rhrNow = 53.8f)).certainty)
        assertNull(progress(nights()).certainty)
    }

    @Test fun `one better and the other steady is improving`() {
        assertEquals(Verdict.Improving, progress(nights(rhrNow = 52f)).verdict)
    }

    @Test fun `resting heart rate up across the window is declining`() {
        assertEquals(Verdict.Declining, progress(nights(rhrNow = 59f)).verdict)
    }

    @Test fun `a fall only in the last week is a recent dip`() {
        // Wobbling 2 bpm, the last 7 nights 8 bpm up: worse over 4 weeks, but not without them.
        val p = progress(nights(lastWeek = { it.copy(restingHr = it.restingHr!! + 8f) }, amp = 2f))
        assertEquals(Direction.Worse, p.restingHr!!.direction)
        assertEquals(Verdict.RecentDip, p.verdict)
    }

    @Test fun `heart rate down with HRV down is fatigue on high Load and mixed otherwise`() {
        val n = nights(rhrNow = 52f, hrvNow = 40f)
        assertEquals(Verdict.Fatigue, progress(n, highLoad = true).verdict)
        assertEquals(Verdict.Mixed, progress(n, highLoad = false).verdict)
        assertEquals(Verdict.Mixed, progress(nights(rhrNow = 59f, hrvNow = 60f)).verdict)
    }

    @Test fun `too few nights or nights bunched in one week are still learning`() {
        assertEquals(Verdict.Learning, progress(nights().filter { it.date > today.minusDays(40) }).verdict)
        // 16 nights in the window before, all in its last two weeks: not spread over its 4 weeks.
        val bunched = nights().filter { it.date > today.minusDays(28) || it.date > today.minusDays(44) }
        assertEquals(Verdict.Learning, progress(bunched).verdict)
        assertNull(progress(bunched).restingHr)
    }

    @Test fun `two nights in the last week is no recent data`() {
        assertEquals(Verdict.NoRecent, progress(nights().filter { it.date <= today.minusDays(7) || it.date >= today.minusDays(1) }).verdict)
    }

    @Test fun `the threshold never drops under its floor and grows with the spread`() {
        val calm = (0 until 20).map { today.minusDays(it.toLong()) to 55f }
        assertEquals(1f, ForkStats.threshold(calm, calm, 1f), 0f)
        val noisy = (0 until 20).map { today.minusDays(it.toLong()) to (if (it % 2 == 0) 50f else 60f) }
        assertTrue(ForkStats.threshold(noisy, noisy, 1f) > 2.5f)
    }

    @Test fun `the trimmed mean drops the ends`() {
        assertEquals(5f, ForkStats.trimmedMean(listOf(5f, 5f, 5f, 5f, 5f, 5f, 5f, 5f, 5f, 95f)), 0f)
    }

    @Test fun `VO2 max changes are split into heart and weight and never vote`() {
        val p = ForkProgress.progress(
            nights(), today, ForkProgress.Vo2(45f, 54f), ForkProgress.Vo2(43f, 55f), false, emptyList(),
        )
        assertEquals(Verdict.Steady, p.verdict)
        val vo2 = p.vo2max!!
        assertEquals(2f, vo2.delta, 0.001f)
        assertEquals(0.105f, vo2.fromHeart, 0.001f)
        assertTrue(abs(vo2.fromWeight) > abs(vo2.fromHeart))
        assertFalse(vo2.same)
    }

    @Test fun `weeks missing between two are spaced out`() {
        val monday = LocalDate.of(2026, 11, 2)
        val a = ForkProgress.Week(monday, 7, 55f, 50f, null)
        val b = a.copy(start = monday.plusWeeks(3))
        val spaced = ForkProgress.spaced(listOf(a, b))
        assertEquals((0L..3L).map { monday.plusWeeks(it) }, spaced.map { it.start })
        assertEquals(listOf(55f, null, null, 55f), spaced.map { it.restingHr })
    }

    @Test fun `weeks need three nights and start on Monday`() {
        val weeks = ForkProgress.weeks(nights(), ForkProgress.FIRST_DAY)
        assertTrue(weeks.all { it.start.dayOfWeek == java.time.DayOfWeek.MONDAY && it.nights >= ForkProgress.MIN_WEEK_NIGHTS })
        assertEquals(55f, weeks.first().restingHr!!, 1f)
    }

    @Test fun `the history keeps old weeks and never swaps a whole week for a cut one`() {
        val dir = Files.createTempDirectory("progress").toFile()
        val file = File(dir, ForkProgressHistory.FILE)
        val monday = LocalDate.of(2026, 1, 5)
        val old = ForkProgress.Week(monday, 7, 56f, 48f, 44f, 82f)
        ForkProgressHistory.update(file, listOf(old))
        val cut = old.copy(nights = 3, restingHr = 60f)
        val next = ForkProgress.Week(monday.plusWeeks(1), 6, 55f, 50f, null)
        val kept = ForkProgressHistory.update(file, listOf(cut, next))
        assertEquals(listOf(old, next), kept)
        assertEquals(kept, ForkProgressHistory.read(file))
        assertEquals(emptyList<ForkProgress.Week>(), ForkProgressHistory.read(File(dir, "missing.json")))
        dir.deleteRecursively()
    }
}
