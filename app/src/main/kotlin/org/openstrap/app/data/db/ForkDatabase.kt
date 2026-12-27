package org.openstrap.app.data.db

import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.core.database.sqlite.transaction
import org.openstrap.app.data.DayKey
import java.io.File
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/**
 * Where the fork's database parted from the original's, put back on the original's path before Room opens the file,
 * so the upgrade then runs the original's migrations as they are and nothing is lost ([repair]).
 *
 * - The fork's own version 20 (jptorres-emp/openstrap up to 1.1.5): the original's version 19 plus a `weight` table.
 *   The original's own version 20 added `daily_energy` and two calorie columns to `app_workout` instead, and its
 *   migrations from 20 on expect them. A fork 20 becomes the original's 20 with the weight table kept, its days, still
 *   local midnights there, as [DayKey]s, as the original's version 28 did for its own tables ([DayKeyMigration]).
 * - The fork's version 33: the original's 32 plus the same `weight` table, one weight a day. The original's 33 changed
 *   `app_workout` instead, and its 34 brought a weight log of its own ([WeighIn]), which takes the fork's weights.
 */
object ForkDatabase {
    /** The version number the fork and the original both used, for different schemas. */
    const val FORK_VERSION = 20

    /** The fork's weight log version: the original's [BEFORE_WEIGHT] plus `weight`; the original's 33 is another schema. */
    const val FORK_WEIGHT_VERSION = 33

    /** The original's version that the fork's 33 is, apart from its weights. */
    const val BEFORE_WEIGHT = 32

    /** The original's `daily_energy` at version 20, as its schema file 20.json has it. */
    const val CREATE_DAILY_ENERGY = "CREATE TABLE IF NOT EXISTS `daily_energy` (`day` INTEGER NOT NULL, " +
        "`updatedAt` INTEGER NOT NULL, `totalKcal` REAL NOT NULL, `activeKcal` REAL NOT NULL, `bmrKcal` REAL NOT NULL, " +
        "`minutesWithData` INTEGER NOT NULL, `partial` INTEGER NOT NULL, `workoutKcal` REAL NOT NULL, " +
        "`walkingKcal` REAL NOT NULL, `hourly` TEXT NOT NULL, PRIMARY KEY(`day`))"

    /** The original's `weigh_in` at version 34, as its schema file 34.json has it. */
    const val CREATE_WEIGH_IN = "CREATE TABLE IF NOT EXISTS `weigh_in` (`id` TEXT NOT NULL, `time` INTEGER NOT NULL, " +
        "`kg` REAL NOT NULL, `source` INTEGER NOT NULL DEFAULT 0, `origin` TEXT, `updatedAt` INTEGER NOT NULL DEFAULT 0, " +
        "`deleted` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))"

