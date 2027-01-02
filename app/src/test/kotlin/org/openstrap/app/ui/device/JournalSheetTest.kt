package org.openstrap.app.ui.device

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.openstrap.app.data.JournalHabit
import org.openstrap.app.testing.ComposeRules
import org.openstrap.app.ui.theme.OpenStrapTheme
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The journal's switches: a tap flips one, and the page behind drawing itself again leaves them as they are. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class JournalSheetTest {
    @get:Rule val rules = ComposeRules()

    @Test fun `a switch stays on when the page behind draws itself again`() {
        var draws by mutableIntStateOf(0)
        var seen = JournalTicks(emptySet())
        rules.compose.setContent {
            // As the pages do: what was saved, in a new object each time they draw.
            val first = JournalTicks(if (draws < 0) setOf(JournalHabit.Sick) else emptySet())
            var ticks by rememberJournalTicks(first)
            seen = ticks
            OpenStrapTheme { JournalContent(ticks, { h, on -> ticks = ticks.with(h, on) }) }
        }
        val alcohol = rules.compose.onNode(isToggleable() and hasText("Alcohol"))
        alcohol.assertIsOff().performClick()
        alcohol.assertIsOn()
        repeat(3) {
            draws++
            rules.compose.waitForIdle()
        }
        alcohol.assertIsOn()
        assertEquals(setOf(JournalHabit.Alcohol), seen.habits)
        alcohol.performClick()
        alcohol.assertIsOff()
    }
}
