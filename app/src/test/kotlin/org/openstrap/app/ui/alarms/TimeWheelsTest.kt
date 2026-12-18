package org.openstrap.app.ui.alarms

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToIndex
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.openstrap.app.testing.ComposeRules
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A scrolled wheel hands its number on (issue 112: alarms and quiet hours always saved the time they opened with). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TimeWheelsTest {
    @get:Rule val rules = ComposeRules()

    /** The time after scrolling the [wheel]th wheel of [initial] to its row [row]. */
    private fun scrolled(initial: Int, use24Hour: Boolean, wheel: Int, row: Int): Int {
        var picked = -1
        rules.compose.setContent {
            var minutes by remember { mutableIntStateOf(initial) }
            TimeWheels(minutes, { minutes = it; picked = it }, use24Hour = use24Hour)
        }
        rules.compose.onAllNodes(hasScrollToIndexAction())[wheel].performScrollToIndex(row)
        rules.compose.waitForIdle()
        return picked
    }

    @Test fun `the hour wheel changes the hour`() = assertEquals(10 * 60, scrolled(7 * 60, use24Hour = true, wheel = 0, row = 10))

    @Test fun `the minute wheel changes the minutes`() = assertEquals(7 * 60 + 30, scrolled(7 * 60, use24Hour = true, wheel = 1, row = 6))

    @Test fun `on a 12 hour clock the hour stays in its half of the day`() =
        assertEquals(22 * 60, scrolled(19 * 60, use24Hour = false, wheel = 0, row = 10))
}