    /**
     * Repairs [file] when it's a fork 20 (version 20, a `weight` table and no `daily_energy`), and moves a fork's weights
     * into the original's log (a `weight` table at a version from 20 to 33); true when it did either. Each is one
     * transaction: a failure leaves the file as it was, and Room's own upgrade then stops on it without losing data.
     */
    fun repair(file: File, zone: ZoneId = ZoneId.systemDefault(), nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!file.isFile) return false
        val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING
        return SQLiteDatabase.openDatabase(file.path, null, flags).use { db ->
            val fork = db.version == FORK_VERSION && hasTable(db, "weight") && !hasTable(db, "daily_energy")
            if (fork) upgrade(db, zone)
            val weights = db.version in FORK_VERSION..FORK_WEIGHT_VERSION && hasTable(db, "weight") && !hasTable(db, "weigh_in")
            if (weights) moveWeights(db, zone, nowMs)
            fork || weights
        }
    }

    /** A moved weight's id: the same for the same day, so a move that ran before adds nothing twice. */
    fun weighInId(day: Long): String = UUID.nameUUIDFromBytes("org.openstrap.fork.weight:$day".toByteArray()).toString()

    /** The original's version 20 additions, and the weight's days as date keys, in one transaction. */
    private fun upgrade(db: SQLiteDatabase, zone: ZoneId) {
        val moved = db.transaction {
            execSQL(CREATE_DAILY_ENERGY)
            for (column in listOf("activeKcal", "totalKcal")) {
                if (!hasColumn(this, "app_workout", column)) execSQL("ALTER TABLE `app_workout` ADD COLUMN `$column` REAL")
            }
            weightDays(this, zone)
        }
        Log.i(TAG, "fork database 20 repaired: daily_energy added, app_workout's calories added, $moved weight days moved")
    }

    /** Each weight row under its date's [DayKey]; two rows that become one date keep the newer. Returns the rows moved. */
    private fun weightDays(db: SQLiteDatabase, zone: ZoneId): Int {
        val rows = weights(db)
        val kept = rows.groupBy { DayKey.of(DayKey.fromLegacy(it.day, zone)) }.mapValues { (_, same) -> same.maxBy { it.updatedAt } }
        val unchanged = kept.count { (key, r) -> key == r.day }
        if (unchanged == rows.size) return 0
        db.execSQL("DELETE FROM `weight`")
        for ((key, r) in kept) {
            db.execSQL("INSERT INTO `weight` (`day`, `kg`, `updatedAt`) VALUES (?, ?, ?)", arrayOf<Any>(key, r.kg, r.updatedAt))
        }
        return rows.size - unchanged
    }

    /**
     * The fork's weights into the original's log as typed weigh-ins and the `weight` table dropped, in one transaction.
     * Each is dated when it was logged, which its updatedAt (epoch seconds) is when it falls on its day, else at noon. A
     * fork 33 then steps back to the original's 32, which it is apart from the weights, so Room runs the original's 33
     * and 34 next: its 34 creates `weigh_in` only if it isn't there.
     */
    private fun moveWeights(db: SQLiteDatabase, zone: ZoneId, nowMs: Long) {
        val moved = db.transaction {
            execSQL(CREATE_WEIGH_IN)
            val rows = weights(this)
            for (r in rows) {
                val date = DayKey.date(r.day)
                // A fork 20 may have kept milliseconds.
                val seconds = if (r.updatedAt > LATEST_SECONDS) r.updatedAt / MILLIS_PER_SECOND else r.updatedAt
                val day = date.atStartOfDay(zone).toEpochSecond() until date.plusDays(1).atStartOfDay(zone).toEpochSecond()
                val time = if (seconds in day) seconds else date.atTime(LocalTime.NOON).atZone(zone).toEpochSecond()
                val changed = if (seconds > 0) minOf(seconds * MILLIS_PER_SECOND, nowMs) else nowMs
                execSQL(
                    "INSERT OR IGNORE INTO `weigh_in` (`id`, `time`, `kg`, `source`, `origin`, `updatedAt`, `deleted`) " +
                        "VALUES (?, ?, ?, ${WeighIn.TYPED}, NULL, ?, 0)",
                    arrayOf<Any>(weighInId(r.day), time, r.kg, changed),
                )
            }
            execSQL("DROP TABLE `weight`")
            if (version == FORK_WEIGHT_VERSION) version = BEFORE_WEIGHT
            rows.size
        }
        Log.i(TAG, "fork weight log moved: $moved weights into weigh_in")
    }

    private class Weight(val day: Long, val kg: Double, val updatedAt: Long)

    private fun weights(db: SQLiteDatabase): List<Weight> =
        db.rawQuery("SELECT `day`, `kg`, `updatedAt` FROM `weight`", null).use { c ->
            buildList { while (c.moveToNext()) add(Weight(c.getLong(0), c.getDouble(1), c.getLong(2))) }
        }

    private fun hasTable(db: SQLiteDatabase, name: String): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(name)).use { it.moveToFirst() }

    private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean =
        db.rawQuery("PRAGMA table_info(`$table`)", null).use { c ->
            val name = c.getColumnIndexOrThrow("name")
            generateSequence { if (c.moveToNext()) c.getString(name) else null }.any { it == column }
        }

    /** Past this an updatedAt is in milliseconds: as seconds it would be after the year 5000. */
    private const val LATEST_SECONDS = 100_000_000_000L
    private const val MILLIS_PER_SECOND = 1_000L
    private const val TAG = "ForkDatabase"
}
