package org.openstrap.app.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.openstrap.app.data.ForkFitnessTest
import org.openstrap.app.data.ForkProgress
import org.openstrap.app.data.ForkProgressHistory
import java.io.File
import java.time.LocalDate

/** The fork's files in a backup's settings: the test marks and the progress history go out and come back. */
class ForkBackupTest {
    @get:Rule val folder = TemporaryFolder()

    private val settings = """{"version":1,"settings":{"goal_steps":9000}}"""
    private fun marks(dir: File) = File(dir, ForkFitnessTest.Marks.FILE)
    private fun history(dir: File) = File(dir, ForkProgressHistory.FILE)

    @Test fun `marks and weeks come back on another phone, beside its own`() {
        val old = folder.newFolder("old")
        val new = folder.newFolder("new")
        val week = ForkProgress.Week(LocalDate.of(2026, 12, 7), 7, 55f, 50f, 44f, 92f)
        ForkFitnessTest.Marks.toggle(marks(old), 100L)
        ForkProgressHistory.update(history(old), listOf(week))
        ForkFitnessTest.Marks.toggle(marks(new), 200L)

        val json = ForkBackup.add(settings, old)
        // The settings restore as before.
        assertEquals(SettingsBackup.fromJson(settings), SettingsBackup.fromJson(json))
        assertTrue(ForkBackup.restore(json, new))
        assertFalse(ForkBackup.restore(json, new))
        assertEquals(setOf(100L, 200L), ForkFitnessTest.Marks.read(marks(new)))
        assertEquals(listOf(week), ForkProgressHistory.read(history(new)))
    }

    @Test fun `the phone's own week stays, and a damaged part only warns`() {
        val old = folder.newFolder("old")
        val new = folder.newFolder("new")
        val week = ForkProgress.Week(LocalDate.of(2026, 12, 7), 7, 55f, 50f, 44f, 92f)
        ForkProgressHistory.update(history(old), listOf(week.copy(restingHr = 60f)))
        ForkProgressHistory.update(history(new), listOf(week))
        ForkBackup.restore(ForkBackup.add(settings, old), new)
        assertEquals(listOf(week), ForkProgressHistory.read(history(new)))
        val warnings = ArrayList<Throwable>()
        assertFalse(ForkBackup.restored("not json", new, warnings::add))
        assertEquals(1, warnings.size)
    }

    @Test fun `without the fork's files a backup is as the original makes it`() {
        val dir = folder.newFolder("empty")
        assertEquals(settings, ForkBackup.add(settings, dir))
        assertFalse(ForkBackup.restore(settings, dir))
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }
}
