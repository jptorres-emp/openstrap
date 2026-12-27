package org.openstrap.app.export

import org.openstrap.app.data.ForkWeights
import org.openstrap.app.data.db.WeighIn
import java.time.ZoneId

/** The fork's weight.csv day: a newer backup has the date, an older one only the local midnight. */
private val FORK_WEIGHT_DAY = DayColumn("date", "day_epoch")

/**
 * The weigh-ins of the fork's weight.csv ([ForkWeights.LEGACY_FILE]), its header first, one per day (the newer of
 * two), and how many rows couldn't be read. An empty file gives none.
 */
internal fun readForkWeights(records: CsvReader, zone: ZoneId, nowMs: Long): Pair<List<WeighIn>, Int> {
    val index = records.next()?.withIndex()?.associate { (i, name) -> name to i } ?: return emptyList<WeighIn>() to 0
    var bad = 0
    val rows = mutableListOf<WeighIn>()
    while (true) {
        val cells = records.next() ?: break
        runCatching {
            val row = CsvRow(index, cells, zone)
            ForkWeights.weighIn(row.date(FORK_WEIGHT_DAY), row.float("kg"), row.longOrNull("updated_epoch") ?: 0, zone, nowMs)
        }.onSuccess { rows += it }.onFailure { bad++ }
    }
    // Two older local midnights can be one date: the newer weight stays, as the fork's own rule had it.
    return rows.groupBy { it.id }.map { (_, same) -> same.maxBy { it.updatedAt } } to bad
}
