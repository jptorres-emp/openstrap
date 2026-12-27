package org.openstrap.app.data

import org.openstrap.app.data.db.WeighIn
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/**
 * The fork's old weight log (jptorres-emp/openstrap up to 3.1.5): one weight a day, kept in a `weight` table and backed
 * up as weight.csv, which goes into the original's weight log as typed weigh-ins ([WeighIn]). The database moves its
 * rows once ([org.openstrap.app.data.db.ForkDatabase]) and a restore of an older backup reads its weight.csv the same
 * way, so the two give each day the same weigh-in.
 */
object ForkWeights {
    /** The old weight log's file in a backup. */
    const val LEGACY_FILE = "weight.csv"

    /** A day's weigh-in id: the same each time, so a move or a restore that ran before adds nothing twice. */
    fun id(date: LocalDate): String = UUID.nameUUIDFromBytes("org.openstrap.fork.weight:${DayKey.of(date)}".toByteArray()).toString()

    /**
     * The weight [kg] logged for [date] at [updatedAt] as a typed weigh-in, dated when it was logged: [updatedAt] is in
     * epoch seconds (milliseconds from an old fork 20) and gives the time when it falls on [date], else it's noon. A
     * restore without its updated_epoch kept the day's key there, which says nothing of the time.
     */
    fun weighIn(date: LocalDate, kg: Float, updatedAt: Long, zone: ZoneId, nowMs: Long): WeighIn {
        val seconds = if (updatedAt > LATEST_SECONDS) updatedAt / MILLIS_PER_SECOND else updatedAt
        val start = date.atStartOfDay(zone).toEpochSecond()
        val end = date.plusDays(1).atStartOfDay(zone).toEpochSecond()
        val known = seconds in start until end && seconds != DayKey.of(date)
        val time = if (known) seconds else date.atTime(LocalTime.NOON).atZone(zone).toEpochSecond()
        val changed = if (seconds > 0) minOf(seconds * MILLIS_PER_SECOND, nowMs) else nowMs
        return WeighIn(id(date), time, kg, WeighIn.TYPED, null, changed)
    }

    /** Past this an updatedAt is in milliseconds: as seconds it would be after the year 5000. */
    private const val LATEST_SECONDS = 100_000_000_000L
    private const val MILLIS_PER_SECOND = 1_000L
}
