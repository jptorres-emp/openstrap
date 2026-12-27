package org.openstrap.app.presentation

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.openstrap.app.data.ForkProgress
import org.openstrap.app.data.ForkProgress.Direction
import org.openstrap.app.testing.LocaleRule
import java.time.LocalDate

/** The words of the fork's physical progress, in English: the card's line, the signals and the VO2 max estimate. */
class ProgressCopyTest {
    @get:Rule val localeRule = LocaleRule()

    private fun progress(verdict: ForkProgress.Verdict, rhr: ForkProgress.Change?, hrv: ForkProgress.Change?) =
        ForkProgress.Progress(LocalDate.of(2026, 12, 27), verdict, rhr, hrv, 46.6f, null, 25, 9, false, emptyList())

    @Test fun `the card reads the verdict, then the heart's changes`() {
        val p = progress(
            ForkProgress.Verdict.Improving,
            ForkProgress.Change(52.6f, 54f, Direction.Better),
            ForkProgress.Change(53.5f, 50f, Direction.Better),
        )
        assertEquals("47" to "Improving, low certainty. Resting HR \u22121.4 bpm, HRV +7%", ProgressCopy.card(p))
        val steady = progress(ForkProgress.Verdict.Steady, ForkProgress.Change(54.2f, 54f, Direction.Steady), null)
        assertEquals("Steady. Resting HR \u2248", ProgressCopy.card(steady).second)
        assertEquals("Nights still needed: 5", ProgressCopy.card(progress(ForkProgress.Verdict.Learning, null, null)).second)
    }

    @Test fun `a signal reads now, before and which way, and VO2 max where its change came from`() {
        assertEquals("52.6 bpm now, 54.0 before, better", ProgressCopy.signal(ForkProgress.Change(52.6f, 54f, Direction.Better), 1, "bpm"))
        assertEquals("+1.2 on 4 weeks ago, mostly from your weight", ProgressCopy.vo2(ForkProgress.Vo2Change(45.2f, 44f, 0.1f)))
        assertEquals("+1.2 on 4 weeks ago, mostly from your resting HR", ProgressCopy.vo2(ForkProgress.Vo2Change(45.2f, 44f, 1f)))
        assertEquals("About the same as 4 weeks ago", ProgressCopy.vo2(ForkProgress.Vo2Change(44.5f, 44f, 0.5f)))
        assertEquals("0", ProgressCopy.signed(-0.2f, 0))
    }
}
