package org.openstrap.app.data.db

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.openstrap.app.data.DayKey
import org.openstrap.app.testing.MigrationHarness
import org.openstrap.app.testing.inMemoryDb
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The fork's own versions open at the current one with everything they had ([ForkDatabase]): the version 20 (the
 * original's 19 plus `weight`) and the version 33 (the original's 32 plus `weight`), whose weights go into the
 * original's weight log. The phone that ran the fork upgrades without losing a day or a weight. Their schema files are
 * the fork's 20.json and 33.json, kept under the test resources.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ForkDatabaseTest {
    @get:Rule val harness = MigrationHarness()

    private val lisbon = ZoneId.of("Europe/Lisbon")
    private val fork20 = File(requireNotNull(javaClass.getResource("/fork-schemas/20.json")).toURI())
    private val fork33 = File(requireNotNull(javaClass.getResource("/fork-schemas/33.json")).toURI())
    private val now = 1_800_000_000_000L

    /** A fork 20 day key: the local midnight in Lisbon. */
    private fun legacy(date: LocalDate): Long = date.atStartOfDay(lisbon).toEpochSecond()

    private fun noon(date: LocalDate): Long = date.atTime(LocalTime.NOON).atZone(lisbon).toEpochSecond()

    private fun at(date: LocalDate, hour: Int, minute: Int): Long = date.atTime(hour, minute).atZone(lisbon).toEpochSecond()

    private fun typed(date: LocalDate, time: Long, kg: Float, updatedMs: Long) =
        WeighIn(ForkDatabase.weighInId(DayKey.of(date)), time, kg, WeighIn.TYPED, null, updatedMs)

    @Test fun `the fork's version 20 opens at the current one with its weights, workouts and days`() = runTest {
        val file = harness.create(fork20, ForkDatabase.FORK_VERSION) {
            // 29 October is winter time, so its local midnight is already the date's key; 20 October is summer time.
            execSQL("INSERT INTO weight (day, kg, updatedAt) VALUES (?, 93.0, 100)", arrayOf<Any>(legacy(LocalDate.of(2026, 10, 29))))
            execSQL("INSERT INTO weight (day, kg, updatedAt) VALUES (?, 93.5, 50)", arrayOf<Any>(legacy(LocalDate.of(2026, 10, 20))))
            execSQL("INSERT INTO app_workout (start, `end`, sportType, source, pauses) VALUES (1794249080, 1794252781, 130, 0, '')")
            execSQL("INSERT INTO heart_rate (timestamp, bpm, source) VALUES (1794249120, 147, 0)")
            execSQL("INSERT INTO check_in (day, feeling, updatedAt) VALUES (?, 4, 10)", arrayOf<Any>(legacy(LocalDate.of(2026, 11, 9))))
        }
        assertTrue(ForkDatabase.repair(file, lisbon, now))
        val db = harness.open(file, lisbon)
        val dao = db.healthDao()
        // An updatedAt off its day dates the weigh-in at noon.
        assertEquals(
            listOf(
                typed(LocalDate.of(2026, 10, 20), noon(LocalDate.of(2026, 10, 20)), 93.5f, 50_000),
                typed(LocalDate.of(2026, 10, 29), noon(LocalDate.of(2026, 10, 29)), 93.0f, 100_000),
            ),
            dao.weighInsAll(),
        )
        assertEquals(listOf(1794249080L), dao.appWorkoutsStartingOnce(0, 2_000_000_000).map { it.start })
        assertEquals(listOf(HeartRateSample(1794249120, 147, 0)), dao.heartRateOnce(1794249000, 1794250000))
        assertEquals(4, dao.checkInsOnce(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 9)).single().feeling)
        assertEquals(34, db.openHelper.readableDatabase.version)
        assertFalse(hasWeightTable(db))
    }

    @Test fun `the fork's version 33 opens at the current one with its weights in the weight log`() = runTest {
        val nov20 = LocalDate.of(2026, 11, 20)
        val dec1 = LocalDate.of(2026, 12, 1)
        val file = harness.create(fork33, ForkDatabase.FORK_WEIGHT_VERSION) {
            // Logged at 7:45 and 22:10 on their days, as the fork's log kept them: one a day, its time in epoch seconds.
            execSQL("INSERT INTO weight (day, kg, updatedAt) VALUES (?, 92.4, ?)", arrayOf<Any>(DayKey.of(nov20), at(nov20, 7, 45)))
            execSQL("INSERT INTO weight (day, kg, updatedAt) VALUES (?, 91.8, ?)", arrayOf<Any>(DayKey.of(dec1), at(dec1, 22, 10)))
            execSQL("INSERT INTO app_workout (start, `end`, sportType, source, pauses) VALUES (1794249080, 1794252781, 164, 0, '')")
            execSQL("INSERT INTO heart_rate (timestamp, bpm, source) VALUES (1794249120, 147, 0)")
        }
        assertTrue(ForkDatabase.repair(file, lisbon, now))
        val db = harness.open(file, lisbon)
        val dao = db.healthDao()
        assertEquals(
            listOf(
                typed(nov20, at(nov20, 7, 45), 92.4f, at(nov20, 7, 45) * 1000),
                typed(dec1, at(dec1, 22, 10), 91.8f, at(dec1, 22, 10) * 1000),
            ),
            dao.weighInsAll(),
        )
        // The newest first, as Today, You and the weight page read it.
        assertEquals(91.8f, dao.weighInsOnce().first().kg)
        assertEquals(listOf(164), dao.appWorkoutsStartingOnce(0, 2_000_000_000).map { it.sportType })
        assertEquals(listOf(HeartRateSample(1794249120, 147, 0)), dao.heartRateOnce(1794249000, 1794250000))
        assertEquals(34, db.openHelper.readableDatabase.version)
        assertFalse(hasWeightTable(db))
    }

    @Test fun `a repaired file isn't repaired twice, and the original's own files are left alone`() {
        val fork = harness.create(fork20, ForkDatabase.FORK_VERSION)
        assertTrue(ForkDatabase.repair(fork, lisbon))
        assertFalse(ForkDatabase.repair(fork, lisbon))
        val forkWeights = harness.create(fork33, ForkDatabase.FORK_WEIGHT_VERSION)
        assertTrue(ForkDatabase.repair(forkWeights, lisbon))
        assertFalse(ForkDatabase.repair(forkWeights, lisbon))
        for (version in listOf(20, 32, 33, 34)) assertFalse("the original's $version", ForkDatabase.repair(harness.create(version), lisbon))
        assertFalse(ForkDatabase.repair(File("/nonexistent/openstrap.db"), lisbon))
    }

    @Test fun `a new database has the original's weight log and not the fork's`() = runTest {
        val db = inMemoryDb()
        db.healthDao().upsertWeighIns(listOf(WeighIn("a", 1_800_000_000, 92.4f)))
        assertEquals(92.4f, db.healthDao().weighInsAll().single().kg)
        assertFalse(hasWeightTable(db))
        db.close()
    }

    private fun hasWeightTable(db: OpenStrapDatabase): Boolean =
        db.openHelper.readableDatabase.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'weight'").use { it.moveToFirst() }
}
