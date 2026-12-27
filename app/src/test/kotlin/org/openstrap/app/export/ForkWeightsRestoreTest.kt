package org.openstrap.app.export

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.openstrap.app.data.ForkWeights
import org.openstrap.app.data.db.OpenStrapDatabase
import org.openstrap.app.data.db.WeighIn
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A backup from before the original's weight log keeps the fork's weights in weight.csv: a restore brings them into
 * the weight log as the database move does ([ForkWeights]), once, and a day that has its weigh-in keeps it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ForkWeightsRestoreTest {
    private lateinit var phone: OpenStrapDatabase
    private val zone = ZoneId.systemDefault()
    private val nov20 = LocalDate.of(2026, 11, 20)
    private val nov21 = LocalDate.of(2026, 11, 21)

    @Before fun open() {
        phone = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), OpenStrapDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After fun close() = phone.close()

    private fun at(date: LocalDate, hour: Int, minute: Int) = date.atTime(hour, minute).atZone(zone).toEpochSecond()

    /** A zip with the fork's weight.csv as its export wrote it: the date, its local midnight, the weight and its time. */
    private fun forkBackup(vararg rows: String): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry(ForkWeights.LEGACY_FILE))
            zip.write((listOf("day,day_epoch,kg,updated_epoch,date") + rows).joinToString("\n", postfix = "\n").toByteArray())
            zip.closeEntry()
        }
    }.toByteArray()

    private fun midnight(date: LocalDate) = date.atStartOfDay(zone).toEpochSecond()

    @Test fun `an older backup's weights come back as weigh-ins, once`() = runTest {
        val zip = forkBackup(
            "2026-11-20,${midnight(nov20)},92.4,${at(nov20, 7, 45)},2026-11-20",
            // An older export without the time it was logged.
            "2026-11-21,${midnight(nov21)},92.1,,2026-11-21",
        )
        val result = CsvImporter(phone).importZip(ByteArrayInputStream(zip))
        assertEquals(2, result.rows[ForkWeights.LEGACY_FILE])
        val back = phone.healthDao().weighInsAll()
        assertEquals(listOf(ForkWeights.id(nov20), ForkWeights.id(nov21)), back.map { it.id })
        assertEquals(listOf(at(nov20, 7, 45), nov21.atTime(LocalTime.NOON).atZone(zone).toEpochSecond()), back.map { it.time })
        assertEquals(listOf(92.4f, 92.1f), back.map { it.kg })
        assertEquals(listOf(WeighIn.TYPED, WeighIn.TYPED), back.map { it.source })
        // The same backup again adds nothing.
        val again = CsvImporter(phone).importZip(ByteArrayInputStream(zip))
        assertEquals(0, again.rows[ForkWeights.LEGACY_FILE])
        assertEquals(2, phone.healthDao().weighInsAll().size)
    }

    @Test fun `a day that has its weigh-in keeps it`() = runTest {
        phone.healthDao().upsertWeighIns(listOf(WeighIn(ForkWeights.id(nov20), at(nov20, 6, 0), 93.0f, updatedAt = 5)))
        CsvImporter(phone).importZip(ByteArrayInputStream(forkBackup("2026-11-20,${midnight(nov20)},92.4,${at(nov20, 7, 45)},2026-11-20")))
        assertEquals(listOf(93.0f), phone.healthDao().weighInsAll().map { it.kg })
    }
}
