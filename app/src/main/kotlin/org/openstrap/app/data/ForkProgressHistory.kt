package org.openstrap.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * The fork's progress history (jptorres-emp/openstrap): each week's figures ([ForkProgress.Week]) as they were worked
 * out, kept in a file of the app's, so the progress view reaches back as far as you've worn the strap even once the
 * nights behind a week are no longer read. A week worked out again replaces its own when it has at least as many nights,
 * so a week cut short at the edge of what was read never replaces the whole one.
 */
object ForkProgressHistory {
    /** The file, in the app's own files. */
    const val FILE = "fork_progress.json"
    private const val VERSION = 1
    private val lock = Any()

    /** The weeks in [file], oldest first; none when it's missing or can't be read. */
    fun read(file: File): List<ForkProgress.Week> = synchronized(lock) {
        runCatching { parse(file.readText()) }.getOrDefault(emptyList())
    }

    /** [kept] with [fresh] over it, week by week, oldest first: a week's fresh figures win unless they have fewer nights. */
    fun merge(kept: List<ForkProgress.Week>, fresh: List<ForkProgress.Week>): List<ForkProgress.Week> {
        val weeks = kept.associateBy { it.start }.toMutableMap()
        for (w in fresh) {
            val old = weeks[w.start]
            if (old == null || w.nights >= old.nights) weeks[w.start] = w
        }
        return weeks.values.sortedBy { it.start }
    }

    /** Merges [fresh] into [file] ([merge]) and writes it back when anything changed; the weeks kept. */
    fun update(file: File, fresh: List<ForkProgress.Week>): List<ForkProgress.Week> = synchronized(lock) {
        val kept = runCatching { parse(file.readText()) }.getOrDefault(emptyList())
        val merged = merge(kept, fresh)
        if (merged != kept) {
            runCatching {
                val tmp = File(file.path + ".tmp")
                tmp.writeText(format(merged))
                if (!tmp.renameTo(file)) {
                    file.writeText(format(merged))
                    tmp.delete()
                }
            }
        }
        merged
    }

    /** [weeks] as the file keeps them. */
    fun format(weeks: List<ForkProgress.Week>): String = JSONObject()
        .put("version", VERSION)
        .put(
            "weeks",
            JSONArray(
                weeks.map { w ->
                    JSONObject().put("start", w.start.toString()).put("nights", w.nights).apply {
                        w.restingHr?.let { put("rhr", it.toDouble()) }
                        w.hrv?.let { put("hrv", it.toDouble()) }
                        w.vo2max?.let { put("vo2", it.toDouble()) }
                        w.kg?.let { put("kg", it.toDouble()) }
                    }
                },
            ),
        )
        .toString()

    /** The weeks of a file's [text]; a week that can't be read is left out. */
    fun parse(text: String): List<ForkProgress.Week> {
        val weeks = JSONObject(text).optJSONArray("weeks") ?: return emptyList()
        return (0 until weeks.length()).mapNotNull { i ->
            runCatching {
                val o = weeks.getJSONObject(i)
                fun float(name: String): Float? = if (o.has(name) && !o.isNull(name)) o.getDouble(name).toFloat() else null
                ForkProgress.Week(
                    LocalDate.parse(o.getString("start")), o.getInt("nights"), float("rhr"), float("hrv"), float("vo2"), float("kg"),
                )
            }.getOrNull()
        }.sortedBy { it.start }
    }
}
